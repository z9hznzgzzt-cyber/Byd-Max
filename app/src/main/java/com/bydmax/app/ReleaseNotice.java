package com.bydmax.app;

import android.content.*;
import android.content.pm.*;
import android.view.View;
import android.widget.FrameLayout;
import androidx.compose.ui.platform.ComposeView;
import com.bydmax.app.ui.welcome.ReleaseNotesCatalog;

import java.util.Date;

final class ReleaseNotice {
    private static final String PREFS_NAME = "release_notice";
    private static final String KEY_SEEN_VERSION_CODE = "seen_version_code";
    private ComposeView overlay;

    static String key(long updated) {
        return BuildConfig.VERSION_NAME + "-" + BuildConfig.VERSION_CODE + "-" + updated;
    }

    static String header(Context context) {
        long date = 0;
        try {
            date = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        String when = date > 0
                ? new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.ROOT).format(new Date(date))
                : "—";
        return "BYD Max " + BuildConfig.VERSION_NAME + " · Build " + BuildConfig.VERSION_CODE + "\nInstalado em " + when;
    }

    static boolean shouldAutoShow(int seenVersionCode, int currentVersionCode) {
        return seenVersionCode < currentVersionCode;
    }

    void show(MainActivity activity, ThemeManager theme, boolean manual) {
        if (activity.isFinishing() || activity.isDestroyed() || overlay != null) return;
        SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int currentCode = ReleaseNotesCatalog.currentVersionCode();
        int seenCode = prefs.getInt(KEY_SEEN_VERSION_CODE, -1);
        if (!manual && !shouldAutoShow(seenCode, currentCode)) return;

        long updated = 0;
        try {
            PackageInfo pkg = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            updated = pkg.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        String id = key(updated);

        FrameLayout host = activity.welcomeHost();
        if (host == null) return;
        overlay = HomeShellBridge.createWelcomeOverlay(activity, () -> {
            prefs.edit()
                    .putInt(KEY_SEEN_VERSION_CODE, currentCode)
                    .putString("seen", id)
                    .apply();
            close();
        });
        host.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        host.setVisibility(View.VISIBLE);
        activity.onWelcomeVisibilityChanged(true);
    }

    boolean isVisible() {
        return overlay != null;
    }

    void close() {
        if (overlay != null) {
            android.view.ViewParent parent = overlay.getParent();
            if (parent instanceof FrameLayout) {
                FrameLayout host = (FrameLayout) parent;
                host.removeView(overlay);
                host.setVisibility(View.GONE);
                if (host.getContext() instanceof MainActivity) {
                    ((MainActivity) host.getContext()).onWelcomeVisibilityChanged(false);
                }
            }
            overlay = null;
        }
    }
}
