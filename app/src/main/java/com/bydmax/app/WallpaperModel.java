package com.bydmax.app;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.ViewModel;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Sobrevive à rotação. Só o trabalho em curso pode publicar a foto.
public final class WallpaperModel extends ViewModel {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int revision;
    private boolean busy;
    private long stamp, length;
    private Bitmap bitmap;
    Runnable changed;
    boolean failed;

    Bitmap current() { return bitmap; }

    void cancel() {
        revision++;
        busy = false;
        failed = false;
        bitmap = null;
    }

    void refresh(ThemeManager manager) {
        if (busy || manager.background() != ThemeManager.Background.IMAGE) return;
        File file = manager.wallpaperFile();
        if (bitmap != null && stamp == file.lastModified() && length == file.length()) return;
        request(manager, null);
    }

    void request(ThemeManager manager, Uri source) {
        int ticket = ++revision;
        busy = true;
        worker.execute(() -> {
            try {
                Bitmap photo = source == null ? ThemeManager.decode(manager.wallpaperFile())
                        : manager.importPhoto(source);
                File staged = source == null ? null : manager.encode(photo);
                main.post(() -> publish(ticket, manager, photo, staged));
            } catch (IOException | RuntimeException error) {
                main.post(() -> publish(ticket, manager, null, null));
            }
        });
    }

    private void publish(int ticket, ThemeManager manager, Bitmap photo, File staged) {
        try {
            if (revision != ticket) return;
            busy = false;
            if (staged != null) {
                try {
                    manager.install(staged);
                } catch (IOException | RuntimeException failure) {
                    photo = null;
                }
            }
            bitmap = photo;
            failed = photo == null;
            manager.forgetSource();
            manager.set(failed ? ThemeManager.Background.SOLID : ThemeManager.Background.IMAGE);
            File file = manager.wallpaperFile();
            stamp = file.lastModified();
            length = file.length();
            if (changed != null) changed.run();
        } finally {
            if (staged != null) ThemeManager.discardTemporary(staged);
        }
    }

    @Override protected void onCleared() {
        cancel();
        changed = null;
        worker.shutdownNow();
    }
}
