package com.alexanderstarchenko.newyearvibe;

public final class ShakeDetector {
    private float gx = 0.0f;
    private float gy = 0.0f;
    private float gz = 0.0f;
    private boolean rawInitialized = false;
    private int rawWarmupCount = 0;

    private long lastPeakTimeMs = 0L;
    private float lastPeakX = 0.0f;
    private float lastPeakY = 0.0f;
    private float lastPeakZ = 0.0f;
    private long lastTriggerTimeMs = 0L;

    public void reset() {
        gx = 0.0f;
        gy = 0.0f;
        gz = 0.0f;
        rawInitialized = false;
        rawWarmupCount = 0;
        lastPeakTimeMs = 0L;
        lastPeakX = 0.0f;
        lastPeakY = 0.0f;
        lastPeakZ = 0.0f;
        lastTriggerTimeMs = 0L;
    }

    public float onLinearAccel(float lx, float ly, float lz, long nowMs) {
        float mag = (float) Math.sqrt(lx * lx + ly * ly + lz * lz);
        if (mag < 5.5f) {
            return 0.0f;
        }
        if (mag >= 6.2f) {
            boolean reversed = (lastPeakTimeMs > 0L)
                    && (nowMs - lastPeakTimeMs <= 460L)
                    && ((lx * lastPeakX + ly * lastPeakY + lz * lastPeakZ) < -12.0f);
            boolean hardSnap = (mag >= 14.5f);
            lastPeakTimeMs = nowMs;
            lastPeakX = lx;
            lastPeakY = ly;
            lastPeakZ = lz;
            if ((reversed || hardSnap) && (nowMs - lastTriggerTimeMs >= 280L)) {
                lastTriggerTimeMs = nowMs;
                return Math.max(0.50f, Math.min(1.0f, (mag - 4.8f) / 14.0f));
            }
        }
        return 0.0f;
    }

    public float onRawAccelerometer(float ax, float ay, float az, long nowMs) {
        if (!rawInitialized) {
            gx = ax;
            gy = ay;
            gz = az;
            rawInitialized = true;
            rawWarmupCount = 0;
            return 0.0f;
        }
        gx = gx * 0.84f + ax * 0.16f;
        gy = gy * 0.84f + ay * 0.16f;
        gz = gz * 0.84f + az * 0.16f;
        if (rawWarmupCount < 3) {
            rawWarmupCount++;
            return 0.0f;
        }
        return onLinearAccel(ax - gx, ay - gy, az - gz, nowMs);
    }
}
