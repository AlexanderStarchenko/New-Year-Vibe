package com.alexanderstarchenko.newyearvibe;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.SoundPool;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public final class SoundEngineAndroid {
    private static final int DEFAULT_SAMPLE_RATE = 22050;

    private static final Object AUDIO_LOCK = new Object();
    private static volatile short[] cachedFireplacePcm;
    private static volatile int cachedFireplaceSampleRate = DEFAULT_SAMPLE_RATE;
    private static SoundEngineAndroid activeFireplaceOwner;

    private AudioTrack fireplaceTrack;
    private Thread fireplaceThread;
    private volatile boolean fireplaceRunning = false;
    private boolean fireplacePlaying = false;
    private int lastFireplaceVol = -1;

    private SoundPool bellPool;
    private int bellSoundId = 0;
    private volatile boolean bellLoaded = false;
    private float pendingBellGain = 0.0f;
    private float pendingBellRate = 1.0f;
    private int bellHitCounter = 0;

    private static float toGain(int volumePercent) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (vol == 0) return 0.0f;
        return (float) Math.pow(vol / 100.0, 0.65);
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

    public synchronized void preloadShakeBells(Context context) {
        if (context == null) return;
        ensureShakeBellsLoaded(context);
    }

    public synchronized void playShakeBells(Context context, int volumePercent, float intensity) {
        int vol = Math.max(0, Math.min(100, volumePercent));
        if (vol <= 0 || context == null) return;
        ensureShakeBellsLoaded(context);
        float clampedInt = Math.max(0.55f, Math.min(1.0f, intensity));
        float gain = toGain(vol) * clampedInt * 0.78f;
        float rate = 0.96f + ((bellHitCounter++ & 3) * 0.028f);
        if (bellLoaded && bellPool != null && bellSoundId != 0) {
            bellPool.play(bellSoundId, gain, gain, 1, 0, rate);
        } else {
            pendingBellGain = gain;
            pendingBellRate = rate;
        }
    }

    private void ensureShakeBellsLoaded(Context ctx) {
        if (bellPool != null && bellSoundId != 0) return;
        try {
            SoundPool pool = new SoundPool.Builder()
                    .setMaxStreams(3)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .build();
            pool.setOnLoadCompleteListener((sp, sampleId, status) -> {
                if (status == 0) {
                    synchronized (SoundEngineAndroid.this) {
                        bellLoaded = true;
                        if (pendingBellGain > 0.0f && bellPool == sp && bellSoundId == sampleId) {
                            sp.play(sampleId, pendingBellGain, pendingBellGain, 1, 0, pendingBellRate);
                            pendingBellGain = 0.0f;
                        }
                    }
                }
            });
            bellSoundId = pool.load(ctx.getApplicationContext(), R.raw.sleigh_bells, 1);
            bellPool = pool;
        } catch (Throwable t) {
            stopShakeBells();
        }
    }

    public synchronized void shutdown() {
        stopFireplace();
        stopShakeBells();
    }

    private void stopShakeBells() {
        pendingBellGain = 0.0f;
        bellLoaded = false;
        bellSoundId = 0;
        if (bellPool != null) {
            try {
                bellPool.release();
            } catch (Throwable ignored) {
            }
            bellPool = null;
        }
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
}
