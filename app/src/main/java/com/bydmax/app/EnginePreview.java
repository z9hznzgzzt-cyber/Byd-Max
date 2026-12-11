package com.bydmax.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

final class EnginePreview {
    private static final int SAMPLE_RATE = 16_000;
    private static final int DURATION_MS = 2_400;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable finish = this::stop;
    private AudioTrack track;

    boolean play() {
        stop();
        short[] samples = sample();
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.length * Short.BYTES)
                    .build();
            if (track.write(samples, 0, samples.length) != samples.length) {
                stop();
                return false;
            }
            track.play();
            handler.postDelayed(finish, DURATION_MS + 250L);
            return true;
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException error) {
            stop();
            return false;
        }
    }

    void stop() {
        handler.removeCallbacks(finish);
        if (track == null) return;
        track.release();
        track = null;
    }

    private short[] sample() {
        short[] samples = new short[SAMPLE_RATE * DURATION_MS / 1000];
        double phase = 0;
        for (int index = 0; index < samples.length; index++) {
            double progress = (double) index / (samples.length - 1);
            double rev = Math.sin(Math.PI * progress);
            double envelope = Math.min(1, Math.min(progress * 21, (1 - progress) * 10));
            phase += 2 * Math.PI * (45 + 60 * rev * rev) / SAMPLE_RATE;
            double tone = Math.sin(phase) + Math.sin(2 * phase) * 0.53
                    + Math.sin(3 * phase) * 0.34 + Math.sin(5 * phase) * 0.12;
            samples[index] = (short) (tone * envelope * (1 + rev) * 1800);
        }
        return samples;
    }
}
