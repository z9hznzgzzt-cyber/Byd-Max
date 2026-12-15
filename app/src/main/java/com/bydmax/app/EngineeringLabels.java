package com.bydmax.app;

final class EngineeringLabels {
    private static final String[] WINDOWS={"","Motorista","Passageiro","Traseiro Esq.","Traseiro Dir."};
    private static String provisional(String text){return text+" (provisório) · ";}
    static String label(String key,String raw){
        if(raw.equals("65535") || raw.equals("-10011") || raw.equals("-10013") || raw.equals("-2.147482645E9"))
            return "Indisponível · ";
        if(key.contains("getWindowOpenPercent(")){
            int i=Character.digit(key.charAt(key.length()-2),10);
            if(i>0 && i<=4)return "Vidro "+WINDOWS[i]+" · ";
        }
        if(key.contains("getTyrePressureValue"))return provisional("Pressão em kPa");
        if(key.contains("getDoorLockStatus"))return "Trava não confirmada · ";
        if(key.contains("getEngineSpeed") && raw.equals("8191"))return "RPM suspeita · indisponível · ";
        String value=change(key,"",raw,null);
        return value.startsWith("[")?"":value+" · ";
    }

    static String base(String key){
        int split=key.indexOf('@');
        return split<0?key:key.substring(0,split);
    }

    static String change(String key,String old,String raw,EngineeringDecoder decoder){
        if(key.equals("Marcador"))return "● "+raw;
        if(SongProSignalCatalog.availability(key,raw,0,0)!=SongProSignalCatalog.Availability.DISPONIVEL)
            return "Indisponível";
        SongProSignalCatalog.Definition def=SongProSignalCatalog.lookup(key);
        if(def.confidence!=SongProSignalCatalog.Confidence.DESCONHECIDO && !key.contains("getWindowOpenPercent(")){
            return def.title+": "+(old.isEmpty()?"":display(key,old,def)+" → ")+display(key,raw,def);
        }
        String title;
        if(key.contains("getWindowOpenPercent(")){
            int i=Character.digit(key.charAt(key.length()-2),10);
            if(i>0 && i<=4 && old.isEmpty())return "Vidro "+WINDOWS[i]+": "+raw+"%";
            if(i>0 && i<=4)try{
                int a=Integer.parseInt(old),b=Integer.parseInt(raw);
                if(a>=0 && b>=0 && a<=100 && b<=100)
                    return "Vidro "+WINDOWS[i]+": "+a+"% → "+b+"% · "+(b>a?"abrindo":"fechando");
            }catch(NumberFormatException ignored){}
        }
        int pos=key.indexOf(".push.");
        title="[DESCONHECIDO] "+key;
        if(pos>=0 && decoder!=null){
            String id=key.substring(pos+6).split("@")[0];
            try{
                String name=decoder.names.get(Integer.parseInt(id));
                if(name!=null)title="[NOVO] "+name+" · "+key;
            }catch(NumberFormatException ignored){}
        }
        return title+": "+(old.isEmpty()?"":old+" → ")+raw;
    }
    private static String display(String key,String raw,SongProSignalCatalog.Definition def){
        return SongProSignalCatalog.availability(key,raw,0,0)==SongProSignalCatalog.Availability.DISPONIVEL
                ?def.format(raw):"Indisponível";
    }
}
