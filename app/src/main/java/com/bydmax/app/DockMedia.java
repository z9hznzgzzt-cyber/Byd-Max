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
    static String diagnostic(Context c) {
        ComponentName component=new ComponentName(c,MediaAccess.class);
        StringBuilder out=new StringBuilder("Mídia · serviço ").append(MediaAccess.connected?"conectado":"desconectado");
        try {
            boolean granted=c.getSystemService(android.app.NotificationManager.class)
                    .isNotificationListenerAccessGranted(component);
            out.append(granted?" · autorizado":" · acesso não autorizado");
            List<MediaController> list=c.getSystemService(MediaSessionManager.class).getActiveSessions(component);
            out.append(" · sessões ").append(list.size());
            MediaController selected=null;
            for(MediaController player:list) {
                if(selected==null) selected=player;
                if(playing(player.getPlaybackState())) { selected=player; break; }
            }
            if(selected!=null) {
                MediaMetadata data=selected.getMetadata();
                out.append(" · ").append(selected.getPackageName())
                        .append(playing(selected.getPlaybackState())?" · reproduzindo":" · parado/pausado")
                        .append(data==null?" · sem metadados":" · metadados disponíveis")
                        .append(data!=null && data.getDescription().getIconBitmap()!=null?" · com capa":" · sem capa");
            }
        } catch(RuntimeException denied) { out.append(" · consulta restrita"); }
        return out.toString();
    }

    private final View bar;
    private final MediaSessionManager sessions;
    private final DockPanel panels;
    private final ThemeManager.Palette colors;
    private View expanded;
    private PlaybackState playback;
    private long duration;
    private final Runnable tick = this::progress;
    private final int tint;
    private MediaController current;
    private boolean listening;
    private final MediaSessionManager.OnActiveSessionsChangedListener changes = this::select;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { render(); }
        @Override public void onMetadataChanged(MediaMetadata data) { render(); }
        @Override public void onSessionDestroyed() { if (listening) start(); }
    };

    DockMedia(View view, DockPanel panels, ThemeManager.Palette colors) {
        bar = view;
        this.panels = panels;
        this.colors = colors;
        sessions = view.getContext().getSystemService(MediaSessionManager.class);
        tint = colors.text;
        prepareArt(bar);
        key(bar,R.id.global_play,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        bar.findViewById(R.id.global_player).setOnClickListener(this::expand);
    }

    private void prepareArt(View root) {
        ImageView art = root.findViewById(R.id.global_art);
        art.setClipToOutline(true);
        art.setBackground(ThemeViews.shape(art,0x16000000,0,9));
    }

    private void expand(View anchor) {
        panels.dismiss();
        View card = android.view.LayoutInflater.from(bar.getContext()).inflate(R.layout.dock_player,null);
        card.setBackground(ThemeViews.shape(card,colors.surface,colors.border,18));
        DockOverlayService.tint(card,colors);
        prepareArt(card);
        ((TextView)card.findViewById(R.id.global_artist)).setTextColor(colors.muted);
        ((android.widget.ProgressBar)card.findViewById(R.id.media_progress)).setProgressTintList(
                android.content.res.ColorStateList.valueOf(colors.accent));
        key(card,R.id.global_previous,KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        key(card,R.id.global_play,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        key(card,R.id.global_next,KeyEvent.KEYCODE_MEDIA_NEXT);
        card.findViewById(R.id.global_repeat).setOnClickListener(v -> custom(false));
        card.findViewById(R.id.global_shuffle).setOnClickListener(v -> custom(true));
        DockPanel.feedback(card,colors);
        expanded = card;
        int width = Math.min(ThemeViews.dp(bar,360),bar.getResources().getDisplayMetrics().widthPixels-ThemeViews.dp(bar,16));
        panels.show(anchor,card,width,() -> {
            bar.removeCallbacks(tick);
            expanded = null;
        });
        render();
    }

    static String time(long millis) {
        long seconds = Math.max(0,millis)/1000;
        return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }

    static long position(PlaybackState state,long total,long now) {
        if (state == null || state.getPosition() < 0) return 0;
        long value = state.getPosition();
        long updated = state.getLastPositionUpdateTime();
        if (playing(state) && updated > 0 && now >= updated)
            value += (long)((now-updated)*state.getPlaybackSpeed());
        return Math.max(0,total > 0 ? Math.min(total,value) : value);
    }

    private void progress() {
        bar.removeCallbacks(tick);
        if (expanded == null) return;
        long elapsed = position(playback,duration,android.os.SystemClock.elapsedRealtime());
        ((TextView)expanded.findViewById(R.id.media_time)).setText(time(elapsed)+" / "+time(duration));
        ((android.widget.ProgressBar)expanded.findViewById(R.id.media_progress))
                .setProgress(duration > 0 ? (int)(elapsed*1000.0/duration) : 0);
        if (playing(playback)) bar.postDelayed(tick,1000);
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
        if (expanded != null) panels.dismiss();
        bar.removeCallbacks(tick);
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
        playback = state;
        duration = data == null ? 0 : Math.max(0,data.getLong(MediaMetadata.METADATA_KEY_DURATION));
        display(bar,data,state);
        if (expanded != null) {
            display(expanded,data,state);
            expanded.findViewById(R.id.global_repeat).setAlpha(action(state,false) == null ? .46f : 1f);
            expanded.findViewById(R.id.global_shuffle).setAlpha(action(state,true) == null ? .46f : 1f);
            progress();
        }
    }

    private void display(View root,MediaMetadata data,PlaybackState state) {
        ImageView art = root.findViewById(R.id.global_art);
        CharSequence song = data == null ? null : data.getDescription().getTitle();
        CharSequence artist = data == null ? null : data.getText(MediaMetadata.METADATA_KEY_ARTIST);
        if (artist == null && data != null) artist = data.getDescription().getSubtitle();
        ((TextView)root.findViewById(R.id.global_song)).setText(song == null ? "Sem mídia" : song);
        TextView subtitle = root.findViewById(R.id.global_artist);
        subtitle.setText(artist);
        subtitle.setVisibility(android.text.TextUtils.isEmpty(artist) ? View.GONE : View.VISIBLE);
        Bitmap cover = data == null ? null : data.getDescription().getIconBitmap();
        if (cover == null || cover.isRecycled()) {
            art.setImageResource(R.drawable.dock_music);
            art.setColorFilter(tint);
        } else {
            art.clearColorFilter();
            art.setImageBitmap(cover);
        }
        ((ImageView)root.findViewById(R.id.global_play)).setImageResource(
                playing(state) ? R.drawable.dock_pause : R.drawable.dock_play);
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

    private void key(View root,int id,int code) {
        root.findViewById(id).setOnClickListener(v -> {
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
