package com.bydmax.app;

import android.content.*;
import android.provider.Settings;
import android.widget.Toast;

final class SystemSettingsNavigator {
    static boolean tryOpen(Context c,String action) {
        try {
            c.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException blocked) { return false; }
    }
    static boolean open(Context c,String path,String... actions) {
        for(String action:actions) if(tryOpen(c,action)) return true;
        boolean opened=tryOpen(c,Settings.ACTION_SETTINGS);
        Toast.makeText(c,(opened?"Em Configurações, procure ":"Ajustes bloqueados. Procure na central por ")+path,
                Toast.LENGTH_LONG).show();
        return opened;
    }
    static void gps(Context c) { open(c,"Localização",Settings.ACTION_LOCATION_SOURCE_SETTINGS); }
    static void cell(Context c) { open(c,"Rede e internet → Rede móvel",Settings.ACTION_DATA_ROAMING_SETTINGS,Settings.ACTION_WIRELESS_SETTINGS); }
    static void access(Context c) { open(c,"Acessibilidade → BYD Max",Settings.ACTION_ACCESSIBILITY_SETTINGS); }
    static void media(Context c) { open(c,"Acesso às notificações → BYD Max",Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS); }
}
