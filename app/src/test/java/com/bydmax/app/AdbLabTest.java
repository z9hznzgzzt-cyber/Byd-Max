package com.bydmax.app;

import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeoutException;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class AdbLabTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void labHasDedicatedApplicationId() {
        assertEquals("com.bydmax.app.adblab", BuildConfig.APPLICATION_ID);
    }

    @Test public void onlyLiteralLoopback() {
        for (String host : new String[]{null, "localhost", "::1", "127.0.0.2", "127.0.0.1 ", "10.0.0.1"})
            assertThrows(IllegalArgumentException.class, () -> new AdbLabClient(host, folder.getRoot()));
        assertEquals(0, folder.getRoot().list().length);
    }

    @Test public void keysPersistUntilReset() throws Exception {
        File dir = folder.getRoot();
        File key = new File(dir, "adb_lab_key");
        try (AdbLabClient ignored = new AdbLabClient("127.0.0.1", dir)) {}
        byte[] original = Files.readAllBytes(key.toPath());
        try (AdbLabClient ignored = new AdbLabClient("127.0.0.1", dir)) {}
        assertArrayEquals(original, Files.readAllBytes(key.toPath()));
        AdbLabClient.clear(dir);
        assertEquals(0, dir.list().length);
    }

    @Test public void exactReadOnlyCommands() {
        List<String> actual = new ArrayList<>();
        for (AdbLabClient.Query q : AdbLabClient.Query.values()) actual.add(q.command);
        assertEquals(Arrays.asList("id", "uname -a", "getprop ro.build.fingerprint",
            "getprop service.adb.tcp.port", "getprop persist.sys.usb.config", "getprop sys.usb.state",
            "dumpsys -l", "dumpsys activity services com.byd", "pm list packages byd",
            "dumpsys display", "dumpsys IBYDCDRService", "dumpsys byd_car_service",
            "settings list system", "settings list global"), actual);
    }

    @Test public void removesIdentifiers() {
        for (String secret : new String[]{"serialno=AB12", "IMEI: 123456789012345", "VIN: XYZ123",
                "BSSID=aa:bb:cc:dd:ee:ff", "01-23-45-67-89-AB", "aabb.ccdd.eeff",
                "12345678901234", "s/n: 4321", "ABC123456789012", "1234567890123456", "LGX12345678901234"}) {
            assertEquals("[oculto]", AdbLabProbe.sanitize(secret));
        }
        assertEquals("uid=2000 gid=2000", AdbLabProbe.sanitize("uid=2000 gid=2000"));
    }

    @Test public void preservesPackageAndServiceNames() {
        String names = "com.byd.cameramanager\nandroid.hardware.bydauto.panorama.PanoramaService";
        assertEquals(names, AdbLabProbe.sanitize(names));
    }

    @Test public void filtersBeforeLimiting() {
        String globals = "android_id=123\nwifi_password=123\nbyd_token=123\nbyd_credentials=456\n"
            + "wifi_ssid=123\nbyd_audio=secret\nother=1\nbluetooth_on=1\nadb_enabled=0\nuser_rotation=1";
        assertEquals("bluetooth_on=1\nadb_enabled=0\nuser_rotation=1",
            AdbLabProbe.format(AdbLabClient.Query.GLOBAL, globals));
        String rows = String.join("\n", Collections.nCopies(90, "wifi_on=1"));
        for (AdbLabClient.Query q : Arrays.asList(AdbLabClient.Query.GLOBAL, AdbLabClient.Query.SYSTEM))
            assertEquals(80, AdbLabProbe.format(q, rows).split("\n").length);
        for (AdbLabClient.Query q : Arrays.asList(AdbLabClient.Query.CDR, AdbLabClient.Query.CAR))
            assertEquals(40, AdbLabProbe.format(q, rows).split("\n").length);
        String display = AdbLabProbe.format(AdbLabClient.Query.DISPLAY, rows + "\n"
            + String.join("\n", Collections.nCopies(70, "DisplayDeviceInfo{serial=AB123}")));
        assertEquals(60, display.split("\n").length);
        assertFalse(display.contains("wifi_on"));
        assertFalse(display.contains("AB123"));
    }

    @Test public void distinguishesHandshakeAndCommand() {
        assertTrue(AdbLabProbe.failure(new ConnectException(), true).startsWith("PORTA_FECHADA"));
        assertTrue(AdbLabProbe.failure(new SocketTimeoutException(), true).startsWith("AGUARDANDO_AUTORIZACAO"));
        assertTrue(AdbLabProbe.failure(new TimeoutException(), true).startsWith("AGUARDANDO_AUTORIZACAO"));
        assertTrue(AdbLabProbe.failure(new TimeoutException(), false).startsWith("ERRO"));
    }

    @Test @Config(qualifiers="w960dp-h540dp-land") public void landscape() { checkScreen(); }
    @Test @Config(qualifiers="w540dp-h960dp-port") public void portrait() { checkScreen(); }

    private void checkScreen() {
        try (org.robolectric.android.controller.ActivityController<AdbLabActivity> controller = Robolectric.buildActivity(AdbLabActivity.class).setup()) {
            AdbLabActivity activity = controller.get();
            assertEquals("com.bydmax.app.adblab", activity.getPackageName());
            for (int i=1; i<=3; i++) {
                ArrayList<View> matches = new ArrayList<>();
                activity.getWindow().getDecorView().findViewsWithText(matches, "Passo " + i, View.FIND_VIEWS_WITH_TEXT);
                assertEquals(1, matches.size());
                assertTrue(((TextView)matches.get(0)).isShown());
            }
        }
    }
}
