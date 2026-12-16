package com.bydmax.app;

import java.util.*;

final class EngineeringTrial {
    static final String[] OPTIONS={"Farol desligado","Farol automático","Lanternas","Farol baixo","Farol alto",
            "Pisca-alerta","Seta esquerda","Seta direita","Lavador dianteiro","Lavador traseiro",
            "Limpador dianteiro","Limpador traseiro","Volume no volante","Volume no console","Microfone",
            "Próxima faixa","Faixa anterior","Rádio","Travar","Destravar","Vidros","Banco","SYNC",
            "Temperatura","Ventilador","Marcha","Modo de condução","Outro"};
    final long start;
    final String name;
    private final Map<String,Integer> duplicates=new TreeMap<>(),restricted=new TreeMap<>();
    private final StringBuilder lines=new StringBuilder();
    int changed,unmapped,omitted;
    EngineeringTrial(long at,String name){start=at;this.name=name;}
    void count(String key,boolean unavailable){
        (unavailable?restricted:duplicates).merge(key,1,Integer::sum);
    }
    void add(long at,String line){
        changed++;
        if(line.startsWith("["))unmapped++;
        if(lines.length()<48000)lines.append("  +").append(at-start).append(" ms  ").append(line).append('\n');
        else omitted++;
    }
    String report(long end,String status){
        StringBuilder out=new StringBuilder("\nTESTE · "+name+" · "+status+"\n"+start+"–"+end+
                " ms · duração "+(end-start)+" ms\n"+changed+" registros legíveis · "+unmapped+" sem tradução\n");
        out.append(lines);
        if(omitted>0)out.append(omitted).append(" linhas adicionais nos arquivos técnicos\n");
        if(!duplicates.isEmpty())out.append("Repetições agrupadas · ").append(duplicates).append('\n');
        if(!restricted.isEmpty())out.append("Sem decodificação · ").append(restricted).append('\n');
        if(changed==0)out.append("Nenhuma mudança legível no intervalo\n");
        return out.toString();
    }
}
