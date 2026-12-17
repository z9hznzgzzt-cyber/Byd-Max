package com.bydmax.app;

import android.content.Context;
import android.media.AudioManager;
import android.os.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import kotlinx.coroutines.flow.*;
import static com.bydmax.app.VehicleSignalCatalog.*;
import static com.bydmax.app.SignalValue.Source.*;

/** One foreground subscription shared by the dashboard and overlay. No UI calls into Binder. */
final class VehicleFeed {
    @android.annotation.SuppressLint("StaticFieldLeak") // Holds applicationContext only.
    private static VehicleFeed instance;
    static VehicleFeed from(Context context){
        if(instance==null)instance=new VehicleFeed(context.getApplicationContext());
        return instance;
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Set<Consumer<VehicleSnapshot>> observers=new LinkedHashSet<>();
    private final MutableStateFlow<VehicleSnapshot> state=StateFlowKt.MutableStateFlow(null);
    private final VehicleReadings readings=new VehicleReadings();
    private final ScheduledExecutorService io=Executors.newSingleThreadScheduledExecutor();
    private final ThreadPoolExecutor events=new ThreadPoolExecutor(1,1,10,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(512),new ThreadPoolExecutor.DiscardPolicy());
    private final EngineeringDecoder decoder=new EngineeringDecoder();
    private final BydVehicleRepository repo;
    private final Context app;
    private final Map<String,Object> devices=new HashMap<>();
    private final List<Runnable> detach=new ArrayList<>();
    private final Map<VehicleSignalCatalog,Long> due=new EnumMap<>(VehicleSignalCatalog.class);
    private final Map<VehicleSignalCatalog,Integer> failures=new EnumMap<>(VehicleSignalCatalog.class);
    private final Map<VehicleSignalCatalog,Integer> deadSentinelFailures=new EnumMap<>(VehicleSignalCatalog.class);
    private final HotPushFilter hotFilter=new HotPushFilter();
    static volatile boolean dualCallbackAudit=false;
    private volatile long epoch;
    private volatile boolean running;
    private volatile boolean broken;
    private long retryAt;
    private int reconnects;
    private final Set<String> observedGroups=new HashSet<>();
    private final Map<String,Long> attachAfter=new HashMap<>();
    private long lastTick;
    private int cursor;
    private static final VehicleSignalCatalog[] KEYS=VehicleSignalCatalog.values();

    private VehicleFeed(Context app){
        this.app=app;
        repo=new BydVehicleRepository(app);
        events.allowCoreThreadTimeOut(true);
    }
    StateFlow<VehicleSnapshot> snapshots(){return state;}
    void subscribe(Consumer<VehicleSnapshot> observer){
        if(observers.add(observer) && observers.size()==1){
            lastTick=0;
            tick.run();
        }else if(state.getValue()!=null)observer.accept(state.getValue());
    }
    void unsubscribe(Consumer<VehicleSnapshot> observer){
        observers.remove(observer);
        if(observers.isEmpty()){
            main.removeCallbacks(tick);
            stop();
            VehicleCommandController.shared.clearReading();
        }
    }
    private void stop(){
        running=false;
        epoch=readings.reset();
        events.getQueue().clear();
        state.setValue(null);
        io.execute(this::disconnect);
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            long now=SystemClock.elapsedRealtime();
            boolean enabled=!EngineeringService.busy()&&!VehicleCommandController.shared.demo;
            if(running && broken){
                retryAt=now+Math.min(30000L,1000L<<Math.min(5,reconnects++));
                stop();
            }else if(running && (!enabled || now-lastTick>3000))stop();
            else if(running && now-retryAt>60000)reconnects=0;
            lastTick=now;
            if(enabled && !running && now>=retryAt){
                broken=false;
                running=true;
                long token=epoch;
                io.execute(()->cycle(token));
            }
            VehicleSnapshot next=readings.snapshot(SystemClock.elapsedRealtimeNanos());
            VehicleSnapshot old=state.getValue();
            if(old!=next){
                state.setValue(next);
                VehicleCommandController.shared.update(next,SafetyGate.gear(next.gear));
                for(Consumer<VehicleSnapshot> observer:new ArrayList<>(observers))observer.accept(next);
            }
            if(!observers.isEmpty())main.postDelayed(this,100);
        }
    };
    void climate(VehicleCapabilities.Operation op,int value,java.util.function.BooleanSupplier active,
                 java.util.function.BiConsumer<CommandResult,String> callback){
        long token=epoch, requested=SystemClock.elapsedRealtimeNanos();
        VehicleSignalCatalog key=SafetyGate.feedback(op);
        java.util.function.BooleanSupplier ready=()->running && epoch==token && !broken &&
                !EngineeringService.busy() && active.getAsBoolean();
        java.util.function.BiConsumer<CommandResult,String> finish=(status,msg)->
                main.post(()->callback.accept(status,msg));
        io.execute(()->{
            try{
                int raw;
                synchronized(BydVehicleRepository.class){
                    if(!ready.getAsBoolean())throw new BydCommandPort.Blocked("Sessão inativa");
                    raw=AcWriter.send(devices.get("ac"),op,value,()->{
                        long now=SystemClock.elapsedRealtimeNanos();
                        return ready.getAsBoolean() && now>=requested && now-requested<=1_000_000_000L &&
                                SafetyGate.climate(op,value,false,readings.snapshot(now),now)==SafetyGate.Decision.ALLOWED;
                    });
                }
                if(raw!=0){
                    finish.accept(CommandResult.BLOCKED,(raw==-10013?"RESTRITO":"FALHA")+" · retorno "+raw);
                    return;
                }
                long sent=SystemClock.elapsedRealtimeNanos();
                io.schedule(()->{
                    boolean confirmed=false;
                    try{
                        synchronized(BydVehicleRepository.class){
                            if(ready.getAsBoolean()){
                                poll(key,token);
                                VehicleSnapshot after=readings.snapshot(SystemClock.elapsedRealtimeNanos());
                                SignalValue sample=after.readings.get(key);
                                confirmed=sample!=null && sample.startNanos>=sent &&
                                        sample.status==SignalValue.Status.VALID && sample.connectionGenerationId==token &&
                                        Integer.valueOf(value).equals(after.controls.get(op));
                            }
                        }
                    }catch(RuntimeException | LinkageError failure){
                        // confirmed remains false
                    }finally{
                        finish.accept(confirmed?CommandResult.CONFIRMED:CommandResult.UNCERTAIN,
                                confirmed?"Confirmado · retorno 0":"Sem confirmação · retorno 0");
                    }
                },600,TimeUnit.MILLISECONDS);
            }catch(BydCommandPort.Blocked blocked){
                finish.accept(CommandResult.BLOCKED,blocked.getMessage());
            }catch(Exception | LinkageError error){
                Throwable cause=error instanceof InvocationTargetException?error.getCause():error;
                String reason=cause instanceof SecurityException?"RESTRITO · acesso negado":
                        cause instanceof ReflectiveOperationException || cause instanceof IllegalArgumentException?
                        "INDISPONÍVEL · confira o recurso":"FALHA · comunicação";
                finish.accept(CommandResult.BLOCKED,reason);
            }
        });
    }

    private void disconnect(){
        for(Runnable r:detach)r.run();
        observedGroups.clear();attachAfter.clear();
        detach.clear();devices.clear();due.clear();failures.clear();deadSentinelFailures.clear();
        hotFilter.clear();
    }
    static boolean isDeadSentinelValue(Double value){
        return value!=null && (value==65535.0 || value==-10011.0 || value==-10013.0);
    }
    static long delay(int failures){
        return failures<=1?30000:failures==2?300000:1800000;
    }
    private void cycle(long token){
        if(!running || epoch!=token)return;
        long until=SystemClock.elapsedRealtime()+250;
        try{
            for(int i=0;i<KEYS.length && SystemClock.elapsedRealtime()<until;i++){
                if(!running || epoch!=token || EngineeringService.busy())return;
                VehicleSignalCatalog k=KEYS[cursor++];
                cursor%=KEYS.length;
                Long nextDue = due.get(k);
                if (nextDue != null && SystemClock.elapsedRealtime() < nextDue) continue;
                synchronized(BydVehicleRepository.class){
                    if(!EngineeringService.busy() && epoch==token)poll(k,token);
                }
            }
        }finally{
            if(running && epoch==token)io.schedule(()->cycle(token),100,TimeUnit.MILLISECONDS);
        }
    }
    static Double pairValue(VehicleSignalCatalog k,Object pair){
        if(pair==null || !pair.getClass().isArray() || Array.getLength(pair)!=2)return null;
        Object a=Array.get(pair,0),b=Array.get(pair,1);
        if(!(a instanceof Number) || !(b instanceof Number))return null;
        double x=((Number)a).doubleValue(),y=((Number)b).doubleValue();
        if(k==REST)return x>=0 && x<255 && y>=0 && y<60 && x==Math.rint(x) && y==Math.rint(y)?x*60+y:null;
        return k==PM_IN?x:y;
    }
    private void poll(VehicleSignalCatalog k,long token){
        long start=SystemClock.elapsedRealtimeNanos();
        Double value=null;
        boolean restricted=false,missing=false;
        try{
            if(k.device.equals("android")){
                AudioManager audio=app.getSystemService(AudioManager.class);
                if(audio!=null)value=k==MEDIA?audio.getStreamVolume(AudioManager.STREAM_MUSIC):(k==MUTE?audio.isStreamMute(AudioManager.STREAM_MUSIC):audio.isMusicActive())?1d:0d;
            }else{
                Object d=devices.get(k.device);
                if(d==null){
                    String group=k.device;
                    String type=group.equals("pm2p5")?"PM2p5":group.equals("doorlock")?"DoorLock":
                            Character.toUpperCase(group.charAt(0))+group.substring(1);
                    d=repo.device(group+".BYDAuto"+type+"Device");
                    if(d!=null){
                        devices.put(group,d);

                    }
                }
                Long retryAttach = attachAfter.get(k.device);
                if (d != null && k.id != 0 && !observedGroups.contains(k.device)
                        && (retryAttach == null || SystemClock.elapsedRealtime() >= retryAttach)) {
                    attachAfter.put(k.device,SystemClock.elapsedRealtime()+30000);
                    attach(k.device,d,token);
                }
                if(d==null)missing=true;
                else if(k.pushOnly()){due.put(k,SystemClock.elapsedRealtime()+30000);return;}
                else if(k==PM_OUT)return;
                else if(k==PM_IN || k==REST){
                    Object pair=d.getClass().getMethod(k.getter).invoke(d);
                    value=pairValue(k,pair);
                    if(k==PM_IN){
                        long end=SystemClock.elapsedRealtimeNanos();
                        readings.accept(PM_OUT,pairValue(PM_OUT,pair),POLL,start,end,token,false);
                        due.put(PM_OUT,Long.MAX_VALUE);
                    }
                }else value=repo.scalar(d,k);
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            Throwable cause=error.getCause()==null?error:error.getCause();
            restricted=cause instanceof SecurityException;
            missing=error instanceof NoSuchMethodException;
            if(cause instanceof RemoteException)broken=true;
        }
        if(value!=null && value==-10013)restricted=true;
        long end=SystemClock.elapsedRealtimeNanos();
        readings.accept(k,value,POLL,start,end,token,restricted);
        if(isDeadSentinelValue(value)){
            if(deadSentinelFailures.merge(k,1,Integer::sum)>=3){
                due.put(k,Long.MAX_VALUE);
                return;
            }
        }else{
            deadSentinelFailures.remove(k);
        }
        long interval=k.period;
        if(missing || restricted || end-start>250000000L || (value!=null && !k.valid(value) && k!=FM)){
            interval=delay(failures.merge(k,1,Integer::sum));
        }else failures.remove(k);
        due.put(k,end/1000000+interval);
    }
    @android.annotation.SuppressLint("PrivateApi")
    private void attach(String group,Object d,long token){
        try{
            Class<?> api=Class.forName("android.hardware.IBYDAutoListener",false,app.getClassLoader());
            Method remove=d.getClass().getMethod("unregisterListener",api);
            Binder identity=new Binder();
            Object listener=Proxy.newProxyInstance(api.getClassLoader(),new Class<?>[]{api},(proxy,m,args)->{
                switch(m.getName()){
                    case "asBinder":return identity;
                    case "hashCode":return System.identityHashCode(proxy);
                    case "equals":return args!=null && proxy==args[0];
                    case "toString":return "BYD Max · Leitura";
                    case "onError":if(token==epoch)broken=true;return null;
                    default:break;
                }
                if(token!=epoch || args==null)return null;
                long ns=SystemClock.elapsedRealtimeNanos();
                if(m.getName().equals("onDataEventChanged") && args.length==2 && args[0] instanceof Integer){
                    int id=(Integer)args[0];
                    if(group.equals("setting") && id==HotPushFilter.TIMESTAMP_FEATURE_ID)return null;
                    if(resolve(group,id,0)!=null){
                        if(HotPushFilter.deadband(group,id)>0){
                            Double rawVal=extractNumeric(args[1]);
                            if(rawVal!=null){
                                if(group.equals("charging") && id==1145045016){
                                    readings.recordBatteryCurrentSample(rawVal,ns/1_000_000L);
                                }
                                if(!hotFilter.shouldEnqueue(group+".push."+id,rawVal,ns))return null;
                            }
                        }
                        events.execute(()->decode(group,id,args[1],false,ns,token));
                    }
                }else if(m.getName().equals("onDataChanged") && args.length==1 && dualCallbackAudit){
                    events.execute(()->decode(group,0,args[0],true,ns,token));
                }
                return null;
            });
            int[] selectiveIds=VehicleSignalCatalog.selectiveFeatureIds(group);
            boolean registeredSelective=false;
            if(selectiveIds.length>0){
                try{
                    Method addSelective=d.getClass().getMethod("registerListener",api,int[].class);
                    addSelective.invoke(d,listener,selectiveIds);
                    registeredSelective=true;
                }catch(NoSuchMethodException ignored){}
            }
            if(!registeredSelective){
                Method add=d.getClass().getMethod("registerListener",api);
                add.invoke(d,listener);
            }
            observedGroups.add(group);
            detach.add(()->{
                try{remove.invoke(d,listener);}catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
            });
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){ /* polling remains active */ }
    }
    private Double extractNumeric(Object raw){
        if(raw==null)return null;
        if(raw instanceof Number)return ((Number)raw).doubleValue();
        try{
            EngineeringDecoder.Payload payload=decoder.decode(raw,null);
            if(payload.value!=null)return Double.parseDouble(payload.value);
        }catch(RuntimeException|LinkageError ignored){}
        return null;
    }
    private void decode(String group,int id,Object raw,boolean legacy,long ns,long token){
        if(epoch!=token || raw==null)return;
        try{
            String text;
            int area=0;
            if(legacy){
                Object event=decoder.read(raw,"getFeatureId","getFeatureID","getEventType");
                if(!(event instanceof Integer))return;
                id=(Integer)event;
                if(resolve(group,id,0)==null)return;
                text=decoder.legacyValue(raw,decoder.read(raw,"getData"));
                Object zone=decoder.read(raw,"getAreaId","getArea");
                if(zone instanceof Integer)area=(Integer)zone;
            }else{
                EngineeringDecoder.Payload payload=decoder.decode(raw,null);
                text=payload.value;
                if(!payload.area.isEmpty())area=Integer.parseInt(payload.area);
            }
            VehicleSignalCatalog k=resolve(group,id,area);
            if(k==null || text==null)return;
            double value="true".equals(text)?1:"false".equals(text)?0:Double.parseDouble(text);
            if(legacy){
                // Let the modern callback win when both forms describe the same sample.
                main.postDelayed(()->readings.accept(k,value,LEGACY,ns,ns,token,false),50);
            }else readings.accept(k,value,PUSH,ns,ns,token,false);
        }catch(RuntimeException|LinkageError ignored){ /* unknown SDK shape stays in Engineering */ }
    }
}