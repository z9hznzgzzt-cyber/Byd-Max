package com.bydmax.app;

import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;

/** Tempo relativo monotônico em ms. Nenhuma consulta à HAL dentro do lock. */
final class EngineeringSession {
    final AcProbe probe=new AcProbe();
    final CallbackAudit audit=new CallbackAudit();
    private String nativeMeta="";
    private long voiceStart=-1;
    private String trunkState="Indeterminado";
    static final class Signal {
        final Map<String,Long> faults=new TreeMap<>();
        long lastChange,burstStart;
        int burst;

        String value;
        Double min, max;
        long filtered,last, changes, latency, calls, first, failures, maxLatency, totalLatency, snapshot;
        void update(String key,String raw, long at, long ms) {
            if(calls++==0)first=at;
            maxLatency=Math.max(maxLatency,ms);totalLatency+=ms;
            if(failure(key,raw)){
                failures++;
                String reason=raw.equals("SecurityException")?"Acesso restrito":raw.equals("NoSuchMethodException")?"Método ausente":
                        raw.equals("-10011") || raw.equals("-10013")?"Erro SDK "+raw:
                        raw.endsWith("Exception") || raw.endsWith("Error")?"Exceção":"Sentinela ou indisponível";
                faults.merge(reason,1L,Long::sum);
            }
            if(!raw.equals(value))lastChange=at;
            if(value!=null && !value.equals(raw)) changes++;
            value=raw; last=at; latency=ms;
            try {
                double n=Double.parseDouble(raw);
                if(SongProSignalCatalog.isEvRpmSentinel(key,raw)) n=0.0;
                if(Double.isFinite(n) && !failure(key,raw)) {
                    min=min==null?n:Math.min(min,n);
                    max=max==null?n:Math.max(max,n);
                }
            } catch(NumberFormatException ignored) {}
        }
    }
    final EngineeringDecoder features=new EngineeringDecoder();
    private final Map<String,Long> repeats=new TreeMap<>(), unreadable=new TreeMap<>();
    private final List<String> reports=new ArrayList<>();
    private final ArrayDeque<String> readable=new ArrayDeque<>();
    private EngineeringTrial trial;
    final java.util.concurrent.atomic.AtomicLong timestamps=new java.util.concurrent.atomic.AtomicLong();
    private long repeated;
    private static boolean belowThreshold(String key,String previous,String current){
        String step;
        switch(EngineeringLabels.base(key)){
            case "bodywork.legacy.1001.300941320":case "bodywork.push.300941320":step="1";break;
            case "bodywork.legacy.1001.300941336":case "bodywork.push.300941336":step="4";break;
            case "charging.legacy.1009.1145045016":case "charging.push.1145045016":step="1";break;
            default:return false;
        }
        if(failure(key,previous) || failure(key,current))return false;
        try{
            return new java.math.BigDecimal(current).subtract(new java.math.BigDecimal(previous))
                    .abs().compareTo(new java.math.BigDecimal(step))<0;
        }catch(NumberFormatException ignored){return false;}
    }
    synchronized boolean beginTrial(long at,String name){
        if(ended || stopping || paused || trial!=null || reports.size()>=100)return false;
        trial=new EngineeringTrial(at,name);
        event(at,"Marcador","","Início · "+name);
        return true;
    }
    synchronized String trialStatus(){
        return trial==null?"":trial.name+" · "+trial.changed+" registros";
    }
    synchronized void endTrial(long at,String status){
        if(trial==null)return;
        reports.add(trial.report(at,status));
        trial=null;
        event(at,"Marcador","",status);
    }
    synchronized String report(){
        StringBuilder out=new StringBuilder("Intervalos de observação · coincidência não confirma causalidade\n");
        for(String r:reports)out.append(r);
        if(trial!=null)out.append(trial.report(Math.max(heartbeat,trial.start),"Em andamento"));
        return out.toString();
    }
    final long start=System.currentTimeMillis();
    final Map<String,Signal> signals=new TreeMap<>();
    final ArrayDeque<String> events=new ArrayDeque<>(), csv=new ArrayDeque<>(), faultCsv=new ArrayDeque<>(), changes=new ArrayDeque<>();
    private final Map<String,String> details=new LinkedHashMap<>();
    synchronized String detail(String line){return details.get(line);}
    final ArrayDeque<Mark> marks=new ArrayDeque<>();
    final ArrayDeque<Sample> ring=new ArrayDeque<>();
    final Map<String,String> inventory=new TreeMap<>();
    final Map<String,String> a=new TreeMap<>(), b=new TreeMap<>();
    String comparison="Sem comparação";
    volatile String status="Preparando dispositivos";
    volatile boolean stopping;
    volatile EngineeringJournal journal;
    final Queue<String> queuedEvents=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Map<String,String> initial=new TreeMap<>();
    private String automatic="";
    private static boolean failure(String key,String raw){
        return SongProSignalCatalog.availability(key,raw,0,0)!=SongProSignalCatalog.Availability.DISPONIVEL;
    }
    void flush(long at,boolean checkpoint) throws IOException {
        if(journal==null)return;
        String line;
        while((line=queuedEvents.poll())!=null)journal.line("eventos.json",line);
        while((line=queuedLines.poll())!=null)journal.line("historico.txt",line);
        archive(at);
        journal.flush(at);
        if(checkpoint)journal.checkpoint(files(""));
    }
    private final Queue<String> queuedLines=new java.util.concurrent.ConcurrentLinkedQueue<>();
    void finish(){
        endTrial(heartbeat,"Interrompido");
        try{flush(Long.MAX_VALUE,true);}catch(IOException ex){state("Falha de armazenamento · exportação parcial");}
        finally{if(journal!=null)try{journal.close();}catch(IOException ex){state("Erro ao fechar sessão");}}
    }
    volatile boolean paused, ended;
    volatile long heartbeat;
    private int markerCount,previewRemoved,eventEvictions,markerFailures;
    private final StringBuilder markerIndex=new StringBuilder();
    private final Map<String,double[]> ranges=new LinkedHashMap<>();
    private final Map<String,String> latestAnalog=new HashMap<>();
    private static boolean noisy(String k){
        String id=EngineeringLabels.base(k);
        return id.endsWith(".300941320") || id.endsWith(".1145045016");
    }
    private void aggregate(String key,String raw){
        if(!noisy(key))return;
        try{
            double n=Double.parseDouble(raw);
            if(!Double.isFinite(n) || failure(key,raw))return;
            double[] span=ranges.computeIfAbsent(key,k->new double[]{n,n});
            span[0]=Math.min(span[0],n);span[1]=Math.max(span[1],n);
        }catch(NumberFormatException ignored){}
    }
    private synchronized void archive(long at)throws IOException{
        while(!marks.isEmpty() && at>marks.getFirst().at+10000){
            try{journal.line("marcas.txt",marks.getFirst().text.toString());}
            catch(IOException failure){markerFailures++;throw failure;}
            marks.removeFirst();
        }
    }
    long count;
    static final class Sample {
        final long at;
        final String text;
        Sample(long at,String text){this.at=at;this.text=text;}
    }
    static final class Mark {
        final long at;
        final StringBuilder text;
        Mark(long at,String name) {
            this.at=at;
            text=new StringBuilder("\n@ "+at+" ms · "+name+"\n");
        }
        void add(Sample s) {
            if(s.at>=at-15000 && s.at<=at+10000)
                text.append(s.text).append('\n');
        }
    }
    synchronized void mark(long at,String label) {
        if(ended)return;
        label=label.replaceAll("(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}|[a-z0-9]{17,}|[^ ]+@[^ ]+|[+-]?[0-9]{1,3}[.,][0-9]{4,}|[0-9]{8,}","[oculto]")
                .replaceAll("\\p{Cntrl}"," ").trim();
        markerCount++;
        markerIndex.append(at).append(" ms · ").append(label).append('\n');
        Mark m=new Mark(at,label);
        for(Sample s:ring) m.add(s);
        marks.add(m);
        event(at,"Marcador","",label);
    }
    synchronized void nativeEvent(CallbackAudit.Sample e,long processed){
        nativeMeta=e.meta(processed);
        try{
            long at=e.ns/1000000;
            probe.feedback(this,e.key,e.value,at);
            if(e.key.equals("setting.legacy.1023.-1728052840")){timestamps.incrementAndGet();return;}
            Signal old=signals.get(e.key);
            if(e.legacy && old!=null && noisy(e.key)){
                aggregate(e.key,e.value);
                // Conservar transições curtas e limitar fluxos contínuos sem identidade de feature.
                if(at-old.burstStart>=1000){old.burst=0;old.burstStart=at;}
                if(++old.burst>(e.key.endsWith(".300941320")?2:8) && !old.value.equals(e.value)){
                    old.filtered++;old.calls++;old.last=at;count++;return;
                }
            }
            if(e.key.equals("audio.push.1249906718")){
                if(e.value.equals("0") && voiceStart>=0){
                    nativeMeta+=",\"duracaoMs\":"+Math.max(0,at-voiceStart);voiceStart=-1;
                }else if(voiceStart<0 && (e.value.equals("1") || e.value.equals("2")))voiceStart=at;
            }
            push(at,e.key,e.value);
            if(e.key.equals("bodywork.push.692060186") || e.key.equals("bodywork.push.1074790418") ||
                    e.key.equals("bodywork.push.1074790454")){
                String state=SongProSignalCatalog.trunk(value("bodywork.push.692060186"),
                        value("bodywork.push.1074790418"),value("bodywork.push.1074790454"));
                if(!state.equals("Indeterminado") && !state.equals(trunkState))
                    event(at,"Porta-malas (derivado)",trunkState,state);
                trunkState=state;
            }
        }finally{nativeMeta="";}
    }
    private String value(String key){Signal s=signals.get(key);return s==null?null:s.value;}
    synchronized void key(long at,String key,String value){
        if(ended || stopping || paused)return;
        audit.key(key);
        event(at,"Tecla "+key,"",value);
    }
    private void event(long at,String key,String old,String raw) {
        if(events.size()>=5000){events.removeFirst();eventEvictions++;}
        int pos=key.indexOf(".push.");
        String source=key.startsWith("Tecla ")?"KeyEvent":key.contains(".legacy.")?"push":
                key.endsWith("(derivado)")?"derivado":pos<0?(key.equals("Marcador")?"manual":"consulta"):"push";
        String id=pos<0?"":key.substring(pos+6).split("@")[0];
        String feature=id.matches("-?[0-9]+")?",\"featureId\":"+id:"";
        events.add("{\"origem\":\""+source+"\""+feature+nativeMeta+",\"ms\":"+at+",\"sinal\":"+JSONObject.quote(key)+",\"antes\":"+JSONObject.quote(old)
                +",\"depois\":"+JSONObject.quote(raw)+"}");
        if(journal!=null)queuedEvents.offer(events.getLast());

        String text=key.startsWith("Tecla ") || key.endsWith("(derivado)")?key+" · "+raw:
                EngineeringLabels.change(key,failure(key,old)?"":old,raw,features);
        String line=at+" ms   "+text;
        if(!key.equals("Marcador") && failure(key,raw)){
            line=at+" ms   "+key+" · indisponível ("+raw+")";
        }else{
            if(noisy(key)){
                String previous=latestAnalog.put(key,line);
                if(previous!=null){changes.remove(previous);details.remove(previous);}
            }
            if(changes.size()>=300){details.remove(changes.removeLast());previewRemoved++;}
            String interpretation=text.startsWith("[NOVO]")?"Nome oficial · significado pendente":
                    text.startsWith("[DESCONHECIDO]")?"Sem interpretação":"Tradução diagnóstica";
            details.put(line,source+" · "+key+"\n"+(old.isEmpty()?"":old+" → ")+raw+"\n"+interpretation);
            changes.addFirst(line);
            if(trial!=null && !key.equals("Marcador"))trial.add(at,text);
            if(journal!=null)queuedLines.offer(line);
            else {
                if(readable.size()>=5000)readable.removeFirst();
                readable.add(line);
            }
        }
        Sample sample=new Sample(at,line);
        Sample head;
        while((head=ring.peek())!=null && (head.at<at-15000 || ring.size()>=3000)) ring.remove();
        ring.add(sample);
        for(Mark m:marks) m.add(sample);
    }
    synchronized void record(long at,String key,String raw,long ms) {
        if(ended) return;
        Signal signal=signals.computeIfAbsent(key,k->new Signal());
        boolean first=signal.value==null;
        boolean changed=!first && !raw.equals(signal.value);
        if(changed)event(at,key,signal.value.equals("FORMATO_RESTRITO")?"":signal.value,raw);
        signal.update(key,raw,at,ms);
        String reason=first?"inicial":changed?"mudança":at-signal.snapshot>=30000?"periódico":null;
        if(reason!=null){
            if(first || reason.equals("periódico"))signal.snapshot=at;
            String line=at+";"+key+";"+raw+";"+ms+";"+reason;
            if(journal!=null)try {
                journal.line("sinais.csv",line);
                if(failure(key,raw))journal.line("falhas.csv",line);
            }catch(IOException e){throw new UncheckedIOException(e);}
            else {
                csv.add(line);
                if(failure(key,raw))faultCsv.add(line);
            }
        }
        count++;
    }
    synchronized void push(long at,String key,String raw){
        if(ended)return;
        if(EngineeringLabels.base(key).equals("setting.push.-1728052840")){
            timestamps.incrementAndGet();
            return;
        }
        aggregate(key,raw);
        Signal old=signals.get(key);
        if(old!=null && !raw.equals(old.value) && belowThreshold(key,old.value,raw)){
            // Compare future samples against the last published value, not each small step.
            old.filtered++;
            old.calls++;
            old.last=at;
            count++;
            return;
        }
        int pos=key.indexOf(".push.");
        if(old==null && pos>=0)try{
            String name=features.names.get(Integer.parseInt(key.substring(pos+6).split("@")[0]));
            if(name!=null)info(key+".nome",name);
        }catch(NumberFormatException ignored){}
        if(raw.equals("FORMATO_RESTRITO")){
            unreadable.merge(key,1L,Long::sum);
            if(trial!=null)trial.count(EngineeringLabels.change(key,"","ilegível",features),true);
            if(old!=null && !raw.equals(old.value)){
                count++;old.calls++;old.failures++;old.last=at;old.faults.merge("Formato restrito",1L,Long::sum);
                String row=at+";"+key+";"+raw+";0;indisponível";
                if(journal!=null && Long.valueOf(1L).equals(unreadable.get(key)))try{journal.line("falhas.csv",row);}
                catch(IOException ex){throw new UncheckedIOException(ex);}
                else if(journal==null && Long.valueOf(1L).equals(unreadable.get(key)))faultCsv.add(row);
                return;
            }
        }
        if(old==null && !failure(key,raw))event(at,key,"",raw);
        else if(old!=null && raw.equals(old.value)){
            repeated++;
            repeats.merge(key,1L,Long::sum);
            if(trial!=null && !failure(key,raw))trial.count(key,false);
        }
        record(at,key,raw,0);
    }
    synchronized void automatic(boolean first,Map<String,String> values,long at){
        if(first){initial.putAll(values);automatic="Início automático "+at+" ms · "+values.size()+" sinais";return;}
        StringBuilder out=new StringBuilder(automatic).append("\nFim automático ").append(at).append(" ms\n");
        for(String k:values.keySet())if(!Objects.equals(initial.get(k),values.get(k)))
            out.append(k).append("   ").append(initial.getOrDefault(k,"—")).append(" → ").append(values.get(k)).append('\n');
        automatic=out.toString();
    }
    synchronized void missed(long at,String label){
        mark(at,"Não detectou · "+label);
        marks.getLast().text.append("Estado completo em sinais.csv · consulte o instante da marca\n");
    }
    synchronized void capture(boolean first,Map<String,String> fresh,long at) {
        Map<String,String> dest=first?a:b;
        dest.clear(); dest.putAll(fresh);
        if(first){ b.clear(); comparison="A em "+at+" ms · "+a.size()+" sinais";return; }
        Set<String> keys=new TreeSet<>(a.keySet());keys.addAll(b.keySet());
        StringBuilder diff=new StringBuilder(comparison.split("\n")[0]+"\nB em "+at+" ms\n");
        int n=0;
        for(String k:keys) if(!Objects.equals(a.get(k),b.get(k))) {
            diff.append(k+"   "+a.getOrDefault(k,"—")+" → "+b.getOrDefault(k,"—")+"\n"); n++;
        }
        comparison=diff+(n==0?"Nenhuma diferença":n+" diferenças");
    }
    private Map<String,String> baseline;
    synchronized void liveComparison(boolean start){
        baseline=start?new TreeMap<>():null;
        if(start)signals.forEach((key,s)->baseline.put(key,s.value));
    }
    private static boolean unknown(String key){
        return SongProSignalCatalog.lookup(key).confidence==SongProSignalCatalog.Confidence.DESCONHECIDO;
    }
    private String differences(String filter){
        StringBuilder out=new StringBuilder("Antes → Ação → Depois · ao vivo\n");
        int count=0;
        for(Map.Entry<String,Signal> e:signals.entrySet()){
            String key=e.getKey(), old=baseline.get(key), value=e.getValue().value;
            if(!matches(key,filter) || Objects.equals(old,value))continue;
            if(unknown(key))out.append("[DESCONHECIDO] ");
            out.append(key).append("   ").append(old==null?"—":old).append(" → ").append(value).append('\n');
            count++;
        }
        return out.append(count).append(" diferenças").toString();
    }
    String display(int tab,String filter,int limit){return display(tab,filter,limit,false);}
    synchronized String display(int tab,String filter,int limit,boolean onlyNew) {
        return display(tab,filter,limit,onlyNew,0);
    }
    synchronized String display(int tab,String filter,int limit,boolean onlyNew,int quick) {
        if(tab==2 && baseline!=null)return differences(filter);
        if(tab==4)return report();
        if(tab==2) return comparison+"\n"+automatic;
        StringBuilder out=new StringBuilder();
        if(tab==0) {
            if(!onlyNew && limit>4)for(Map.Entry<String,double[]> entry:ranges.entrySet()){
                if(!matches(entry.getKey(),filter))continue;
                double[] span=entry.getValue();
                out.append(entry.getKey()).append(" · mín ").append(span[0]).append(" / máx ").append(span[1]).append('\n');
            }
            for(String line:changes) {
                if(onlyNew && !line.contains(" ms   [NOVO] ") && !line.contains(" ms   [DESCONHECIDO] "))continue;
                if(!matches(line,filter) && !matches(details.getOrDefault(line,""),filter))continue;
                out.append(line).append('\n'); if(--limit==0) break;
            }
            if(out.length()==0) return "Aguardando alterações…";
        } else if(tab==1) {
            for(Map.Entry<String,Signal> e:signals.entrySet()) if(matches(e.getKey(),filter)){
                Signal s=e.getValue();
                boolean failed=failure(e.getKey(),s.value);
                if((quick==1 && s.changes==0) || (quick==2 && (failed || !unknown(e.getKey())))
                        || (quick==3 && !failed))continue;
                String label=EngineeringLabels.label(e.getKey(),s.value);
                out.append(label).append(e.getKey());
                if(!label.contains(": "))out.append("   ").append(failure(e.getKey(),s.value)?"Indisponível":s.value);
                out.append("   ·   ")
                   .append(s.changes).append(" mudanças   ·   ").append(s.latency).append(" ms");
                out.append(" · ").append(s.calls).append(" leituras · ").append(s.failures).append(" falhas");
                String inv=inventory.get(e.getKey());
                if(inv!=null && inv.startsWith("Suspenso"))out.append(" · suspenso");
                if(repeats.containsKey(e.getKey()))out.append(" · repetições ").append(repeats.get(e.getKey()));
                if(s.calls>1)out.append(" · intervalo médio ").append((s.last-s.first)/(s.calls-1)).append(" ms");
                out.append(" · idade ").append(Math.max(0,heartbeat-s.last)).append(" ms");
                if(s.min!=null) out.append("   ·   mín ").append(s.min).append("   máx ").append(s.max);
                out.append('\n');
            }
        } else for(Map.Entry<String,String> e:inventory.entrySet())
            if(matches(e.toString(),filter)) out.append(e.getKey()).append("   ").append(e.getValue()).append('\n');
        return out.toString();
    }
    private boolean matches(String value,String filter) {
        if(filter.startsWith("@")){
            String prefix=filter.substring(1).trim()+".";
            return value.startsWith(prefix)||value.contains(" · "+prefix);
        }
        return value.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT));
    }
    synchronized String summary(){
        return status+"  ·  "+signals.size()+" sinais  ·  "+count+" leituras  ·  "+markerCount+" marcas · "+repeated+" repetições agrupadas";
    }
    synchronized void info(String name,String value){inventory.put(name,value);}
    synchronized void state(String message){status=message;}
    private synchronized Map<String,String> files(String build) {
        Map<String,String> result=new LinkedHashMap<>();
        result.put("resumo.txt",build+"\nInício (Unix ms) "+start+"\n"+summary()+"\nColeta automática"+
                "\nRemoções da prévia em memória "+previewRemoved+"\nEvicções de eventos em memória "+eventEvictions+"\nFalhas de gravação de marcas "+markerFailures+"\n"+markerIndex+"\nTempos relativos ao início em ms. Marcadores de −15 s a +10 s, conforme coleta disponível.");
        if(journal==null)result.put("sinais.csv",EngineeringJournal.HEADER+"\n"+(csv.isEmpty()?"":String.join("\n",csv)+"\n"));
        if(journal==null)result.put("eventos.json","["+String.join(",\n",events)+"]");
        result.put("comparacoes.txt",comparison+"\n"+automatic);
        Map<String,Object> performance=new TreeMap<>();
        Map<String,Integer> confidence=new TreeMap<>(),availability=new TreeMap<>();
        Map<String,Object> quality=new TreeMap<>();
        for(Map.Entry<String,Signal> entry:signals.entrySet()){
            Signal s=entry.getValue();
            Map<String,Number> stats=new LinkedHashMap<>();
            stats.put("filtradas",s.filtered);
            stats.put("repetições",repeats.getOrDefault(entry.getKey(),0L));
            stats.put("semDecodificação",unreadable.getOrDefault(entry.getKey(),0L));
            stats.put("leituras",s.calls);stats.put("mudanças",s.changes);stats.put("falhas",s.failures);
            stats.put("latenciaMaxMs",s.maxLatency);stats.put("latenciaMediaMs",(double)s.totalLatency/s.calls);
            if(s.last>s.first)stats.put("hz",1000d*(s.calls-1)/(s.last-s.first));
            performance.put(entry.getKey(),stats);
            String key=entry.getKey();
            SongProSignalCatalog.Definition definition=SongProSignalCatalog.lookup(key);
            String status=SongProSignalCatalog.availability(key,s.value,Math.max(0,heartbeat-s.last),30000).name();
            confidence.merge(definition.confidence.name(),1,Integer::sum);
            availability.merge(status,1,Integer::sum);
            Map<String,Object> row=new LinkedHashMap<>();
            row.put("confiança",definition.confidence.name());row.put("disponibilidade",status);
            row.put("natureza",definition.kind.name());row.put("nome",definition.title);
            row.put("sucessoPct",Math.round(10000d*(s.calls-s.failures)/s.calls)/100d);
            row.put("ultimoValorAlteradoMs",s.lastChange);
            row.put("falhas",new TreeMap<>(s.faults));
            row.put("comportamento",s.failures==s.calls?"Sem leitura válida":s.failures>0?"Intermitente":
                    s.calls==1?"Amostra única":s.changes==0?"Sem mudança observada":"Variável");
            quality.put(key,row);
        }
        long ticks=timestamps.get();
        if(ticks>0)performance.put("setting.push.-1728052840",Collections.singletonMap("leituras",ticks));
        result.put("desempenho.json",new JSONObject(performance).toString());
        result.put("falhas.csv",EngineeringJournal.HEADER+"\n"+(faultCsv.isEmpty()?"":String.join("\n",faultCsv)+"\n"));
        Map<String,Object> capabilities=new TreeMap<>(inventory);
        Map<String,Object> counters=audit.snapshot();
        capabilities.put("callbacks",counters);capabilities.put("qualidade",quality);
        capabilities.put("confiança",confidence);capabilities.put("disponibilidade",availability);
        result.put("capacidades.json",new JSONObject(capabilities).toString());
        result.put("resumo.txt",result.get("resumo.txt")+"\nConfiança "+confidence+"\nDisponibilidade "+availability+
                "\nCorrelação estimada em 20 ms. Ambiguidades contam ocorrências. Exclusivos são candidatos.\n"+
                new JSONObject(counters));
        StringBuilder notes=new StringBuilder(report());
        if(!unreadable.isEmpty())notes.append("\nSem decodificação (total por sinal)\n").append(unreadable).append('\n');
        notes.append("\nMarcadores\n");
        for(Mark m:marks) notes.append(m.text);
        notes.append("\nLinha do tempo\n");
        if(journal==null)notes.append(String.join("\n",readable));
        result.put("observacoes.txt",notes.toString());
        return result;
    }
    File save(File folder,String build) throws IOException {
        if(journal!=null){
            flush(Long.MAX_VALUE,true);
            journal.syncAll();
            return EngineeringJournal.export(journal.dir,folder,build);
        }
        if(folder==null) throw new IOException("Documentos indisponível");
        Files.createDirectories(folder.toPath());
        File tmp=File.createTempFile("engenharia-", ".tmp",folder);
        File dest=new File(folder,"BYDMax-Engenharia-"+start+"-"+System.currentTimeMillis()+".zip");
        try {
            Map<String,String> data=files(build);
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                for(Map.Entry<String,String> entry:data.entrySet()) {
                    zip.putNextEntry(new ZipEntry(entry.getKey()));
                    zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
                }
            }
            try(ZipFile check=new ZipFile(tmp)){
                for(String name:data.keySet()) if(check.getEntry(name)==null) throw new IOException("ZIP incompleto");
            }
            Files.move(tmp.toPath(),dest.toPath());
            return dest;
        } finally {Files.deleteIfExists(tmp.toPath());}
    }
}
