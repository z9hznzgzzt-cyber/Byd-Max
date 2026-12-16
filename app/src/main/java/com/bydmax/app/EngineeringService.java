package com.bydmax.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class EngineeringService extends Service {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean occupied=new AtomicBoolean();
    private static volatile java.lang.ref.WeakReference<EngineeringService> liveRef;
    static EngineeringService live(){
        java.lang.ref.WeakReference<EngineeringService> ref=liveRef;
        return ref==null?null:ref.get();
    }
    static EngineeringSession last;
    static boolean busy(){return occupied.get() || live()!=null;}
    EngineeringCollector collector;
    EngineeringSession data;
    private final Handler main=new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private LinearLayout box;
    private TextView rows;
    boolean floating;
    private boolean collapsed;
    private int selected;
    private Button trialButton,previous,next;
    private TextView selection;
    private void refreshTrial(){
        String progress=data.trialStatus();
        boolean running=!progress.isEmpty();
        selection.setText(running?"● "+progress:EngineeringTrial.OPTIONS[selected]);
        previous.setEnabled(!running);next.setEnabled(!running);
        trialButton.setText(running?"Finalizar":"Iniciar teste");
    }

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null || "stop".equals(intent.getAction())) {
            if(live()==null)stopSelf();else stopCapture();
            return START_NOT_STICKY;
        }
        if(live()!=null) return START_NOT_STICKY;
        if(!occupied.compareAndSet(false,true)){stopSelf();return START_NOT_STICKY;}
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("engineering","Engenharia",NotificationManager.IMPORTANCE_LOW));
        PendingIntent back=PendingIntent.getActivity(this,0,new Intent(this,EngineeringActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,EngineeringService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(51,new Notification.Builder(this,"engineering").setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("BYD Max · Engenharia").setContentText("Monitor de leitura em execução")
                .setContentIntent(back).setOngoing(true).addAction(new Notification.Action.Builder(null,"Encerrar",stop).build()).build());
        data=last=new EngineeringSession();
        collector=new EngineeringCollector(data,new BydVehicleRepository(getApplicationContext()));
        liveRef=new java.lang.ref.WeakReference<>(this);
        worker.execute(()->{
            try{
                data.journal=new EngineeringJournal(getFilesDir(),data.start);
                data.info("VehicleCapabilities",VehicleCapabilities.detect(getApplicationContext(),
                        new BydVehicleRepository(getApplicationContext())).snapshot());
                collector.androidAudio(getApplicationContext());
                collector.run();
            }catch(java.io.IOException | RuntimeException | LinkageError error){
                data.state("Sessão interrompida · "+error.getClass().getSimpleName());
            }
            finally{data.ended=true;data.finish();occupied.set(false);main.post(()->{if(live()==this) stopSelf();});}
        });
        main.post(tick);
        return START_NOT_STICKY;
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(data.ended)return;
            if(collector.now()-data.heartbeat>2500){
                data.state("HAL sem resposta · sessão interrompida");
                stopSelf();return;
            }
            DockAccessibilityService access=DockAccessibilityService.current();
            if(!floating || (access!=null && access.priorityWindow())) hide();
            else if(box==null) show();
            if(rows!=null && !collapsed){
                String preview=data.display(0,"",4);
                if(!preview.contentEquals(rows.getText()))rows.setText(preview);
                refreshTrial();
            }
            main.postDelayed(this,300);
        }
    };
    static void observeKey(Activity activity,KeyEvent event){
        EngineeringService current=live();
        if(current==null || !activity.hasWindowFocus() || activity.getCurrentFocus() instanceof EditText)return;
        if(event.getAction()!=KeyEvent.ACTION_DOWN && event.getAction()!=KeyEvent.ACTION_UP)return;
        if(!allowedKey(event.getKeyCode()))return;
        current.data.key(current.collector.now(),KeyEvent.keyCodeToString(event.getKeyCode()),
                "keyCode="+event.getKeyCode()+" action="+event.getAction()+" scanCode="+event.getScanCode()+
                " repeatCount="+event.getRepeatCount()+" source="+event.getSource()+
                " duraçãoMs="+Math.max(0,event.getEventTime()-event.getDownTime())+
                " foco="+activity.getClass().getSimpleName());
    }
    static boolean allowedKey(int code){
        switch(code){
            case KeyEvent.KEYCODE_VOLUME_UP:case KeyEvent.KEYCODE_VOLUME_DOWN:case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_MUTE:case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:case KeyEvent.KEYCODE_MEDIA_NEXT:case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_STOP:case KeyEvent.KEYCODE_HEADSETHOOK:case KeyEvent.KEYCODE_VOICE_ASSIST:
            case KeyEvent.KEYCODE_ASSIST:case KeyEvent.KEYCODE_CALL:case KeyEvent.KEYCODE_ENDCALL:
            case KeyEvent.KEYCODE_DPAD_CENTER:case KeyEvent.KEYCODE_DPAD_LEFT:case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:case KeyEvent.KEYCODE_DPAD_DOWN:return true;
            default:return false;
        }
    }
    static void focus(Activity activity,boolean focused){
        EngineeringService current=live();
        if(current!=null)current.data.audit.focus(current.collector.now(),focused,activity.getClass().getSimpleName());
    }
    void stopCapture(){data.endTrial(collector.now(),"Encerrado com a sessão");data.stopping=true;data.state("Encerrando…");floating=false;}
    void missed(){data.missed(collector.now(),"Ação sem resposta");collector.request.compareAndSet(0,5);}
    void togglePause(){
        final EngineeringSession session=data;
        synchronized(session){
            if(!session.paused)session.endTrial(collector.now(),"Interrompido por pausa");
            session.paused=!session.paused;
        }
    }
    void mark(String label){data.mark(collector.now(),label);}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button action(LinearLayout row,String label,Runnable click){
        Button b=new Button(this);
        b.setText(label);b.setAllCaps(false);b.setTextSize(13);b.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);b.setPadding(2,0,2,0);
        b.setOnClickListener(v->click.run());
        row.addView(b,new LinearLayout.LayoutParams(0,dp(48),1));return b;
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void show(){
        DockAccessibilityService access=DockAccessibilityService.current();
        boolean overlay=Settings.canDrawOverlays(this);
        if(!overlay && access==null){floating=false;Toast.makeText(this,"Autorize a sobreposição para usar a janela",Toast.LENGTH_LONG).show();return;}
        windows=(overlay?this:access).getSystemService(WindowManager.class);
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(Math.min(dp(390),getResources().getDisplayMetrics().widthPixels),
                -2,overlay?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.START;p.x=dp(12);p.y=dp(48);
        box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8),dp(4),dp(8),dp(6));
        box.setBackground(ThemeViews.shape(box,0xf019293c,0xff428da5,16));
        TextView handle=new TextView(this);
        handle.setText(R.string.engineering_drag_handle);handle.setTextColor(Color.WHITE);
        handle.setGravity(Gravity.CENTER);box.addView(handle,-1,dp(38));
        handle.setOnTouchListener(new View.OnTouchListener(){
            float dx,dy;
            public boolean onTouch(View v,MotionEvent event){
                if(event.getAction()==MotionEvent.ACTION_DOWN){dx=p.x-event.getRawX();dy=p.y-event.getRawY();}
                if(event.getAction()==MotionEvent.ACTION_MOVE && box!=null){
                    p.x=Math.max(0,(int)(event.getRawX()+dx));p.y=Math.max(0,(int)(event.getRawY()+dy));
                    try{windows.updateViewLayout(box,p);}catch(RuntimeException ignored){hide();}
                }
                return true;
            }
        });
        LinearLayout test=new LinearLayout(this);
        test.setVisibility(collapsed?View.GONE:View.VISIBLE);
        box.addView(test,-1,-2);
        int total=EngineeringTrial.OPTIONS.length;
        previous=action(test,"‹",()->{selected=(selected+total-1)%total;refreshTrial();});
        previous.setContentDescription("Teste anterior");
        selection=new TextView(this);selection.setGravity(Gravity.CENTER);
        selection.setTextColor(0xff86ecdf);selection.setTextSize(14);
        test.addView(selection,new LinearLayout.LayoutParams(0,dp(48),3));
        next=action(test,"›",()->{selected=(selected+1)%total;refreshTrial();});
        next.setContentDescription("Próximo teste");
        trialButton=action(test,"Iniciar teste",()->{
            if(!data.trialStatus().isEmpty())data.endTrial(collector.now(),"Finalizado");
            else if(!data.beginTrial(collector.now(),EngineeringTrial.OPTIONS[selected]))
                Toast.makeText(this,data.paused?"Retome a coleta":"Teste indisponível · limite de 100 por sessão",Toast.LENGTH_SHORT).show();
            refreshTrial();
        });
        trialButton.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),2));
        refreshTrial();
        rows=new TextView(this);rows.setTextSize(13);rows.setTextColor(Color.WHITE);
        rows.setVisibility(collapsed?View.GONE:View.VISIBLE);box.addView(rows,-1,dp(132));
        LinearLayout buttons=new LinearLayout(this);box.addView(buttons,-1,-2);
        action(buttons,"Marcar",()->{mark("Janela");Toast.makeText(this,"Evento marcado",Toast.LENGTH_SHORT).show();});
        Button pause=action(buttons,data.paused?"Retomar":"Pausar",this::togglePause);
        pause.setOnClickListener(v->{togglePause();pause.setText(data.paused?"Retomar":"Pausar");});
        action(buttons,collapsed?"Expandir":"Reduzir",()->{collapsed=!collapsed;hide();});
        action(buttons,"Não detectou",this::missed);
        action(buttons,"Fechar",()->{floating=false;hide();});
        try{windows.addView(box,p);}catch(RuntimeException denied){floating=false;hide();Toast.makeText(this,"Janela indisponível",Toast.LENGTH_LONG).show();}
    }
    private void hide(){
        if(box!=null) try{windows.removeViewImmediate(box);}catch(RuntimeException ignored){}
        box=null;rows=null;
    }
    @Override public void onDestroy(){
        if(live()==this){
            if(!data.ended && !data.status.contains("interrompida"))data.state("Serviço interrompido");
            data.ended=true;liveRef=null;
        }
        main.removeCallbacksAndMessages(null);hide();super.onDestroy();
    }
}
