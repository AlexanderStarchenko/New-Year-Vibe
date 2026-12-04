package com.alexanderstarchenko.newyearvibe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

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

    private static float toGain(int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (vol == 0) return 0.0f;
        return (float) Math.pow(vol / 100.0, 0.75);
    }

    public synchronized void update(Context context, boolean fireplaceEnabled, boolean visible, int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        float gain = toGain(vol);

        if (!visible || vol == 0) {
            stopBells();
        } else if (bellsTrack != null && bellsTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
            bellsTrack.setVolume(gain);
        }

        boolean shouldPlay = fireplaceEnabled && visible && vol > 0 && context != null;
        if (!shouldPlay) {
            stopFireplace();
            return;
        }

        if (fireplacePlaying && fireplaceTrack != null) {
            if (vol != lastFireplaceVol) {
                fireplaceTrack.setVolume(gain);
                lastFireplaceVol = vol;
            }
            if (fireplaceTrack.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                try {
                    fireplaceTrack.play();
                } catch (IllegalStateException ignored) {
                    stopFireplace();
                }
            }
            return;
        }

        ensureFireplaceLoaded(context);
        if (fireplacePcm == null || fireplacePcm.length == 0) return;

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

            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return;
            }
            int written = track.write(fireplacePcm, 0, fireplacePcm.length);
            if (written <= 0) {
                track.release();
                return;
            }
            track.setLoopPoints(0, fireplacePcm.length, -1);
            track.setVolume(gain);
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

            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return;
            }
            track.write(bellsPcm, 0, bellsPcm.length);
            track.setVolume(toGain(vol));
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
            try {
                fireplaceTrack.release();
            } catch (Throwable ignored) {
            }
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
            try {
                bellsTrack.release();
            } catch (Throwable ignored) {
            }
            bellsTrack = null;
        }
        bellsEndTimeMs = 0L;
    }

    private void ensureFireplaceLoaded(Context context) {
        if (fireplacePcm != null) return;
        try (InputStream is = context.getResources().openRawResource(R.raw.fireplace)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(360000);
            byte[] tmp = new byte[8192];
            int n;
            while ((n = is.read(tmp)) > 0) {
                bos.write(tmp, 0, n);
            }
            byte[] wav = bos.toByteArray();
            if (wav.length < 44) return;

            int dataOffset = -1;
            int dataSize = 0;
            int pos = 12;
            while (pos + 8 <= wav.length) {
                int chunkSize = (wav[pos + 4] & 0xFF)
                        | ((wav[pos + 5] & 0xFF) << 8)
                        | ((wav[pos + 6] & 0xFF) << 16)
                        | ((wav[pos + 7] & 0xFF) << 24);
                if (wav[pos] == 'd' && wav[pos + 1] == 'a'
                        && wav[pos + 2] == 't' && wav[pos + 3] == 'a') {
                    dataOffset = pos + 8;
                    dataSize = Math.min(Math.max(0, chunkSize), wav.length - dataOffset);
                    break;
                }
                int step = 8 + Math.max(0, chunkSize) + (chunkSize & 1);
                if (step <= 8) break;
                pos += step;
            }
            if (dataOffset < 0 || dataSize < 2) return;

            int sampleCount = dataSize / 2;
            short[] pcm = new short[sampleCount];
            for (int i = 0; i < sampleCount; i++) {
                int b0 = wav[dataOffset + i * 2] & 0xFF;
                int b1 = wav[dataOffset + i * 2 + 1];
                pcm[i] = (short) ((b1 << 8) | b0);
            }
            fireplacePcm = pcm;
        } catch (Throwable ignored) {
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
