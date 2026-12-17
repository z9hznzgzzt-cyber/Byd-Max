package com.bydmax.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Um único escritor. O ZIP pode ser recuperado sem carregar o histórico em memória. */
final class EngineeringJournal {
    private static final class Sink {
        final FileOutputStream fos;
        final BufferedWriter writer;
        Sink(File file) throws IOException {
            fos=new FileOutputStream(file,true);
            writer=new BufferedWriter(new OutputStreamWriter(fos,StandardCharsets.UTF_8));
        }
        void flushAndSync() throws IOException {
            writer.flush();
            fos.flush();
            fos.getFD().sync();
        }
        void close() throws IOException {
            try{flushAndSync();}finally{writer.close();}
        }
    }
    final File dir;
    private final Map<String,Sink> writers=new HashMap<>();
    private long bytes, flushAt;
    private boolean closed;
    static final String HEADER="ms;sinal;valor_bruto;latencia_ms;tipo";
    static final String[] STREAMS={"sinais.csv","eventos.json","falhas.csv"};
    static final String[] META={"resumo.txt","capacidades.json","comparacoes.txt","observacoes.txt","desempenho.json"};

    @android.annotation.SuppressLint("UsableSpace")
    EngineeringJournal(File parent,long start) throws IOException {
        Files.createDirectories(parent.toPath());
        File fresh=new File(parent,"eng-"+start);
        while(fresh.exists())fresh=new File(parent,"eng-"+(++start));
        Files.createDirectory(fresh.toPath());
        dir=fresh;
        if(dir.getUsableSpace()<32L*1024*1024)throw new IOException("Espaço insuficiente");
        line(STREAMS[0],HEADER);line(STREAMS[2],HEADER);
        syncAll();
    }
    synchronized void line(String name,String text) throws IOException {
        if(closed)return;
        Sink out=writers.get(name);
        if(out==null){
            out=new Sink(new File(dir,name));
            writers.put(name,out);
        }
        if(bytes>128L*1024*1024)throw new IOException("Limite de sessão");
        out.writer.write(text);out.writer.newLine();bytes+=text.length()+1;
    }
    @android.annotation.SuppressLint("UsableSpace")
    synchronized void flush(long at) throws IOException {
        if(closed)return;
        if(at!=Long.MAX_VALUE && at<flushAt)return;
        for(Sink out:writers.values())out.writer.flush();
        if(at==Long.MAX_VALUE){
            for(Sink out:writers.values())out.flushAndSync();
        }
        if(dir.getUsableSpace()<16L*1024*1024)throw new IOException("Espaço insuficiente");
        if(at!=Long.MAX_VALUE)flushAt=at+1000;
    }
    synchronized void syncAll() throws IOException {
        if(closed)return;
        for(Sink out:writers.values())out.flushAndSync();
    }
    synchronized void checkpoint(Map<String,String> files) throws IOException {
        for(String name:META){
            String content=files.get(name);
            if(content==null)continue;
            Path tmp=new File(dir,name+".part").toPath();
            Files.write(tmp,content.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp,new File(dir,name).toPath(),StandardCopyOption.REPLACE_EXISTING);
        }
    }
    synchronized void close() throws IOException {
        if(closed)return;
        closed=true;
        IOException failure=null;
        for(Sink w:writers.values())try{w.close();}catch(IOException e){failure=e;}
        writers.clear();
        if(failure!=null)throw failure;
    }
    static final class EmptySession extends IOException {}
    private static boolean hasReadings(BufferedReader in)throws IOException{
        if(!HEADER.equals(in.readLine()))return false;
        String row;
        while((row=in.readLine())!=null){
            String[] parts=row.split(";",5);
            if(parts.length==5 && !parts[1].isEmpty() && !parts[2].isEmpty() && !parts[4].isEmpty())return true;
        }
        return false;
    }
    private static boolean recoverable(File dir){
        try(BufferedReader in=Files.newBufferedReader(new File(dir,"sinais.csv").toPath())){
            return hasReadings(in);
        }catch(IOException ex){return false;}
    }
    private static void verify(File file)throws IOException{
        try(ZipFile check=new ZipFile(file)){
            ZipEntry signalsEntry=check.getEntry("sinais.csv");
            ZipEntry faultsEntry=check.getEntry("falhas.csv");
            if(check.size()!=8 || signalsEntry==null || faultsEntry==null || signalsEntry.getSize()==0 || faultsEntry.getSize()==0)
                throw new IOException("ZIP incompleto");
            try(BufferedReader csv=new BufferedReader(new InputStreamReader(
                    check.getInputStream(signalsEntry),StandardCharsets.UTF_8))){
                if(!hasReadings(csv))throw new EmptySession();
            }
        }
    }
    static File latest(File parent){
        File[] sessions=parent.listFiles(f->f.isDirectory() && f.getName().matches("eng-[0-9]+")
                && recoverable(f));
        return sessions==null || sessions.length==0?null:Collections.max(Arrays.asList(sessions));
    }
    static File export(File dir,File folder,String build) throws IOException {
        if(folder==null)throw new IOException("Sem pasta");
        if(!recoverable(dir))throw new EmptySession();
        Files.createDirectories(folder.toPath());
        File tmp=File.createTempFile("engenharia-",".tmp",folder);
        String prefix="BYDMax-Engenharia-"+dir.getName().substring(4)+"-";
        long exported=System.currentTimeMillis();
        File dest=new File(folder,prefix+exported+".zip");
        while(dest.exists())dest=new File(folder,prefix+(++exported)+".zip");
        try{
            try(FileOutputStream fos=new FileOutputStream(tmp);
                ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(fos))){
                for(String name:META){
                    zip.putNextEntry(new ZipEntry(name));
                    if(name.equals("resumo.txt"))zip.write((build+"\n").getBytes(StandardCharsets.UTF_8));
                    Path path=new File(dir,name).toPath();
                    if(Files.exists(path))Files.copy(path,zip);
                    else if(name.endsWith(".json"))zip.write("{}".getBytes(StandardCharsets.UTF_8));
                    Path archived=new File(dir,"marcas.txt").toPath();
                    if(name.equals("observacoes.txt") && Files.exists(archived))Files.copy(archived,zip);
                    Path history=new File(dir,"historico.txt").toPath();
                    if(name.equals("observacoes.txt") && Files.exists(history))Files.copy(history,zip);
                    zip.closeEntry();
                }
                for(String name:STREAMS){
                    zip.putNextEntry(new ZipEntry(name));
                    File file=new File(dir,name);
                    if(name.equals("eventos.json")){
                        zip.write('[');boolean first=true;
                        if(file.isFile())try(BufferedReader in=Files.newBufferedReader(file.toPath())){
                            String line;
                            while((line=in.readLine())!=null){
                                if(!line.endsWith("}"))continue;
                                if(!first)zip.write(',');
                                zip.write(line.getBytes(StandardCharsets.UTF_8));first=false;
                            }
                        }
                        zip.write(']');
                    }else if(file.isFile() && file.length()>0){
                        Files.copy(file.toPath(),zip);
                    }else if(name.equals("falhas.csv")){
                        zip.write((HEADER+"\n").getBytes(StandardCharsets.UTF_8));
                    }
                    zip.closeEntry();
                }
                zip.finish();
                zip.flush();
                fos.flush();
                fos.getFD().sync();
            }
            verify(tmp);
            long size=tmp.length();
            try{
                Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
            }catch(AtomicMoveNotSupportedException unsupported){
                // Some Android 10 FUSE volumes support regular moves only.
                Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
            try{
                if(dest.length()!=size || size<=0)throw new IOException("Tamanho de ZIP inválido");
                verify(dest);
                return dest;
            }catch(IOException | RuntimeException error){
                try{Files.deleteIfExists(dest.toPath());}
                catch(IOException cleanup){error.addSuppressed(cleanup);}
                throw error;
            }
        }finally{Files.deleteIfExists(tmp.toPath());}
    }
}
