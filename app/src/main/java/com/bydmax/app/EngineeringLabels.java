package com.bydmax.app;

final class EngineeringLabels {
    private static final String[] WINDOWS={"","Motorista","Passageiro","Traseiro esquerdo","Traseiro direito"};
    private static String provisional(String text){return text+" (provisório) · ";}
    static String label(String key,String raw){
        if(key.contains(".push."))return "Evento nativo · ";
        if(raw.equals("65535") || raw.equals("-10011") || raw.equals("-10013") || raw.equals("-2.147482645E9"))
            return "Indisponível · ";
        if(key.contains("getWindowOpenPercent(")){
            int i=Character.digit(key.charAt(key.length()-2),10);
            if(i>0 && i<=4)return "Vidro "+WINDOWS[i]+" · ";
        }
        if(key.contains("getTyrePressureValue"))return provisional("Pressão em kPa");
        if(key.contains("getDoorLockStatus"))return "Trava não confirmada · ";
        if(key.contains("getEngineSpeed") && raw.equals("8191"))return "RPM suspeita · ";
        try{
            int code=Integer.parseInt(raw);
            switch(key){
                case "ac.getAcWindMode()":
                    if(code>=1 && code<=7)return new String[]{"","Rosto","Rosto + pés","Pés","Pés + para-brisa",
                            "Para-brisa","Todas as saídas","Rosto + para-brisa"}[code]+" · ";
                    break;
                case "gearbox.getGearboxAutoModeType()":
                    return provisional(code==1?"P":code==2?"R":code==3?"N":code==4?"D":"Marcha desconhecida");
                case "energy.getEnergyMode()":return provisional(code==1?"EV":code==3?"HEV":"Energia desconhecida");
                case "energy.getOperationMode()":return provisional(code==2?"Sport":code==1?"Normal":"Modo desconhecido");
                case "light.getTurnLightState()":return provisional(code==3?"Seta esquerda":code==5?"Seta direita":code==1?"Setas desligadas":"Setas");
                case "light.getReversingLightState()":return provisional(code==1?"Luz de ré ativa":code==2?"Luz de ré apagada":"Luz de ré");
                case "light.getStopLightState()":return provisional(code==1?"Luz de freio ativa":code==3?"Luz de freio apagada":"Luz de freio");
                case "ac.getAcVentilationState()":return "Ventilação · ";
                case "ac.getAcCompressorMode()":return "Compressor · ";
                case "ac.getAcMaxCoolingState()":return "MAX A/C · ";
                case "audio.getVolume()":return "Volume · ";
            }
        }catch(NumberFormatException ignored){}
        return "";
    }

    static String change(String key,String old,String raw,EngineeringDecoder decoder){
        if(key.equals("Marcador"))return "● "+raw;
        String title;
        String[] states=null;
        switch(key){
            case "gearbox.getGearboxAutoModeType()":title="Marcha";states=new String[]{null,"P","R","N","D"};break;
            case "gearbox.getCurrentGear()":title="Marcha atual";states=new String[]{"N","R","D","P"};break;
            case "ac.getAcTemperatureControlMode()":title="SYNC";states=new String[]{"Ligado","Desligado"};break;
            case "light.getTurnLightFlashState()":title="Pisca-alerta";states=new String[]{null,"Desligado",null,null,null,null,"Ligado"};break;
            case "light.getReversingLightState()":title="Luz de ré";states=new String[]{null,"Ligada","Apagada"};break;
            case "light.getStopLightState()":title="Luz de freio";states=new String[]{null,"Ligada",null,"Apagada"};break;
            case "audio.getVolume()":title="Volume";break;
            case "audio.getNaviVolume()":title="Volume da navegação";break;
            case "android.volumeMusic":title="Volume Android";break;
            case "android.musicMuted":title="Mudo";old=mute(old);raw=mute(raw);break;
            case "ac.getAcWindLevel()":title="Ventilador";break;
            case "ac.getAcWindMode()":title="Fluxo do ar";states=new String[]{null,"Rosto","Rosto + pés","Pés","Pés + para-brisa","Para-brisa","Todas as saídas","Rosto + para-brisa"};break;
            case "ac.getAcStartState()":title="A/C";states=new String[]{"Desligado","Ligado"};break;
            case "energy.getEnergyMode()":title="Energia (provisório)";states=new String[]{null,"EV",null,"HEV"};break;
            default:
                if(key.contains("getWindowOpenPercent(")){
                    int i=Character.digit(key.charAt(key.length()-2),10);
                    if(i>0 && i<=4)try{
                        int a=Integer.parseInt(old),b=Integer.parseInt(raw);
                        if(a>=0 && b>=0 && a<=100 && b<=100)
                            return "Vidro "+WINDOWS[i].toLowerCase(java.util.Locale.ROOT)+": "+a+"% → "+b+"% · "+(b>a?"abrindo":"fechando");
                    }catch(NumberFormatException ignored){}
                }
                int pos=key.indexOf(".push.");
                title="[DESCONHECIDO] "+key;
                if(pos>=0){
                    String id=key.substring(pos+6).split("@")[0];
                    try{
                        String name=decoder.names.get(Integer.parseInt(id));
                        if(name!=null)title="[NOVO] "+name+" · "+key;
                    }catch(NumberFormatException ignored){}
                }
        }
        return title+": "+(old.isEmpty()?"":state(old,states)+" → ")+state(raw,states);
    }
    private static String mute(String value){
        return value.equals("true")?"Ligado":value.equals("false")?"Desligado":value;
    }
    private static String state(String value,String[] states){
        if(states!=null)try{
            int i=Integer.parseInt(value);
            if(i>=0 && i<states.length && states[i]!=null)return states[i];
        }catch(NumberFormatException ignored){}
        return value;
    }
}
