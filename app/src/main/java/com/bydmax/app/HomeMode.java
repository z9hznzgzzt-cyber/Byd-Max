package com.bydmax.app;

import android.content.*;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.widget.Toast;

final class HomeMode {
    private static ComponentName alias(Context c) {
        return new ComponentName(c,c.getPackageName()+".HomeEntry");
    }

    static boolean launched(Intent intent) {
        return intent!=null && Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_HOME);
    }

    static boolean enabled(Context c) {
        try {
            return c.getPackageManager().getComponentEnabledSetting(alias(c))==PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch(RuntimeException blocked) { return false; }
    }

    static boolean set(Context c,boolean on) {
        try {
            c.getPackageManager().setComponentEnabledSetting(alias(c),on?
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        } catch(RuntimeException blocked) {
            Toast.makeText(c,"A central bloqueou a alteração da tela inicial.",Toast.LENGTH_LONG).show();
        }
        return enabled(c);
    }

    static void choose(Context c) {
        SystemSettingsNavigator.open(c,"Aplicativos → Apps padrão → Tela inicial",Settings.ACTION_HOME_SETTINGS);
    }
}
