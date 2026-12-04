package com.alexanderstarchenko.newyearvibe;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

public final class SoundEngineAndroid {
    private static final int SAMPLE_RATE = 22050;
    private static final double TWO_PI = Math.PI * 2.0;

    private short[] fireplacePcm;
    private short[] bellsPcm;

    private AudioTrack fireplaceTrack;
    private boolean fireplacePlaying = false;
    private int lastFireplaceVol = -1;

    private AudioTrack bellsTrack;
    private long bellsEndTimeMs = 0L;

    public synchronized void update(boolean fireplaceEnabled, boolean visible, int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        boolean shouldPlay = fireplaceEnabled && visible && vol > 0;

        if (!visible || vol == 0) {
            stopBells();
        } else if (bellsTrack != null && bellsTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
            bellsTrack.setVolume(vol / 100.0f);
        }

        if (!shouldPlay) {
            stopFireplace();
            return;
        }

        if (fireplacePlaying && fireplaceTrack != null) {
            if (vol != lastFireplaceVol) {
                fireplaceTrack.setVolume(vol / 100.0f);
                lastFireplaceVol = vol;
            }
            return;
        }

        ensureFireplaceSynthesized();
        try {
            int bytes = fireplacePcm.length * 2;
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(bytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();

            track.write(fireplacePcm, 0, fireplacePcm.length);
            track.setLoopPoints(0, fireplacePcm.length, -1);
            track.setVolume(vol / 100.0f);
            track.play();

            fireplaceTrack = track;
            fireplacePlaying = true;
            lastFireplaceVol = vol;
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
        if (fireplaceTrack != null) {
            try {
                fireplaceTrack.pause();
                fireplaceTrack.flush();
                fireplaceTrack.stop();
            } catch (IllegalStateException ignored) {
            }
            fireplaceTrack.release();
            fireplaceTrack = null;
        }
        fireplacePlaying = false;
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

    private void ensureFireplaceSynthesized() {
        if (fireplacePcm != null) return;
        final int totalSamples = SAMPLE_RATE * 4;
        final int fadeSamples = 1102;
        float[] buf = new float[totalSamples + fadeSamples];

        int rng = 0x9E3779B9;
        float lp1 = 0.0f, lp2 = 0.0f, midLp = 0.0f;

        // 1. Warm low-frequency fire roar & soft flame flutter
        for (int i = 0; i < buf.length; i++) {
            double t = i / (double) SAMPLE_RATE;
            rng = nextRng(rng);
            float white = toSigned(rng);

            lp1 = lp1 * 0.962f + white * 0.038f;
            lp2 = lp2 * 0.935f + lp1 * 0.065f;
            midLp = midLp * 0.840f + white * 0.160f;
            float flameAir = midLp - lp1;

            float breath = 0.74f + 0.14f * (float) Math.sin(TWO_PI * 0.50 * t)
                    + 0.08f * (float) Math.sin(TWO_PI * 1.25 * t)
                    + 0.04f * (float) Math.sin(TWO_PI * 0.25 * t);
            float flameMod = 0.65f + 0.35f * (float) Math.sin(TWO_PI * 0.75 * t + 1.1);

            buf[i] = lp2 * 2.85f * breath + flameAir * 0.095f * flameMod;
        }

        // 2. Dry crisp wood crackle ticks (pure ultra-short filtered noise bursts, NO bell-like sine tones)
        float prevTickNoise = 0.0f;
        for (int c = 0; c < 52; c++) {
            rng = nextRng(rng);
            int startIdx = (int) (to01(rng) * (totalSamples - 400));
            rng = nextRng(rng);
            float amp = 0.05f + 0.19f * (float) Math.pow(to01(rng), 2.1);
            rng = nextRng(rng);
            float decaySec = (0.45f + to01(rng) * 1.15f) * 0.001f;
            int len = Math.min(180, Math.max(18, (int) (decaySec * SAMPLE_RATE * 5.0f)));

            for (int j = 0; j < len && (startIdx + j) < buf.length; j++) {
                float jt = j / (float) SAMPLE_RATE;
                float env = (float) Math.exp(-jt / decaySec);
                rng = nextRng(rng);
                float n = toSigned(rng);
                float crisp = (n - prevTickNoise) * 0.62f;
                prevTickNoise = n;
                buf[startIdx + j] += crisp * amp * env;
            }
        }

        // 3. Occasional soft warm woody log pops (low damped resonance <= 195 Hz, zero metallic chime)
        for (int p = 0; p < 14; p++) {
            rng = nextRng(rng);
            int startIdx = (int) (to01(rng) * (totalSamples - 500));
            rng = nextRng(rng);
            float amp = 0.07f + 0.11f * to01(rng);
            rng = nextRng(rng);
            float lowFreq = 95.0f + to01(rng) * 95.0f;
            rng = nextRng(rng);
            float decaySec = (2.2f + to01(rng) * 2.0f) * 0.001f;
            int len = Math.min(320, (int) (decaySec * SAMPLE_RATE * 4.0f));

            for (int j = 0; j < len && (startIdx + j) < buf.length; j++) {
                float jt = j / (float) SAMPLE_RATE;
                float env = (float) Math.exp(-jt / decaySec);
                rng = nextRng(rng);
                float thump = (float) Math.sin(TWO_PI * lowFreq * jt) * 0.65f + toSigned(rng) * 0.35f;
                buf[startIdx + j] += thump * amp * env;
            }
        }

        for (int i = 0; i < fadeSamples; i++) {
            float alpha = i / (float) fadeSamples;
            buf[i] = buf[i] * alpha + buf[totalSamples + i] * (1.0f - alpha);
        }

        fireplacePcm = new short[totalSamples];
        for (int i = 0; i < totalSamples; i++) {
            float v = Math.max(-1.0f, Math.min(1.0f, buf[i] * 0.72f));
            fireplacePcm[i] = (short) (v * 32767.0f);
        }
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
