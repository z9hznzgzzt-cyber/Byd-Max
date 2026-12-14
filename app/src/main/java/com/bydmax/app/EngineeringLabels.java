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
                    return provisional(code==1?"P":code==2?"R":code==4?"D":"Marcha desconhecida");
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
}
