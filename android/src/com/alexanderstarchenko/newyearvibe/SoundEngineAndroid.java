package com.alexanderstarchenko.newyearvibe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaPlayer;

public final class SoundEngineAndroid {
    private static final int SAMPLE_RATE = 22050;
    private static final double TWO_PI = Math.PI * 2.0;

    private short[] bellsPcm;

    private MediaPlayer fireplacePlayer;
    private int lastFireplaceVol = -1;

    private AudioTrack bellsTrack;
    private long bellsEndTimeMs = 0L;

    public synchronized void update(Context context, boolean fireplaceEnabled, boolean visible, int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (!visible || vol == 0) {
            stopBells();
        } else if (bellsTrack != null && bellsTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
            bellsTrack.setVolume(vol / 100.0f);
        }

        boolean shouldPlay = fireplaceEnabled && visible && vol > 0 && context != null;
        if (!shouldPlay) {
            stopFireplace();
            return;
        }

        float gain = vol / 100.0f;
        if (fireplacePlayer != null) {
            if (vol != lastFireplaceVol) {
                try {
                    fireplacePlayer.setVolume(gain, gain);
                } catch (IllegalStateException ignored) {
                }
                lastFireplaceVol = vol;
            }
            if (!fireplacePlayer.isPlaying()) {
                try {
                    fireplacePlayer.start();
                } catch (IllegalStateException ignored) {
                    stopFireplace();
                }
            }
            return;
        }

        try {
            MediaPlayer mp = MediaPlayer.create(context, R.raw.fireplace);
            if (mp != null) {
                mp.setLooping(true);
                mp.setVolume(gain, gain);
                mp.start();
                fireplacePlayer = mp;
                lastFireplaceVol = vol;
            }
        } catch (Throwable t) {
            stopFireplace();
        }
    }

    public synchronized void playSleighBells(int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (vol <= 0) return;

        stopBells();
        ensureBellsSynthesized();
        try {
            int bytes = bellsPcm.length * 2;
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(bytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();

            track.write(bellsPcm, 0, bellsPcm.length);
            track.setVolume(vol / 100.0f);
            track.play();

            bellsTrack = track;
            bellsEndTimeMs = System.currentTimeMillis() + 1600L;
        } catch (Throwable t) {
            stopBells();
        }
    }

    public synchronized void poll() {
        if (bellsTrack != null && System.currentTimeMillis() >= bellsEndTimeMs) {
            stopBells();
        }
    }

    public synchronized void shutdown() {
        stopFireplace();
        stopBells();
    }

    private void stopFireplace() {
        if (fireplacePlayer != null) {
            try {
                if (fireplacePlayer.isPlaying()) {
                    fireplacePlayer.stop();
                }
            } catch (IllegalStateException ignored) {
            }
            try {
                fireplacePlayer.release();
            } catch (Throwable ignored) {
            }
            fireplacePlayer = null;
        }
        lastFireplaceVol = -1;
    }

    private void stopBells() {
        if (bellsTrack != null) {
            try {
                bellsTrack.pause();
                bellsTrack.flush();
                bellsTrack.stop();
            } catch (IllegalStateException ignored) {
            }
            bellsTrack.release();
            bellsTrack = null;
        }
        bellsEndTimeMs = 0L;
    }

    private void ensureBellsSynthesized() {
        if (bellsPcm != null) return;
        final int totalSamples = (int) (SAMPLE_RATE * 1.45);
        float[] buf = new float[totalSamples];

        final float[][] hits = {
                {0.00f, 2637.0f, 0.24f, 0.22f},
                {0.03f, 3136.0f, 0.20f, 0.20f},
                {0.18f, 2793.8f, 0.23f, 0.22f},
                {0.21f, 3322.4f, 0.19f, 0.20f},
                {0.37f, 2637.0f, 0.26f, 0.28f},
                {0.40f, 3520.0f, 0.22f, 0.28f},
                {0.66f, 2960.0f, 0.22f, 0.22f},
                {0.69f, 3520.0f, 0.18f, 0.22f},
                {0.85f, 2637.0f, 0.25f, 0.35f},
                {0.88f, 3136.0f, 0.22f, 0.36f},
                {0.91f, 3951.1f, 0.18f, 0.38f},
        };
        final float[] ratios = {1.0f, 1.47f, 2.09f, 2.56f, 3.12f};
        final float[] amps = {1.0f, 0.55f, 0.38f, 0.22f, 0.14f};
        final float[] decays = {1.0f, 1.35f, 1.75f, 2.20f, 2.80f};

        int rng = 0xA5A55A5A;
        for (float[] h : hits) {
            int startIdx = (int) (h[0] * SAMPLE_RATE);
            int dur = (int) (h[3] * 2.2f * SAMPLE_RATE);
            for (int j = 0; j < dur && (startIdx + j) < totalSamples; j++) {
                float t = j / (float) SAMPLE_RATE;
                float attack = Math.min(1.0f, t / 0.0025f);
                float sum = 0.0f;
                for (int p = 0; p < 5; p++) {
                    float f = h[1] * ratios[p];
                    if (f >= SAMPLE_RATE * 0.45f) continue;
                    float env = (float) Math.exp(-t / (h[3] / decays[p]));
                    sum += (float) Math.sin(TWO_PI * f * t) * amps[p] * env;
                }
                rng = nextRng(rng);
                float shimmer = toSigned(rng) * 0.12f * (float) Math.exp(-t / 0.012f);
                buf[startIdx + j] += (sum * 0.42f + shimmer) * h[2] * attack;
            }
        }

        int tailFade = 660;
        for (int i = 0; i < tailFade && i < totalSamples; i++) {
            buf[totalSamples - 1 - i] *= i / (float) tailFade;
        }

        bellsPcm = new short[totalSamples];
        for (int i = 0; i < totalSamples; i++) {
            float v = Math.max(-1.0f, Math.min(1.0f, buf[i]));
            bellsPcm[i] = (short) (v * 32767.0f);
        }
    }

    private static int nextRng(int x) {
        x ^= (x << 13);
        x ^= (x >>> 17);
        x ^= (x << 5);
        return x;
    }

    private static float to01(int x) {
        return (x & 0x00FFFFFF) / (float) 0x01000000;
    }

    private static float toSigned(int x) {
        return to01(x) * 2.0f - 1.0f;
    }
}
