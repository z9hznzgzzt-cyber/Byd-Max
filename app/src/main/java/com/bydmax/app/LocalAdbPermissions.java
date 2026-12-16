package com.bydmax.app;

import android.app.*;
import android.provider.Settings;
import android.widget.*;
import java.io.IOException;
import java.util.concurrent.*;

final class LocalAdbPermissions {
    private static final String PKG="com.bydmax.app", MEDIA=PKG+"/"+PKG+".MediaAccess",
            ACCESS=PKG+"/"+PKG+".DockAccessibilityService", LISTENERS="enabled_notification_listeners",
            SERVICES="enabled_accessibility_services";
    private static final ExecutorService queue=Executors.newSingleThreadExecutor();

    static String merge(String list,String component){
        if(list==null || list.isEmpty() || "null".equals(list))return component;
        if(!list.matches("[a-zA-Z0-9_.$/:]+"))throw new IllegalArgumentException("Lista inválida");
        for(String item:list.split(":"))
            if(item.equals(component) || item.equals(component.replace("/"+PKG+".","/.")))return list;
        return list+":"+component;
    }

    private static void append(LocalAdbClient adb,String key,String component)throws Exception{
        String old=adb.run("settings get secure "+key);
        String next=merge(old,component);
        if(!next.equals(old))adb.run("settings put secure "+key+" '"+next+"'");
    }

    static void card(Activity a,LinearLayout parent){
        LinearLayout card=new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        parent.addView(card);
        TextView status=new TextView(a);
        status.setTextColor(android.graphics.Color.GRAY);
        status.setText(status(a));
        card.addView(status);
        Button enable=new Button(a);
        enable.setText(R.string.adb_permissions);
        card.addView(enable);
        Button brightness=new Button(a);
        brightness.setText(R.string.adb_brightness);
        card.addView(brightness);
        enable.setOnClickListener(v->run(a,status,-1));
        brightness.setOnClickListener(v->run(a,status,-2));
    }

    private static String status(Activity a){
        android.content.ContentResolver r=a.getContentResolver();
        String media=Settings.Secure.getString(r,LISTENERS);
        String access=Settings.Secure.getString(r,SERVICES);
        return "Mídia "+mark(has(media,MEDIA))+" · Acessibilidade "+
                mark(has(access,ACCESS) && Settings.Secure.getInt(r,"accessibility_enabled",0)==1)+
                " · Sobreposição "+mark(Settings.canDrawOverlays(a))+" · Escrita segura "+
                mark(a.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")==android.content.pm.PackageManager.PERMISSION_GRANTED);
    }

    static boolean mediaAllowed(Activity a){
        try {
            return has(Settings.Secure.getString(a.getContentResolver(),LISTENERS),MEDIA);
        } catch(SecurityException denied){return false;}
    }

    private static boolean has(String list,String component){
        try{return list!=null && list.equals(merge(list,component));}
        catch(IllegalArgumentException e){return false;}
    }

    private static String mark(boolean enabled){return enabled?"✓":"—";}

    private static void run(Activity a,TextView status,int action){
        if(ValetManager.shared(a).isActive()){
            ValetUi.requireUnlock(a,ValetManager.shared(a),()->runUnlocked(a,status,action));
            return;
        }
        runUnlocked(a,status,action);
    }

    private static void runUnlocked(Activity a,TextView status,int action){
        if(VehicleCommandController.shared.demo){BodyPanel.toast(a,"Simular · bloqueado");return;}
        status.setText(R.string.adb_connecting);
        long epoch=VehicleCommandController.shared.epoch();
        queue.execute(()->{
            String result="ADB local";
            try(LocalAdbClient adb=new LocalAdbClient("127.0.0.1",5555,a.getNoBackupFilesDir())){
                adb.connect();
                if(epoch!=VehicleCommandController.shared.epoch() || a.isDestroyed())throw new IOException("Modo alterado");
                if(action==-1){
                    try {adb.run("cmd notification allow_listener "+MEDIA);}
                    catch(IOException ignored){ /* verificar e complementar abaixo */ }
                    append(adb,LISTENERS,MEDIA);
                    append(adb,SERVICES,ACCESS);
                    adb.run("settings put secure accessibility_enabled 1");
                    adb.run("appops set "+PKG+" SYSTEM_ALERT_WINDOW allow");
                    adb.run("pm grant "+PKG+" android.permission.WRITE_SECURE_SETTINGS");
                } else {
                    if(action>=1 && action<=255)adb.run("settings put system screen_brightness "+action);
                    int current=Integer.parseInt(adb.run("settings get system screen_brightness"));
                    result="Brilho atual "+current;
                    if(action==-2)a.runOnUiThread(()->{
                        if(a.isDestroyed() || a.isFinishing())return;
                        SeekBar bar=new SeekBar(a);
                        bar.setMin(1);bar.setMax(255);bar.setProgress(current);
                        new AlertDialog.Builder(a).setTitle("Brilho · "+current+" / 255").setView(bar)
                                .setPositiveButton("Aplicar",(d,i)->run(a,status,bar.getProgress()))
                                .setNegativeButton("Cancelar",null).show();
                    });
                }
            }catch(Exception | LinkageError e){result="Verifique o ADB local · "+e.getClass().getSimpleName();}
            String message=result;
            a.runOnUiThread(()->status.setText(a.getString(R.string.adb_state,message,status(a))));
        });
    }
}
