package com.bydmax.app;

import java.util.*;
import java.util.concurrent.atomic.*;
import android.os.SystemClock;

/** Pareamento estimado, um a um, antes de descartar ruído. Não identifica IDs por inferência. */
final class CallbackAudit {
    static final long WINDOW=20_000_000L;
    final long origin=SystemClock.elapsedRealtimeNanos();
    final AtomicLong modern=new AtomicLong(),legacy=new AtomicLong(),sequence=new AtomicLong(),
            full=new AtomicLong(),missing=new AtomicLong(),sdk=new AtomicLong(),exceptions=new AtomicLong(),
            privateEvents=new AtomicLong();
    private final List<Sample> recent=new ArrayList<>();
    private final Map<String,Long> seen=new TreeMap<>(),paired=new TreeMap<>(),uncertain=new TreeMap<>(),
            links=new TreeMap<>(),keys=new TreeMap<>();
    private long peak,pairs,ambiguous,maxLatency,totalLatency,processed,overflow,latest;
    static final class Sample {
        final String group,key,value,callback,type;
        final long ns,seq;
        final boolean legacy;
        int candidates;
        Sample peer;
        Sample(String group,String key,String value,String callback,String type,long ns,long seq){
            this.group=group;this.key=key;this.value=value;this.callback=callback;this.type=type;
            this.ns=ns;this.seq=seq;legacy=callback.equals("onDataChanged");
        }
        String meta(long process){
            return ",\"callback\":\""+callback+"\",\"seq\":"+seq+",\"recebidoNs\":"+ns+
                    ",\"processadoNs\":"+process+",\"latenciaFilaNs\":"+Math.max(0,process-ns);
        }
    }
    long now(){return Math.max(0,SystemClock.elapsedRealtimeNanos()-origin);}
    synchronized void occupancy(int n){peak=Math.max(peak,n);}
    synchronized void latency(long ns){processed++;totalLatency+=ns;maxLatency=Math.max(maxLatency,ns);}
    private final ArrayDeque<String> focus=new ArrayDeque<>();
    synchronized void focus(long ms,boolean active,String screen){
        if(focus.size()>=128)focus.removeFirst();
        focus.add(ms+" ms · "+screen+(active?" em foco":" sem foco"));
    }
    synchronized void key(String key){keys.merge(key,1L,Long::sum);}
    private static String tag(Sample s){return s.callback+" / "+s.key;}
    synchronized void observe(Sample s){
        seen.merge(tag(s),1L,Long::sum);
        latest=Math.max(latest,s.ns);
        settle(latest-3*WINDOW);
        if(s.ns<latest-WINDOW || recent.size()>=512){
            overflow++;uncertain.merge(tag(s),1L,Long::sum);return;
        }
        if(!s.value.equals("FORMATO_RESTRITO")){
            for(Sample other:recent){
                if(s.legacy==other.legacy || !s.group.equals(other.group) ||
                        Math.abs(s.ns-other.ns)>WINDOW || !s.value.equals(other.value))continue;
                String x=s.key,y=other.key;
                if(x.contains(".push.") && y.contains(".push.") && !x.equals(y))continue;
                if(x.contains("@") && y.contains("@") && !x.substring(x.indexOf('@')).equals(y.substring(y.indexOf('@'))))continue;
                s.candidates++;other.candidates++;
                s.peer=other;other.peer=s;
            }
        }
        recent.add(s);
    }
    private void settle(long cutoff){
        Iterator<Sample> it=recent.iterator();
        while(it.hasNext()){
            Sample s=it.next();
            if(s.ns>cutoff)continue;
            it.remove();
            if(s.candidates==1 && s.peer.candidates==1){
                paired.merge(tag(s),1L,Long::sum);
                if(s.legacy){pairs++;links.merge(s.key+" ~ "+s.peer.key,1L,Long::sum);}
            }else if(s.candidates>0 || s.value.equals("FORMATO_RESTRITO")){
                ambiguous++;uncertain.merge(tag(s),1L,Long::sum);
            }
        }
    }
    synchronized void finish(){settle(Long.MAX_VALUE);}
    synchronized Map<String,Object> snapshot(){
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("recebidosOnDataChanged",legacy.get());out.put("recebidosOnDataEventChanged",modern.get());
        out.put("descartadosFilaCheia",full.get());out.put("descartadosSemId",missing.get());
        out.put("descartadosErroSdk",sdk.get());out.put("descartadosExcecao",exceptions.get());
        out.put("privacidade",privateEvents.get());out.put("picoOcupacaoFila",peak);
        out.put("latenciaMediaFilaMs",processed==0?0:totalLatency/1e6/processed);
        out.put("latenciaMaximaFilaMs",maxLatency/1e6);
        out.put("paresProvaveis",pairs);out.put("correlacoesAmbiguas",ambiguous);
        out.put("foraDaJanelaOuLimite",overflow);out.put("pendentes",recent.size());
        out.put("paresPorSinal",new TreeMap<>(links));
        out.put("recebidosPorSinal",new TreeMap<>(seen));
        Map<String,Long> left=new TreeMap<>(),right=new TreeMap<>();
        Set<String> pending=new HashSet<>();
        for(Sample sample:recent)pending.add(tag(sample));
        for(String k:seen.keySet())if(!pending.contains(k) && !paired.containsKey(k) && !uncertain.containsKey(k)){
            (k.startsWith("onDataChanged ")?left:right).put(k,seen.get(k));
        }
        out.put("exclusivosOnDataChanged",left);out.put("exclusivosOnDataEventChanged",right);
        out.put("foco",new ArrayList<>(focus));out.put("teclas",new TreeMap<>(keys));
        return out;
    }
}
