package com.bydmax.app;

import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;

/** Tempo relativo monotônico em ms. Nenhuma consulta à HAL dentro do lock. */
final class EngineeringSession {
    static final class Signal {
        String value;
        Double min, max;
        long last, changes, latency, calls, first, failures, maxLatency, totalLatency, snapshot;
        void update(String raw, long at, long ms) {
            if(calls++==0)first=at;
            maxLatency=Math.max(maxLatency,ms);totalLatency+=ms;
            if(failure(raw))failures++;
            if(value!=null && !value.equals(raw)) changes++;
            value=raw; last=at; latency=ms;
            try {
                double n=Double.parseDouble(raw);
                if(Double.isFinite(n) && !VehicleCapabilities.absent(n) && n!=-2147482645d && n!=8191) {
                    min=min==null?n:Math.min(min,n);
                    max=max==null?n:Math.max(max,n);
                }
            } catch(NumberFormatException ignored) {}
        }
    }
    final long start=System.currentTimeMillis();
    final Map<String,Signal> signals=new TreeMap<>();
    final ArrayDeque<String> events=new ArrayDeque<>(), csv=new ArrayDeque<>(), changes=new ArrayDeque<>();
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
    private static boolean failure(String raw){
        return raw.endsWith("Exception") || raw.endsWith("Error") || raw.equals("NULL") ||
                raw.equals("FORMATO_RESTRITO") || raw.equals("65535") || raw.equals("-10011") ||
                raw.equals("-10013") || raw.equals("-2.147482645E9");
    }
    void flush(long at,boolean checkpoint) throws IOException {
        if(journal==null)return;
        String line;
        while((line=queuedEvents.poll())!=null)journal.line("eventos.json",line);
        journal.flush(at);
        if(checkpoint)journal.checkpoint(files(""));
    }
    void finish(){
        try{flush(Long.MAX_VALUE,true);}catch(IOException ex){state("Falha de armazenamento · exportação parcial");}
        finally{if(journal!=null)try{journal.close();}catch(IOException ex){state("Erro ao fechar sessão");}}
    }
    volatile boolean paused, ended;
    volatile long heartbeat;
    int discarded;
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
            if(s.at>=at-15000 && s.at<=at+10000 && text.length()<48000)
                text.append(s.text).append('\n');
        }
    }
    synchronized void mark(long at,String label) {
        if(marks.size()>=32) { marks.removeFirst(); discarded++; }
        Mark m=new Mark(at,label);
        for(Sample s:ring) m.add(s);
        marks.add(m);
        event(at,"Marcador","",label);
    }
    private void event(long at,String key,String old,String raw) {
        if(events.size()>=5000){events.removeFirst();discarded++;}
        int pos=key.indexOf(".push.");
        String source=pos<0?(key.equals("Marcador")?"manual":"consulta"):"push";
        String id=pos<0?"":key.substring(pos+6);
        String feature=id.matches("-?[0-9]+")?",\"featureId\":"+id:"";
        events.add("{\"origem\":\""+source+"\""+feature+",\"ms\":"+at+",\"sinal\":"+JSONObject.quote(key)+",\"antes\":"+JSONObject.quote(old)
                +",\"depois\":"+JSONObject.quote(raw)+"}");
        if(journal!=null)queuedEvents.offer(events.getLast());
        if(changes.size()>=300) changes.removeFirst();
        String line=at+" ms   "+key+"   "+old+" → "+raw;
        if(key.contains("getWindowOpenPercent(")){
            try {
                int previous=Integer.parseInt(old), current=Integer.parseInt(raw);
                if(previous>=0 && previous<=100 && current>=0 && current<=100)
                    line+="% · "+(current>previous?"abrindo":"fechando");
            } catch(NumberFormatException ignored){}
        }
        changes.addFirst(EngineeringLabels.label(key,raw)+line);
        Sample sample=new Sample(at,line);
        while(!ring.isEmpty() && (ring.peek().at<at-15000 || ring.size()>=3000)) ring.remove();
        ring.add(sample);
        for(Mark m:marks) m.add(sample);
    }
    synchronized void record(long at,String key,String raw,long ms) {
        if(ended) return;
        Signal signal=signals.computeIfAbsent(key,k->new Signal());
        boolean first=signal.value==null;
        boolean changed=!first && !raw.equals(signal.value);
        if(changed)event(at,key,signal.value,raw);
        signal.update(raw,at,ms);
        String reason=first?"inicial":changed?"mudança":at-signal.snapshot>=30000?"periódico":null;
        if(reason!=null){
            if(first || reason.equals("periódico"))signal.snapshot=at;
            String line=at+";"+key+";"+raw+";"+ms+";"+reason;
            if(journal!=null)try {
                journal.line("sinais.csv",line);
                if(failure(raw))journal.line("falhas.csv",line);
            }catch(IOException e){throw new UncheckedIOException(e);}
            else csv.add(line);
        }
        count++;
    }
    synchronized void push(long at,String key,String raw){
        if(ended)return;
        Signal old=signals.get(key);
        if(old==null || raw.equals(old.value))event(at,key,old==null?"":old.value,raw);
        record(at,key,raw,0);
    }
    synchronized void automatic(boolean first,Map<String,String> values,long at){
        if(first){initial.putAll(values);automatic="Início automático "+at+" ms · "+values.size()+" sinais";return;}
        StringBuilder out=new StringBuilder(automatic+"\nFim automático "+at+" ms\n");
        for(String k:values.keySet())if(!Objects.equals(initial.get(k),values.get(k)))
            out.append(k+"   "+initial.getOrDefault(k,"—")+" → "+values.get(k)+"\n");
        automatic=out.toString();
    }
    synchronized void missed(long at,String label){
        mark(at,"Não detectou · "+label);
        Mark mark=marks.getLast();
        for(Map.Entry<String,Signal> e:signals.entrySet()){
            Signal s=e.getValue();
            mark.text.append(e.getKey()+" = "+s.value+" · idade "+(at-s.last)+" ms · "+s.calls+" consultas\n");
        }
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
    synchronized String display(int tab,String filter,int limit) {
        if(tab==2) return comparison+"\n"+automatic;
        StringBuilder out=new StringBuilder();
        if(tab==0) {
            for(String line:changes) if(matches(line,filter)) {
                out.append(line).append('\n'); if(--limit==0) break;
            }
            if(out.length()==0) return "Aguardando alterações…";
        } else if(tab==1) {
            for(Map.Entry<String,Signal> e:signals.entrySet()) if(matches(e.getKey(),filter)){
                Signal s=e.getValue();
                out.append(EngineeringLabels.label(e.getKey(),s.value)).append(e.getKey()).append("   ").append(s.value).append("   ·   ")
                   .append(s.changes).append(" mudanças   ·   ").append(s.latency).append(" ms");
                out.append(" · ").append(s.calls).append(" leituras · ").append(s.failures).append(" falhas");
                if(inventory.getOrDefault(e.getKey(),"").startsWith("Suspenso"))out.append(" · suspenso");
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
        return value.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT));
    }
    synchronized String summary(){
        return status+"  ·  "+signals.size()+" sinais  ·  "+count+" leituras  ·  "+marks.size()+" marcas";
    }
    synchronized void info(String name,String value){inventory.put(name,value);}
    synchronized void state(String message){status=message;}
    private synchronized Map<String,String> files(String build) {
        Map<String,String> result=new LinkedHashMap<>();
        result.put("resumo.txt",build+"\nInício (Unix ms) "+start+"\n"+summary()+"\nColeta automática"+
                "\nRemoções da prévia em memória "+discarded+"\nTempos relativos ao início em ms. Marcadores de −15 s a +10 s, conforme coleta disponível.");
        if(journal==null)result.put("sinais.csv",EngineeringJournal.HEADER+"\n"+String.join("\n",csv));
        if(journal==null)result.put("eventos.json","["+String.join(",\n",events)+"]");
        result.put("comparacoes.txt",comparison+"\n"+automatic);
        Map<String,Object> performance=new TreeMap<>();
        for(Map.Entry<String,Signal> entry:signals.entrySet()){
            Signal s=entry.getValue();
            Map<String,Number> stats=new LinkedHashMap<>();
            stats.put("leituras",s.calls);stats.put("mudanças",s.changes);stats.put("falhas",s.failures);
            stats.put("latenciaMaxMs",s.maxLatency);stats.put("latenciaMediaMs",(double)s.totalLatency/s.calls);
            if(s.last>s.first)stats.put("hz",1000d*(s.calls-1)/(s.last-s.first));
            performance.put(entry.getKey(),stats);
        }
        result.put("desempenho.json",new JSONObject(performance).toString());
        result.put("falhas.csv",EngineeringJournal.HEADER+"\n");
        result.put("capacidades.json",new JSONObject(inventory).toString());
        StringBuilder notes=new StringBuilder();
        for(Mark m:marks) notes.append(m.text);
        result.put("observacoes.txt",notes.toString());
        return result;
    }
    File save(File folder,String build) throws IOException {
        if(journal!=null)return EngineeringJournal.export(journal.dir,folder,build);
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
