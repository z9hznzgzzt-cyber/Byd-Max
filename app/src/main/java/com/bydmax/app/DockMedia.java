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
    static boolean hasListener(String enabled, ComponentName expected) {
        if (enabled == null) return false;
        for (String entry : enabled.split(":")) {
            if (expected.equals(ComponentName.unflattenFromString(entry))) return true;
        }
        return false;
    }

    static String diagnostic(Context c) {
        ComponentName component=new ComponentName(c,MediaAccess.class);
        StringBuilder out=new StringBuilder("Mídia · serviço ").append(MediaAccess.connected?"conectado":"desconectado");
        try {
            boolean granted;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                granted = c.getSystemService(android.app.NotificationManager.class)
                        .isNotificationListenerAccessGranted(component);
            } else {
                String enabled = android.provider.Settings.Secure.getString(
                        c.getContentResolver(), "enabled_notification_listeners");
                granted = hasListener(enabled, component);
            }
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

    private static final class MediaViews {
        final ImageView art;
        final TextView song;
        final TextView artist;
        final ImageView play;

        MediaViews(View root) {
            art = root.findViewById(R.id.global_art);
            song = root.findViewById(R.id.global_song);
            artist = root.findViewById(R.id.global_artist);
            play = root.findViewById(R.id.global_play);
        }
    }

    private final View bar;
    private final MediaViews barViews;
    private final MediaSessionManager sessions;
    private final DockPanel panels;
    private final ThemeManager.Palette colors;
    private View expanded;
    private MediaViews expandedViews;
    private TextView expandedTime;
    private android.widget.ProgressBar expandedProgress;
    private View expandedRepeat;
    private View expandedShuffle;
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
        barViews = new MediaViews(bar);
        this.panels = panels;
        this.colors = colors;
        sessions = view.getContext().getSystemService(MediaSessionManager.class);
        tint = colors.text;
        prepareArt(barViews.art);
        key(bar, R.id.global_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        bar.findViewById(R.id.global_player).setOnClickListener(this::expand);
    }

    private void prepareArt(ImageView art) {
        art.setClipToOutline(true);
        art.setBackground(ThemeViews.shape(art, 0x16000000, 0, 9));
    }

    @android.annotation.SuppressLint("InflateParams")
    private void expand(View anchor) {
        panels.dismiss();
        View card = android.view.LayoutInflater.from(bar.getContext()).inflate(R.layout.dock_player, null);
        card.setBackground(ThemeViews.shape(card, colors.surface, colors.border, 18));
        DockOverlayService.tint(card, colors);
        MediaViews cardViews = new MediaViews(card);
        prepareArt(cardViews.art);
        cardViews.artist.setTextColor(colors.muted);
        android.widget.ProgressBar barProgress = card.findViewById(R.id.media_progress);
        barProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(colors.accent));
        key(card, R.id.global_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        key(card, R.id.global_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        key(card, R.id.global_next, KeyEvent.KEYCODE_MEDIA_NEXT);
        View repeat = card.findViewById(R.id.global_repeat);
        View shuffle = card.findViewById(R.id.global_shuffle);
        repeat.setOnClickListener(v -> custom(false));
        shuffle.setOnClickListener(v -> custom(true));
        DockPanel.feedback(card, colors);
        expanded = card;
        expandedViews = cardViews;
        expandedTime = card.findViewById(R.id.media_time);
        expandedProgress = barProgress;
        expandedRepeat = repeat;
        expandedShuffle = shuffle;
        int width = Math.min(ThemeViews.dp(bar, 360), bar.getResources().getDisplayMetrics().widthPixels - ThemeViews.dp(bar, 16));
        panels.show(anchor, card, width, () -> {
            bar.removeCallbacks(tick);
            expanded = null;
            expandedViews = null;
            expandedTime = null;
            expandedProgress = null;
            expandedRepeat = null;
            expandedShuffle = null;
        });
        render();
    }

    static String time(long millis) {
        long seconds = Math.max(0, millis) / 1000;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    static long position(PlaybackState state, long total, long now) {
        if (state == null || state.getPosition() < 0) return 0;
        long value = state.getPosition();
        long updated = state.getLastPositionUpdateTime();
        if (playing(state) && updated > 0 && now >= updated)
            value += (long) ((now - updated) * state.getPlaybackSpeed());
        return Math.max(0, total > 0 ? Math.min(total, value) : value);
    }

    private void progress() {
        bar.removeCallbacks(tick);
        if (expanded == null || expandedTime == null || expandedProgress == null) return;
        long elapsed = position(playback, duration, android.os.SystemClock.elapsedRealtime());
        expandedTime.setText(bar.getContext().getString(R.string.media_time_format, time(elapsed), time(duration)));
        expandedProgress.setProgress(duration > 0 ? (int) (elapsed * 1000.0 / duration) : 0);
        if (playing(playback)) bar.postDelayed(tick, 1000);
    }

    void start() {
        stop();
        render();
        if (sessions == null) return;
        ComponentName component = new ComponentName(bar.getContext(), MediaAccess.class);
        try {
            sessions.addOnActiveSessionsChangedListener(changes, component);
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

    private String vehicleLine="";
    void vehicle(VehicleSnapshot v){
        String line="";
        if(VehicleCommandController.shared.demo)line="SIMULAÇÃO";
        else if(v!=null){
            line=v.summary(VehicleSignalCatalog.GEAR,VehicleSignalCatalog.EPB,VehicleSignalCatalog.VOLUME);
            if(Double.valueOf(1).equals(v.value(VehicleSignalCatalog.MUTE)))line="Mudo  "+line;
            if(Double.valueOf(1).equals(v.value(VehicleSignalCatalog.CHANNEL)))
                line="FM "+v.label(VehicleSignalCatalog.FM)+"  "+line;
            else if(Double.valueOf(1).equals(v.value(VehicleSignalCatalog.PLAY)))line="Tocando  "+line;
        }
        if(!line.equals(vehicleLine)){vehicleLine=line;render();}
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
        duration = data == null ? 0 : Math.max(0, data.getLong(MediaMetadata.METADATA_KEY_DURATION));
        display(barViews, data, state);
        if (expandedViews != null) {
            display(expandedViews, data, state);
            expandedRepeat.setAlpha(action(state, false) == null ? .46f : 1f);
            expandedShuffle.setAlpha(action(state, true) == null ? .46f : 1f);
            progress();
        }
    }

    private void display(MediaViews views, MediaMetadata data, PlaybackState state) {
        CharSequence song = data == null ? null : data.getDescription().getTitle();
        CharSequence artist = data == null ? null : data.getText(MediaMetadata.METADATA_KEY_ARTIST);
        if (artist == null && data != null) artist = data.getDescription().getSubtitle();
        if(views==barViews && !vehicleLine.isEmpty()){
            if(song==null){song=vehicleLine;artist=null;}
            else artist=vehicleLine+(artist==null?"":"  ·  "+artist);
        }
        if (song == null) views.song.setText(R.string.media_no_media);
        else views.song.setText(song);
        views.artist.setText(artist);
        views.artist.setVisibility(android.text.TextUtils.isEmpty(artist) ? View.GONE : View.VISIBLE);
        Bitmap cover = data == null ? null : data.getDescription().getIconBitmap();
        if (cover == null || cover.isRecycled()) {
            views.art.setImageResource(R.drawable.dock_music);
            views.art.setColorFilter(tint);
        } else {
            views.art.clearColorFilter();
            views.art.setImageBitmap(cover);
        }
        views.play.setImageResource(playing(state) ? R.drawable.dock_pause : R.drawable.dock_play);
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
