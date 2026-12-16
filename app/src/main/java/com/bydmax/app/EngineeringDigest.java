package com.bydmax.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

final class EngineeringDigest {
    private static final java.util.ArrayDeque<String> recent=new java.util.ArrayDeque<>();

    static void record(String line){
        long now=System.currentTimeMillis();
        synchronized(EngineeringDigest.class){
            if(recent.size()==40)recent.removeLast();
            recent.addFirst(now+" "+line);
        }
        EngineeringService service=EngineeringService.live;
        if(service!=null && service.data!=null)service.data.info("comando."+now,line);
        if(service!=null)android.util.Log.i("BYDMaxEngineering",line);
    }

    static String compact(String... parts){
        StringBuilder out=new StringBuilder();
        for(String s:parts){
            int bytes=0;
            for(int i=0;i<s.length();){
                int cp=s.codePointAt(i);
                bytes+=cp<128?1:cp<2048?2:cp<65536?3:4;
                if(bytes>14800/parts.length)break;
                out.appendCodePoint(cp);
                i+=Character.charCount(cp);
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static String read(ZipFile zip,String name)throws IOException{
        try(Reader in=new InputStreamReader(zip.getInputStream(zip.getEntry(name)),StandardCharsets.UTF_8)){
            char[] buf=new char[3500];
            int n=0;
            while(n<buf.length){
                int count=in.read(buf,n,buf.length-n);
                if(count<0)break;
                n+=count;
            }
            return new String(buf,0,n);
        }
    }

    static void save(android.content.Context context,File file)throws IOException{
        String snapshot=VehicleCapabilities.detect(context,new BydVehicleRepository(context)).snapshot();
        android.util.Log.i("BYDMaxEngineering",snapshot);
        String history;
        synchronized(EngineeringDigest.class){history=String.join("\n",recent);}
        try(ZipFile zip=new ZipFile(file)){
            String text=compact(file.getName()+"\n"+read(zip,"resumo.txt"),"Hardware\n"+snapshot,
                    "Comandos recentes do processo\n"+history,"Deltas\n"+read(zip,"comparacoes.txt"),
                    "Falhas\n"+read(zip,"falhas.csv"));
            android.util.AtomicFile out=new android.util.AtomicFile(new File(file.getParentFile(),"resumo-ia.txt"));
            FileOutputStream stream=out.startWrite();
            try {
                stream.write(text.getBytes(StandardCharsets.UTF_8));
                out.finishWrite(stream);
            } catch(IOException e) {
                out.failWrite(stream);
                throw e;
            }
        }
    }
}
