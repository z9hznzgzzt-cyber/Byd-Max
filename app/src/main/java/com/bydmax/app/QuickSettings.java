package com.bydmax.app;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Window;
import java.util.ArrayList;

final class QuickSettings {
    static final int CONNECT = 39;
    private final MainActivity owner;
    private final ThemeManager theme;

    QuickSettings(MainActivity owner, ThemeManager theme) {
        this.owner = owner;
        this.theme = theme;
    }

    private boolean open(String action) {
        return SystemSettingsNavigator.tryOpen(owner,action);
    }

    private void system(String action) {
        SystemSettingsNavigator.open(owner,Settings.ACTION_WIFI_SETTINGS.equals(action)?"Wi-Fi":"Bluetooth",action);
    }

    void wifi() {
        if (Build.VERSION.SDK_INT < 29 || !open(Settings.Panel.ACTION_WIFI))
            system(Settings.ACTION_WIFI_SETTINGS);
    }

    void bluetooth() {
        if (Build.VERSION.SDK_INT >= 31 && owner.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            try {
                owner.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, CONNECT);
                return;
            } catch (RuntimeException blocked) { /* Abrir com acesso restrito. */ }
        }
        showBluetooth();
    }

    void showBluetooth() {
        ArrayList<String> paired = new ArrayList<>();
        String status = "Indisponível ou acesso restrito";
        boolean disabled = false;
        try {
            boolean canRead = Build.VERSION.SDK_INT < 31 || owner.checkSelfPermission(
                    Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
            BluetoothManager manager = owner.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (!canRead) {
                status = "Acesso restrito";
            } else if (adapter != null) {
                disabled = !adapter.isEnabled();
                status = disabled ? "Desligado" : "Ligado";
                if (!disabled) {
                    boolean audio = adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothAdapter.STATE_CONNECTED;
                    boolean phone = adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothAdapter.STATE_CONNECTED;
                    if (audio || phone) status += audio ? " · áudio conectado" : " · viva-voz conectado";
                    for (BluetoothDevice d : adapter.getBondedDevices()) {
                        String name = d.getName();
                        paired.add((name == null ? "Dispositivo" : name) + " · pareado");
                    }
                    if (paired.isEmpty()) status += " · sem dispositivos pareados";
                }
            }
        } catch (RuntimeException denied) { status = "Acesso restrito"; }
        int style = theme.resolve(owner.getResources().getConfiguration().uiMode).light
                ? android.R.style.Theme_Material_Light_Dialog_Alert : android.R.style.Theme_Material_Dialog_Alert;
        AlertDialog.Builder popup = new AlertDialog.Builder(owner, style)
                .setTitle("Bluetooth · " + status)
                .setItems(paired.toArray(new String[0]), (d,i) -> system(Settings.ACTION_BLUETOOTH_SETTINGS))
                .setNegativeButton("Fechar", null)
                .setPositiveButton("Gerenciar no sistema", (d,i) -> system(Settings.ACTION_BLUETOOTH_SETTINGS));
        if (disabled) popup.setNeutralButton("Ativar", (d,i) -> {
            if (!open(BluetoothAdapter.ACTION_REQUEST_ENABLE)) system(Settings.ACTION_BLUETOOTH_SETTINGS);
        });
        AlertDialog dialog = popup.show();
        ThemeManager.Palette p = theme.resolve(owner.getResources().getConfiguration().uiMode);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(ThemeViews.shape(dialog.getListView(),p.surface,p.border,20));
        }
        for (int button : new int[]{-1,-2,-3}) dialog.getButton(button).setTextColor(p.accent);
    }
}
