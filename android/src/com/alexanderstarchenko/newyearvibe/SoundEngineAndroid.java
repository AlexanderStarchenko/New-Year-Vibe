package com.alexanderstarchenko.newyearvibe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public final class SoundEngineAndroid {
    private static final int DEFAULT_SAMPLE_RATE = 22050;
    private static final double TWO_PI = Math.PI * 2.0;

    private static final Object AUDIO_LOCK = new Object();
    private static volatile short[] cachedFireplacePcm;
    private static volatile int cachedFireplaceSampleRate = DEFAULT_SAMPLE_RATE;
    private static volatile short[] cachedBellsPcm;
    private static SoundEngineAndroid activeFireplaceOwner;

    private AudioTrack fireplaceTrack;
    private Thread fireplaceThread;
    private volatile boolean fireplaceRunning = false;
    private boolean fireplacePlaying = false;
    private int lastFireplaceVol = -1;

    private AudioTrack bellsTrack;
    private long bellsEndTimeMs = 0L;

    private static float toGain(int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (vol == 0) return 0.0f;
        return (float) Math.pow(vol / 100.0, 0.75);
    }

    public void update(Context context, boolean fireplaceEnabled, boolean visible, int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        boolean shouldPlay = fireplaceEnabled && visible && vol > 0 && context != null;
        if (shouldPlay) {
            SoundEngineAndroid prev;
            synchronized (AUDIO_LOCK) {
                prev = (activeFireplaceOwner != null && activeFireplaceOwner != this)
                        ? activeFireplaceOwner : null;
            }
            if (prev != null) {
                prev.stopFireplaceSync();
            }
        }
        updateLocked(context, fireplaceEnabled, visible, volumePercent);
    }

    private synchronized void stopFireplaceSync() {
        stopFireplace();
    }

    private synchronized void updateLocked(Context context, boolean fireplaceEnabled, boolean visible, int volumePercent) {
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

        if (fireplacePlaying && fireplaceTrack != null && fireplaceRunning) {
            if (vol != lastFireplaceVol) {
                try {
                    fireplaceTrack.setVolume(gain);
                } catch (IllegalStateException ignored) {
                }
                lastFireplaceVol = vol;
            }
            if (fireplaceTrack.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                try {
                    fireplaceTrack.play();
                } catch (IllegalStateException ignored) {
                    stopFireplace();
                }
            }
            synchronized (AUDIO_LOCK) {
                activeFireplaceOwner = this;
            }
            return;
        }

        ensureFireplaceLoaded(context);
        final short[] pcm = cachedFireplacePcm;
        final int sr = cachedFireplaceSampleRate;
        if (pcm == null || pcm.length == 0) return;

        try {
            int minBuf = AudioTrack.getMinBufferSize(
                    sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 4096;
            int bufBytes = Math.max(minBuf * 2, 8192);

            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();

            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return;
            }
            track.setVolume(gain);
            track.play();

            synchronized (AUDIO_LOCK) {
                activeFireplaceOwner = this;
            }

            fireplaceTrack = track;
            fireplaceRunning = true;
            fireplacePlaying = true;
            lastFireplaceVol = vol;

            Thread t = new Thread(() -> {
                int offset = 0;
                final int chunkLen = 2048;
                while (fireplaceRunning && !Thread.currentThread().isInterrupted()) {
                    int remaining = pcm.length - offset;
                    int toWrite = Math.min(chunkLen, remaining);
                    int written;
                    try {
                        written = track.write(pcm, offset, toWrite);
                    } catch (Throwable ignored) {
                        break;
                    }
                    if (written <= 0) {
                        break;
                    }
                    offset += written;
                    if (offset >= pcm.length) {
                        offset = 0;
                    }
                }
            }, "NYVFireplaceAudio");
            t.setDaemon(true);
            fireplaceThread = t;
            t.start();
        } catch (Throwable t) {
            stopFireplace();
        }
    }

    public synchronized void playSleighBells(int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (vol <= 0) return;

        stopBells();
        ensureBellsSynthesized();
        final short[] pcm = cachedBellsPcm;
        if (pcm == null || pcm.length == 0) return;

        try {
            int bytes = pcm.length * 2;
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(DEFAULT_SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(bytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();

            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return;
            }
            track.write(pcm, 0, pcm.length);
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
        fireplaceRunning = false;
        synchronized (AUDIO_LOCK) {
            if (activeFireplaceOwner == this) {
                activeFireplaceOwner = null;
            }
        }
        AudioTrack track = fireplaceTrack;
        fireplaceTrack = null;
        if (track != null) {
            try {
                track.pause();
                track.flush();
                track.stop();
            } catch (IllegalStateException ignored) {
            }
        }
        Thread t = fireplaceThread;
        fireplaceThread = null;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(300L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (track != null) {
            try {
                track.release();
            } catch (Throwable ignored) {
            }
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
        if (cachedFireplacePcm != null) return;
        synchronized (AUDIO_LOCK) {
            if (cachedFireplacePcm != null) return;
            try (InputStream is = context.getResources().openRawResource(R.raw.fireplace)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream(360000);
                byte[] tmp = new byte[8192];
                int n;
                while ((n = is.read(tmp)) > 0) {
                    bos.write(tmp, 0, n);
                }
                byte[] wav = bos.toByteArray();
                if (wav.length < 44) return;

                int parsedSr = DEFAULT_SAMPLE_RATE;
                int dataOffset = -1;
                int dataSize = 0;
                int pos = 12;
                while (pos + 8 <= wav.length) {
                    long chunkSizeUnsigned = ((wav[pos + 4] & 0xFFL))
                            | ((wav[pos + 5] & 0xFFL) << 8)
                            | ((wav[pos + 6] & 0xFFL) << 16)
                            | ((wav[pos + 7] & 0xFFL) << 24);
                    int avail = wav.length - (pos + 8);
                    int safeSize = (int) Math.min(Math.max(0L, chunkSizeUnsigned), (long) avail);
                    if (wav[pos] == 'f' && wav[pos + 1] == 'm'
                            && wav[pos + 2] == 't' && wav[pos + 3] == ' ' && safeSize >= 8) {
                        int fmtOffset = pos + 8;
                        long sr = ((wav[fmtOffset + 4] & 0xFFL))
                                | ((wav[fmtOffset + 5] & 0xFFL) << 8)
                                | ((wav[fmtOffset + 6] & 0xFFL) << 16)
                                | ((wav[fmtOffset + 7] & 0xFFL) << 24);
                        if (sr >= 8000L && sr <= 48000L) {
                            parsedSr = (int) sr;
                        }
                    } else if (wav[pos] == 'd' && wav[pos + 1] == 'a'
                            && wav[pos + 2] == 't' && wav[pos + 3] == 'a') {
                        dataOffset = pos + 8;
                        dataSize = safeSize;
                    }
                    long step = 8L + chunkSizeUnsigned + (chunkSizeUnsigned & 1L);
                    if (step <= 8L || pos + step > wav.length) break;
                    pos += (int) step;
                }
                if (dataOffset < 0 || dataSize < 2) return;

                int sampleCount = dataSize / 2;
                short[] pcm = new short[sampleCount];
                for (int i = 0; i < sampleCount; i++) {
                    int b0 = wav[dataOffset + i * 2] & 0xFF;
                    int b1 = wav[dataOffset + i * 2 + 1];
                    pcm[i] = (short) ((b1 << 8) | b0);
                }
                cachedFireplaceSampleRate = parsedSr;
                cachedFireplacePcm = pcm;
            } catch (Throwable ignored) {
            }
        }
    }

    private void ensureBellsSynthesized() {
        if (cachedBellsPcm != null) return;
        synchronized (AUDIO_LOCK) {
            if (cachedBellsPcm != null) return;
            final int totalSamples = (int) (DEFAULT_SAMPLE_RATE * 1.45);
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
                int startIdx = (int) (h[0] * DEFAULT_SAMPLE_RATE);
                int dur = (int) (h[3] * 2.2f * DEFAULT_SAMPLE_RATE);
                for (int j = 0; j < dur && (startIdx + j) < totalSamples; j++) {
                    float t = j / (float) DEFAULT_SAMPLE_RATE;
                    float attack = Math.min(1.0f, t / 0.0025f);
                    float sum = 0.0f;
                    for (int p = 0; p < 5; p++) {
                        float f = h[1] * ratios[p];
                        if (f >= DEFAULT_SAMPLE_RATE * 0.45f) continue;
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

            short[] bells = new short[totalSamples];
            for (int i = 0; i < totalSamples; i++) {
                float v = Math.max(-1.0f, Math.min(1.0f, buf[i]));
                bells[i] = (short) (v * 32767.0f);
            }
            cachedBellsPcm = bells;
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
