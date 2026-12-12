package com.bydmax.app;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.*;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.Locale;

final class DockMedia {
    private final View bar;
    private final MediaSessionManager sessions;
    private final ImageView art;
    private final int tint;
    private MediaController current;
    private boolean listening;
    private final MediaSessionManager.OnActiveSessionsChangedListener changes = this::select;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { render(); }
        @Override public void onMetadataChanged(MediaMetadata data) { render(); }
        @Override public void onSessionDestroyed() { if (listening) start(); }
    };

    DockMedia(View view) {
        bar = view;
        sessions = view.getContext().getSystemService(MediaSessionManager.class);
        art = view.findViewById(R.id.global_art);
        art.setClipToOutline(true);
        tint = ((TextView)view.findViewById(R.id.global_song)).getCurrentTextColor();
        art.setBackground(ThemeViews.shape(view,0x16000000,0,9));
        key(R.id.global_previous,KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        key(R.id.global_play,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        key(R.id.global_next,KeyEvent.KEYCODE_MEDIA_NEXT);
        bar.findViewById(R.id.global_repeat).setOnClickListener(v -> custom(false));
        bar.findViewById(R.id.global_shuffle).setOnClickListener(v -> custom(true));
    }

    void start() {
        stop();
        render();
        if (sessions == null) return;
        ComponentName component = new ComponentName(bar.getContext(),MediaAccess.class);
        try {
            sessions.addOnActiveSessionsChangedListener(changes,component);
            listening = true;
            select(sessions.getActiveSessions(component));
        } catch (RuntimeException denied) {
            stop();
            render();
        }
    }

    void stop() {
        if (listening) {
            listening = false;
            try { sessions.removeOnActiveSessionsChangedListener(changes); }
            catch (RuntimeException ignored) { /* Acesso revogado. */ }
        }
        if (current != null) current.unregisterCallback(callback);
        current = null;
    }

    private static boolean playing(PlaybackState state) {
        return state != null && state.getState() == PlaybackState.STATE_PLAYING;
    }

    private void select(List<MediaController> list) {
        if (!listening) return;
        if (current != null) current.unregisterCallback(callback);
        current = null;
        try {
            if (list != null) for (MediaController candidate : list) {
                if (current == null) current = candidate;
                if (playing(candidate.getPlaybackState())) { current = candidate; break; }
            }
            if (current != null) current.registerCallback(callback);
        } catch (RuntimeException denied) { current = null; }
        render();
    }

    private void render() {
        MediaMetadata data = null;
        PlaybackState state = null;
        try {
            if (current != null) {
                data = current.getMetadata();
                state = current.getPlaybackState();
            }
        } catch (RuntimeException denied) { data = null; }
        CharSequence song = data == null ? null : data.getDescription().getTitle();
        CharSequence artist = data == null ? null : data.getText(MediaMetadata.METADATA_KEY_ARTIST);
        if (artist == null && data != null) artist = data.getDescription().getSubtitle();
        ((TextView)bar.findViewById(R.id.global_song)).setText(song == null ? "Sem mídia" : song);
        ((TextView)bar.findViewById(R.id.global_artist)).setText(artist);
        Bitmap cover = data == null ? null : data.getDescription().getIconBitmap();
        if (cover == null || cover.isRecycled()) {
            art.setImageResource(R.drawable.dock_music);
            art.setColorFilter(tint);
        } else {
            art.clearColorFilter();
            art.setImageBitmap(cover);
        }
        ((ImageView)bar.findViewById(R.id.global_play)).setImageResource(
                playing(state) ? R.drawable.dock_pause : R.drawable.dock_play);
        bar.findViewById(R.id.global_repeat).setAlpha(action(state,false) == null ? .46f : 1f);
        bar.findViewById(R.id.global_shuffle).setAlpha(action(state,true) == null ? .46f : 1f);
    }

    // O framework não oferece teclas universais de repetição e ordem aleatória.
    static PlaybackState.CustomAction action(PlaybackState state, boolean shuffle) {
        if (state != null) for (PlaybackState.CustomAction item : state.getCustomActions()) {
            String name = (item.getAction() + " " + item.getName()).toLowerCase(Locale.ROOT);
            if (shuffle ? name.contains("shuffle") || name.contains("aleat")
                    : name.contains("repeat") || name.contains("repet")) return item;
        }
        return null;
    }

    private void custom(boolean shuffle) {
        try {
            if (current != null) {
                PlaybackState.CustomAction option = action(current.getPlaybackState(),shuffle);
                if (option != null) {
                    current.getTransportControls().sendCustomAction(option,option.getExtras());
                    return;
                }
            }
        } catch (RuntimeException blocked) { /* Sessão encerrada ou restrita. */ }
        Toast.makeText(bar.getContext(),"Função indisponível neste player",Toast.LENGTH_SHORT).show();
    }

    private void key(int id,int code) {
        bar.findViewById(id).setOnClickListener(v -> {
            try {
                AudioManager audio = v.getContext().getSystemService(AudioManager.class);
                KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN,code);
                KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP,code);
                if (current != null && current.dispatchMediaButtonEvent(down)) {
                    current.dispatchMediaButtonEvent(up);
                } else if (audio != null) {
                    audio.dispatchMediaKeyEvent(down);
                    audio.dispatchMediaKeyEvent(up);
                }
            } catch (RuntimeException blocked) {
                Toast.makeText(v.getContext(),"Mídia indisponível",Toast.LENGTH_SHORT).show();
            }
        });
    }
}
