package com.bydmax.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Typeface;
import android.widget.*;
import java.text.DateFormat;
import java.util.Date;

final class ReleaseNotice {
    private AlertDialog visible;
    static String key(long updated){
        return BuildConfig.VERSION_NAME+"-"+BuildConfig.VERSION_CODE+"-"+updated;
    }
    void show(MainActivity activity,ThemeManager theme,boolean manual){
        if(activity.isFinishing() || activity.isDestroyed() || visible!=null)return;
        long installed=0,updated=0;
        try{
            PackageInfo pkg=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0);
            installed=pkg.firstInstallTime;
            updated=pkg.lastUpdateTime;
        }catch(PackageManager.NameNotFoundException ignored){}
        SharedPreferences prefs=activity.getSharedPreferences("release_notice",Context.MODE_PRIVATE);
        String id=key(updated);
        if(!manual && id.equals(prefs.getString("seen","")))return;
        ThemeManager.Palette p=theme.resolve(activity.getResources().getConfiguration().uiMode);
        ScrollView scroll=new ScrollView(activity);
        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=ThemeViews.dp(box,22);
        box.setPadding(pad,pad,pad,pad);
        box.setBackgroundColor(p.surface);
        scroll.addView(box);
        line(box,manual?"VERSÃO INSTALADA":updated>installed?"ATUALIZAÇÃO INSTALADA":"BYD MAX INSTALADO",14,p.accent,true);
        line(box,"BYD Max "+BuildConfig.VERSION_NAME+"  ·  build "+BuildConfig.VERSION_CODE,28,p.text,true);
        if(updated>0)line(box,DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(updated)),15,p.muted,false);
        line(box,"O que mudou",20,p.text,true);
        line(box,"Portas, iluminação, limpador, qualidade do ar e recarga AC. O volume de mídia agora vem do Android.",16,p.text,false);
        line(box,"Com o carro estacionado",20,p.text,true);
        line(box,"Confira portas, PM2.5, carregador sem fio e áudio durante um comando de voz. Compare a recarga AC com a central.",16,p.text,false);
        line(box,"Engenharia contém uma sonda opcional que pode alterar o A/C real em +1 °C. Com SYNC, as duas zonas podem mudar.",16,p.accent,true);
        line(box,"Reveja em Configurações › Sobre",14,p.muted,false);
        visible=new AlertDialog.Builder(activity).setView(scroll)
            .setPositiveButton("Entendi",(dialog,which)->prefs.edit().putString("seen",id).apply()).create();
        visible.setOnDismissListener(d->visible=null);
        visible.show();
    }
    private static void line(LinearLayout box,String text,int size,int color,boolean bold){
        TextView t=new TextView(box.getContext());
        t.setTextColor(color);t.setTextSize(size);t.setText(text);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0,ThemeViews.dp(box,8),0,0);
        box.addView(t);
    }
    void close(){if(visible!=null)visible.dismiss();}
}