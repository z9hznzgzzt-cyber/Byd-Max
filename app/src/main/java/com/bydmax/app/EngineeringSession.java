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
        long last, changes, latency;
        void update(String raw, long at, long ms) {
            if(value!=null && !value.equals(raw)) changes++;
            value=raw; last=at; latency=ms;
            try {
                double n=Double.parseDouble(raw);
                if(Double.isFinite(n) && !VehicleCapabilities.absent(n)) {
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
    volatile String profile="Geral";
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
        events.add("{\"ms\":"+at+",\"sinal\":"+JSONObject.quote(key)+",\"antes\":"+JSONObject.quote(old)
                +",\"depois\":"+JSONObject.quote(raw)+"}");
        if(changes.size()>=300) changes.removeFirst();
        String line=at+" ms   "+key+"   "+old+" → "+raw;
        if(key.contains("getWindowOpenPercent(")){
            try {
                int previous=Integer.parseInt(old), current=Integer.parseInt(raw);
                if(previous>=0 && previous<=100 && current>=0 && current<=100)
                    line+="% · "+(current>previous?"abrindo":"fechando");
            } catch(NumberFormatException ignored){}
        }
        changes.addFirst(line);
        Sample sample=new Sample(at,line);
        while(!ring.isEmpty() && (ring.peek().at<at-15000 || ring.size()>=3000)) ring.remove();
        ring.add(sample);
        for(Mark m:marks) m.add(sample);
    }
    synchronized void record(long at,String key,String raw,long ms) {
        if(ended) return;
        Signal signal=signals.computeIfAbsent(key,k->new Signal());
        if(signal.value!=null && !raw.equals(signal.value)) event(at,key,signal.value,raw);
        signal.update(raw,at,ms);
        if(csv.size()>=30000){csv.removeFirst();discarded++;}
        csv.add(at+";"+key+";"+raw+";"+ms);
        count++;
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
        if(tab==2) return comparison;
        StringBuilder out=new StringBuilder();
        if(tab==0) {
            for(String line:changes) if(matches(line,filter)) {
                out.append(line).append('\n'); if(--limit==0) break;
            }
            if(out.length()==0) return "Aguardando alterações…";
        } else if(tab==1) {
            for(Map.Entry<String,Signal> e:signals.entrySet()) if(matches(e.getKey(),filter)){
                Signal s=e.getValue();
                out.append(e.getKey()).append("   ").append(s.value).append("   ·   ")
                   .append(s.changes).append(" mudanças   ·   ").append(s.latency).append(" ms");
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
        result.put("resumo.txt",build+"\nInício (Unix ms) "+start+"\n"+summary()+"\nPerfil "+profile+
                "\nRegistros descartados por limite "+discarded+"\nTempos relativos ao início em ms. Marcadores de −15 s a +10 s, conforme coleta disponível.");
        result.put("sinais.csv","ms;sinal;valor_bruto;latencia_ms\n"+String.join("\n",csv));
        result.put("eventos.json","["+String.join(",\n",events)+"]");
        result.put("comparacoes.txt",comparison);
        result.put("capacidades.json",new JSONObject(inventory).toString());
        StringBuilder notes=new StringBuilder();
        for(Mark m:marks) notes.append(m.text);
        result.put("observacoes.txt",notes.toString());
        return result;
    }
    File save(File folder,String build) throws IOException {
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
