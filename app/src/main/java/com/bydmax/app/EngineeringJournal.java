package com.bydmax.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Um único escritor. O ZIP pode ser recuperado sem carregar o histórico em memória. */
final class EngineeringJournal {
    final File dir;
    private final Map<String,BufferedWriter> writers=new HashMap<>();
    private long bytes, flushAt;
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
    }
    void line(String name,String text) throws IOException {
        BufferedWriter out=writers.get(name);
        if(out==null){
            out=Files.newBufferedWriter(new File(dir,name).toPath(),StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            writers.put(name,out);
        }
        if(bytes>128L*1024*1024)throw new IOException("Limite de sessão");
        out.write(text);out.newLine();bytes+=text.length()+1;
    }
    @android.annotation.SuppressLint("UsableSpace")
    void flush(long at) throws IOException {
        if(at<flushAt)return;
        for(BufferedWriter out:writers.values())out.flush();
        if(dir.getUsableSpace()<16L*1024*1024)throw new IOException("Espaço insuficiente");
        flushAt=at+1000;
    }
    void checkpoint(Map<String,String> files) throws IOException {
        for(String name:META){
            String content=files.get(name);
            if(content==null)continue;
            Path tmp=new File(dir,name+".part").toPath();
            Files.write(tmp,content.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp,new File(dir,name).toPath(),StandardCopyOption.REPLACE_EXISTING);
        }
    }
    void close() throws IOException {
        IOException failure=null;
        for(Writer w:writers.values())try{w.close();}catch(IOException e){failure=e;}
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
            if(check.size()!=8 || check.getEntry("sinais.csv")==null)throw new IOException("ZIP incompleto");
            try(BufferedReader csv=new BufferedReader(new InputStreamReader(
                    check.getInputStream(check.getEntry("sinais.csv")),StandardCharsets.UTF_8))){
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
                    }else if(file.isFile())Files.copy(file.toPath(),zip);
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
