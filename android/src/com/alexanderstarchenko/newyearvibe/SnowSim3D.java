package com.alexanderstarchenko.newyearvibe;

import java.util.Arrays;

public final class SnowSim3D {
    public static final int MAX_FLAKES = 520;
    public static final int PILE_BINS = 96;
    public static final int FLOATS_PER_FLAKE = 8;
    /** Baseline height of the thin snow layer above the screen bottom (clears Android nav bar). */
    public static final float PILE_BASE_FRAC = 0.052f;

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float Z_MIN = 0.38f;
    private static final float Z_MAX = 3.00f;
    private static final float IDLE_TIMEOUT_SEC = 45.0f;
    private static final float[] MOUND_WEIGHTS = {0.10f, 0.20f, 0.40f, 0.20f, 0.10f};

    // Primitive SoA particle arrays (zero GC allocations per frame)
    private final float[] fx = new float[MAX_FLAKES];
    private final float[] fy = new float[MAX_FLAKES];
    private final float[] fz = new float[MAX_FLAKES];
    private final float[] fvx = new float[MAX_FLAKES];
    private final float[] fvy = new float[MAX_FLAKES];
    private final float[] fphase = new float[MAX_FLAKES];
    private final float[] fswayAmp = new float[MAX_FLAKES];
    private final float[] fswayFreq = new float[MAX_FLAKES];
    private final float[] fradius = new float[MAX_FLAKES];
    private final float[] falpha = new float[MAX_FLAKES];
    private final float[] fsparkle = new float[MAX_FLAKES];
    private final boolean[] fcrystal = new boolean[MAX_FLAKES];
    private final boolean[] ffromTouch = new boolean[MAX_FLAKES];
    private final boolean[] factive = new boolean[MAX_FLAKES];

    private final float[] bottomPile = new float[PILE_BINS];

    private int activeCount = 0;
    private float timeSec = 0.0f;
    private float currentWind = 0.0f;
    private float camX = 0.0f;
    private float camY = 0.0f;
    private float tiltSlideVel = 0.0f;
    private float idleSeconds = 0.0f;
    private boolean idleThrottled = false;

    private boolean santaActive = false;
    private float santaX = 0.0f;
    private float santaY = 0.65f;
    private final float santaZ = 1.25f;
    private float santaSpeed = 0.28f;
    private boolean santaMovingRight = true;
    private float santaTimer = 14.0f;
    private float nextSantaTime = 24.0f;

    private int rngState = 0x20261204;

    public SnowSim3D() {
        resetSnow(null);
    }

    private float rand01() {
        int x = rngState;
        x ^= (x << 13);
        x ^= (x >>> 17);
        x ^= (x << 5);
        rngState = x;
        return (x & 0x00FFFFFF) / (float) 0x01000000;
    }

    private float randRange(float lo, float hi) {
        return lo + (hi - lo) * rand01();
    }

    private void initFlake(int idx, boolean atTop, AppConfig cfg) {
        // Depth distribution biased slightly toward mid/far for atmospheric 3D look
        float u = rand01();
        float z;
        if (u < 0.18f) {
            z = randRange(Z_MIN, 0.78f); // near bokeh foreground
        } else if (u < 0.62f) {
            z = randRange(0.78f, 1.65f); // mid crisp crystals
        } else {
            z = randRange(1.65f, Z_MAX); // far misty snow
        }

        fz[idx] = z;
        fx[idx] = randRange(-1.35f * z, 1.35f * z) + camX * 0.45f;
        fy[idx] = atTop
                ? randRange(1.02f * z, 1.25f * z) + camY * 0.45f
                : randRange(-0.80f * z, 1.08f * z) + camY * 0.45f;

        fvx[idx] = 0.0f;
        fvy[idx] = -randRange(0.18f, 0.34f) * (0.65f + 0.35f * (1.0f / z));
        fphase[idx] = randRange(0.0f, TWO_PI);
        fswayAmp[idx] = randRange(0.04f, 0.14f);
        fswayFreq[idx] = randRange(0.9f, 2.2f);
        fradius[idx] = randRange(4.5f, 9.5f);
        falpha[idx] = clampF(1.02f - (z - Z_MIN) / (Z_MAX - Z_MIN) * 0.50f, 0.40f, 0.96f);
        fsparkle[idx] = rand01();
        fcrystal[idx] = (z >= 0.68f && z <= 1.85f && rand01() < 0.32f);
        ffromTouch[idx] = false;
        factive[idx] = true;
    }

    public void resetSnow(AppConfig cfg) {
        Arrays.fill(bottomPile, 0.0f);
        Arrays.fill(factive, false);
        activeCount = 0;
        tiltSlideVel = 0.0f;
        idleSeconds = 0.0f;
        idleThrottled = false;
        santaActive = false;
        santaTimer = 10.0f;

        float maxCap = (cfg != null) ? clampF(cfg.maxBottomPileFrac, 0.0f, 0.05f) : 0.03f;
        if (maxCap > 0.001f) {
            float baseSeed = maxCap * 0.65f;
            for (int b = 0; b < PILE_BINS; b++) {
                float t = b / (float) (PILE_BINS - 1);
                float wave = 0.88f
                        + 0.09f * (float) Math.sin(t * Math.PI * 2.3f + 0.6f)
                        + 0.05f * (float) Math.cos(t * Math.PI * 5.1f);
                bottomPile[b] = clampF(baseSeed * wave, 0.0f, maxCap);
            }
            relaxPile(maxCap, 3);
        }

        int initial = (cfg != null) ? targetFlakeCount(cfg, false) : 220;
        initial = Math.min(MAX_FLAKES, Math.max(40, initial));
        for (int i = 0; i < initial; i++) {
            initFlake(i, false, cfg);
        }
        recountActive();
    }

    private void recountActive() {
        int c = 0;
        for (int i = 0; i < MAX_FLAKES; i++) {
            if (factive[i]) c++;
        }
        activeCount = c;
    }

    private int targetFlakeCount(AppConfig cfg, boolean powerSaveMode) {
        int base = (int) (75.0f + cfg.intensity * 365.0f);
        if (powerSaveMode && cfg.autoBatterySaver) {
            base = (int) (base * 0.60f);
        }
        return Math.max(40, Math.min(MAX_FLAKES - 40, base));
    }

    public void step(float dt, AppConfig cfg, boolean powerSaveMode,
                     float tiltX, float tiltY, float homeOffsetX) {
        dt = clampF(dt, 0.0f, 0.08f);
        if (dt <= 0.0f || cfg == null) return;

        timeSec += dt;
        idleSeconds += dt;
        idleThrottled = (idleSeconds >= IDLE_TIMEOUT_SEC);

        // Smooth 3D camera parallax from tilt + launcher home screen swipe
        float depthScale = cfg.depth3dStrength;
        float tx = cfg.enable3dTilt ? clampF(tiltX, -1.0f, 1.0f) : 0.0f;
        float ty = cfg.enable3dTilt ? clampF(tiltY, -1.0f, 1.0f) : 0.0f;
        float hOff = clampF(homeOffsetX, 0.0f, 1.0f) - 0.5f;

        float targetCamX = (tx * 0.38f + hOff * 0.36f) * depthScale
                + (float) Math.sin(timeSec * 0.35f) * 0.025f * depthScale;
        float targetCamY = (ty * 0.26f) * depthScale
                + (float) Math.cos(timeSec * 0.28f) * 0.015f * depthScale;

        float camLerp = Math.min(1.0f, dt * 6.0f);
        camX += (targetCamX - camX) * camLerp;
        camY += (targetCamY - camY) * camLerp;

        // Wind & gusts + 3D tilt horizontal drift
        float baseWind = cfg.windStrength * 0.38f;
        float gust = 0.0f;
        if (cfg.enableWindGusts) {
            float gustAmp = 0.11f + Math.abs(cfg.windStrength) * 0.18f;
            gust = ((float) Math.sin(timeSec * 0.42f) * 0.65f
                    + (float) Math.sin(timeSec * 1.13f) * 0.35f) * gustAmp;
        }
        currentWind = baseWind + gust;
        float tiltDriftX = cfg.enable3dTilt ? tx * (0.45f + 0.35f * depthScale) : 0.0f;

        int targetNormal = targetFlakeCount(cfg, powerSaveMode);
        int normalCount = 0;
        for (int i = 0; i < MAX_FLAKES; i++) {
            if (factive[i] && !ffromTouch[i]) normalCount++;
        }

        // Spawn missing normal flakes gradually
        int toSpawn = Math.min(8, Math.max(0, targetNormal - normalCount));
        if (toSpawn > 0) {
            for (int i = 0; i < MAX_FLAKES && toSpawn > 0; i++) {
                if (!factive[i]) {
                    initFlake(i, true, cfg);
                    toSpawn--;
                }
            }
        }

        float maxPileCap = clampF(cfg.maxBottomPileFrac, 0.0f, 0.05f);
        // Immediately clamp existing pile columns when maxBottomPileFrac decreases
        for (int b = 0; b < PILE_BINS; b++) {
            if (bottomPile[b] > maxPileCap) {
                bottomPile[b] = maxPileCap;
            }
        }

        float accumAmount = idleThrottled ? 0.0f : (0.00045f * (0.65f + cfg.intensity * 0.65f));
        float camShiftX = camX * 0.45f;
        float camShiftY = camY * 0.45f;

        for (int i = 0; i < MAX_FLAKES; i++) {
            if (!factive[i]) continue;

            float z = fz[i];
            float invZ = 1.0f / z;

            if (ffromTouch[i]) {
                fvy[i] -= 0.95f * dt;
                fvx[i] *= Math.max(0.0f, 1.0f - 1.8f * dt);
                fx[i] += (fvx[i] + (currentWind + tiltDriftX) * 0.35f) * dt;
                fy[i] += fvy[i] * dt;
            } else {
                float sway = (float) Math.sin(fphase[i] + timeSec * fswayFreq[i]) * fswayAmp[i];
                fvx[i] *= Math.max(0.0f, 1.0f - 2.4f * dt);
                fx[i] += ((currentWind + tiltDriftX) * (0.65f + 0.35f * invZ) + sway + fvx[i]) * dt;
                fy[i] += fvy[i] * dt;
            }

            float ndcX = (fx[i] - camShiftX) * invZ;
            float ndcY = (fy[i] - camShiftY) * invZ;

            // Wrap horizontally in projected screen space
            if (ndcX < -1.18f) {
                fx[i] += 2.36f * z;
                ndcX = (fx[i] - camShiftX) * invZ;
            } else if (ndcX > 1.18f) {
                fx[i] -= 2.36f * z;
                ndcX = (fx[i] - camShiftX) * invZ;
            }

            // Check landing on raised bottom snow pile (sits above PILE_BASE_FRAC when enabled)
            float normX = (ndcX + 1.0f) * 0.5f;
            int bin = Math.max(0, Math.min(PILE_BINS - 1, (int) (normX * PILE_BINS)));
            float pileTopNdc = (maxPileCap > 0.001f)
                    ? (-1.0f + (PILE_BASE_FRAC + bottomPile[bin]) * 2.0f)
                    : -1.05f;

            if (ndcY <= pileTopNdc && (fvy[i] < 0.0f)) {
                if (accumAmount > 0.0f && maxPileCap > 0.0f && normX >= -0.05f && normX <= 1.05f) {
                    float lowBoost = (bottomPile[bin] < maxPileCap * 0.35f) ? 1.6f : 1.0f;
                    float dep = accumAmount * lowBoost * (ffromTouch[i] ? 1.5f : 1.0f);
                    bottomPile[bin] = Math.min(maxPileCap, bottomPile[bin] + dep);
                    if (bin > 0) bottomPile[bin - 1] = Math.min(maxPileCap, bottomPile[bin - 1] + dep * 0.45f);
                    if (bin + 1 < PILE_BINS) bottomPile[bin + 1] = Math.min(maxPileCap, bottomPile[bin + 1] + dep * 0.45f);
                }

                if (ffromTouch[i] || normalCount > targetNormal) {
                    factive[i] = false;
                    if (!ffromTouch[i]) normalCount--;
                } else {
                    initFlake(i, true, cfg);
                }
            } else if (ndcY < -1.15f || ndcY > 1.55f) {
                if (ffromTouch[i] || normalCount > targetNormal) {
                    factive[i] = false;
                    if (!ffromTouch[i]) normalCount--;
                } else {
                    initFlake(i, true, cfg);
                }
            }
        }

        // Tilt snow rolling & sliding along bottomPile (tiltX > 0 rolls right, tiltX < 0 rolls left)
        if (cfg.enable3dTilt && Math.abs(tx) > 0.06f) {
            float targetSlide = Math.signum(tx) * (Math.abs(tx) - 0.06f) / 0.94f;
            tiltSlideVel += (targetSlide - tiltSlideVel) * Math.min(1.0f, dt * 4.5f);
        } else {
            tiltSlideVel *= Math.max(0.0f, 1.0f - dt * 5.0f);
        }

        if (maxPileCap > 0.0f && Math.abs(tiltSlideVel) > 0.01f) {
            float fluxRate = Math.min(0.45f, Math.abs(tiltSlideVel) * dt * 2.4f);
            boolean rollRight = tiltSlideVel > 0.0f;
            for (int pass = 0; pass < 2; pass++) {
                if (rollRight) {
                    for (int b = PILE_BINS - 2; b >= 0; b--) {
                        float avail = bottomPile[b];
                        float room = maxPileCap - bottomPile[b + 1];
                        if (avail > 0.0001f && room > 0.0f) {
                            float slopeBias = clampF(1.0f + (avail - bottomPile[b + 1]) * 35.0f, 0.35f, 1.8f);
                            float transfer = Math.min(avail * 0.5f, Math.min(room, avail * fluxRate * slopeBias));
                            bottomPile[b] -= transfer;
                            bottomPile[b + 1] += transfer;
                        }
                    }
                } else {
                    for (int b = 1; b < PILE_BINS; b++) {
                        float avail = bottomPile[b];
                        float room = maxPileCap - bottomPile[b - 1];
                        if (avail > 0.0001f && room > 0.0f) {
                            float slopeBias = clampF(1.0f + (avail - bottomPile[b - 1]) * 35.0f, 0.35f, 1.8f);
                            float transfer = Math.min(avail * 0.5f, Math.min(room, avail * fluxRate * slopeBias));
                            bottomPile[b] -= transfer;
                            bottomPile[b - 1] += transfer;
                        }
                    }
                }
            }
        }

        // Subtle sublimation when idle so high peaks gently settle
        if (idleThrottled) {
            float subl = 0.00035f * dt;
            for (int b = 0; b < PILE_BINS; b++) {
                if (bottomPile[b] > maxPileCap * 0.45f) {
                    bottomPile[b] = Math.max(0.0f, bottomPile[b] - subl);
                }
            }
        }

        relaxPile(maxPileCap, 2);
        recountActive();

        // 3D Santa sleigh easter egg
        if (cfg.enableSantaSleigh) {
            if (!santaActive) {
                santaTimer += dt;
                if (santaTimer >= nextSantaTime) {
                    santaTimer = 0.0f;
                    nextSantaTime = randRange(40.0f, 70.0f);
                    santaActive = true;
                    santaMovingRight = rand01() < 0.5f;
                    santaX = santaMovingRight ? -1.45f : 1.45f;
                    santaY = randRange(0.58f, 0.84f);
                    santaSpeed = randRange(0.24f, 0.34f);
                }
            } else {
                float dir = santaMovingRight ? 1.0f : -1.0f;
                santaX += dir * santaSpeed * dt;
                santaY += (float) Math.sin(timeSec * 2.5f) * 0.04f * dt;
                if ((santaMovingRight && santaX > 1.55f) || (!santaMovingRight && santaX < -1.55f)) {
                    santaActive = false;
                }
            }
        } else {
            santaActive = false;
        }
    }

    private void relaxPile(float maxCap, int passes) {
        final float maxDiff = 0.0022f;
        for (int p = 0; p < passes; p++) {
            for (int i = 0; i < PILE_BINS - 1; i++) {
                float diff = bottomPile[i] - bottomPile[i + 1];
                if (diff > maxDiff) {
                    float tr = (diff - maxDiff) * 0.35f;
                    bottomPile[i] -= tr;
                    bottomPile[i + 1] += tr;
                } else if (-diff > maxDiff) {
                    float tr = (-diff - maxDiff) * 0.35f;
                    bottomPile[i + 1] -= tr;
                    bottomPile[i] += tr;
                }
            }
            for (int i = PILE_BINS - 2; i >= 0; i--) {
                float diff = bottomPile[i] - bottomPile[i + 1];
                if (diff > maxDiff) {
                    float tr = (diff - maxDiff) * 0.35f;
                    bottomPile[i] -= tr;
                    bottomPile[i + 1] += tr;
                } else if (-diff > maxDiff) {
                    float tr = (-diff - maxDiff) * 0.35f;
                    bottomPile[i + 1] -= tr;
                    bottomPile[i] += tr;
                }
            }
        }
        for (int i = 0; i < PILE_BINS; i++) {
            bottomPile[i] = clampF(bottomPile[i], 0.0f, maxCap);
        }
    }

    public void notifyActivity() {
        idleSeconds = 0.0f;
        idleThrottled = false;
    }

    /**
     * Interactive touch in normalized screen coords: normX in [0..1] (L->R), normY in [0..1] (Top->Bottom).
     */
    public void onTouch(float normX, float normY, float velX, float velY, boolean clearMode, AppConfig cfg) {
        notifyActivity();
        if (cfg != null && !cfg.touchInteraction) return;

        float touchNdcX = clampF(normX, 0.0f, 1.0f) * 2.0f - 1.0f;
        float touchNdcY = 1.0f - clampF(normY, 0.0f, 1.0f) * 2.0f;
        float camShiftX = camX * 0.45f;
        float camShiftY = camY * 0.45f;

        // Swirl nearby 3D flakes
        float swirlRadius = 0.28f;
        float swirlR2 = swirlRadius * swirlRadius;
        for (int i = 0; i < MAX_FLAKES; i++) {
            if (!factive[i]) continue;
            float invZ = 1.0f / fz[i];
            float ndcX = (fx[i] - camShiftX) * invZ;
            float ndcY = (fy[i] - camShiftY) * invZ;
            float dx = ndcX - touchNdcX;
            float dy = ndcY - touchNdcY;
            float d2 = dx * dx + dy * dy;
            if (d2 < swirlR2 && d2 > 0.0001f) {
                float d = (float) Math.sqrt(d2);
                float falloff = 1.0f - d / swirlRadius;
                float impulse = falloff * (0.45f + 0.55f * invZ);
                fvx[i] += (clampF(velX, -2.5f, 2.5f) * 0.35f + (dx / d) * 0.55f) * impulse;
                fvy[i] += (clampF(-velY, -2.5f, 2.5f) * 0.25f + 0.28f) * impulse;
            }
        }

        float maxCap = (cfg != null) ? clampF(cfg.maxBottomPileFrac, 0.0f, 0.05f) : 0.03f;
        float minHitNormY = 1.0f - PILE_BASE_FRAC - maxCap - 0.14f;
        float maxHitNormY = 1.0f - PILE_BASE_FRAC * 0.20f;
        // Affect bottom thin snow layer if touch is above the nav bar
        if (maxCap > 0.001f && normY >= minHitNormY && normY <= maxHitNormY) {
            int centerBin = Math.max(0, Math.min(PILE_BINS - 1, (int) (clampF(normX, 0.0f, 1.0f) * PILE_BINS)));
            int radBins = 7;
            float displacedLeft = 0.0f;
            float displacedRight = 0.0f;

            for (int b = Math.max(0, centerBin - radBins); b <= Math.min(PILE_BINS - 1, centerBin + radBins); b++) {
                float distFrac = Math.abs(b - centerBin) / (float) radBins;
                if (distFrac >= 1.0f) continue;

                if (clearMode) {
                    bottomPile[b] *= distFrac * 0.45f;
                } else {
                    float factor = (1.0f - distFrac) * 0.42f;
                    float taken = bottomPile[b] * factor;
                    bottomPile[b] -= taken;
                    if (velX > 0.15f) {
                        displacedRight += taken * 0.85f;
                        displacedLeft += taken * 0.15f;
                    } else if (velX < -0.15f) {
                        displacedLeft += taken * 0.85f;
                        displacedRight += taken * 0.15f;
                    } else {
                        if (b >= centerBin) displacedRight += taken;
                        else displacedLeft += taken;
                    }
                }
            }

            if (!clearMode) {
                depositMound(centerBin - radBins - 1, displacedLeft, maxCap);
                depositMound(centerBin + radBins + 1, displacedRight, maxCap);
            }

            spawnTouchPuff(touchNdcX, touchNdcY, velX);
        }
        recountActive();
    }

    private void depositMound(int centerBin, float total, float maxCap) {
        if (total <= 0.0001f) return;
        for (int k = -2; k <= 2; k++) {
            int idx = Math.max(0, Math.min(PILE_BINS - 1, centerBin + k));
            bottomPile[idx] = Math.min(maxCap, bottomPile[idx] + total * MOUND_WEIGHTS[k + 2]);
        }
    }

    private void spawnTouchPuff(float touchNdcX, float touchNdcY, float velX) {
        int spawned = 0;
        for (int i = 0; i < MAX_FLAKES && spawned < 3; i++) {
            if (!factive[i]) {
                float z = randRange(0.75f, 1.35f);
                fz[i] = z;
                fx[i] = (touchNdcX + randRange(-0.04f, 0.04f)) * z + camX * 0.45f;
                fy[i] = (Math.max(-0.95f, touchNdcY) + randRange(0.0f, 0.04f)) * z + camY * 0.45f;
                fvx[i] = clampF(velX, -2.0f, 2.0f) * 0.28f + randRange(-0.35f, 0.35f);
                fvy[i] = randRange(0.28f, 0.62f);
                fphase[i] = randRange(0.0f, TWO_PI);
                fswayAmp[i] = 0.05f;
                fswayFreq[i] = 1.6f;
                fradius[i] = randRange(4.0f, 7.5f);
                falpha[i] = randRange(0.72f, 0.96f);
                fsparkle[i] = rand01();
                fcrystal[i] = false;
                ffromTouch[i] = true;
                factive[i] = true;
                spawned++;
            }
        }
    }

    /**
     * Packs active snowflakes into outData (FLOATS_PER_FLAKE per vertex) and returns vertex count.
     */
    public int fillVertexBuffer(float[] outData) {
        return fillVertexBuffer(outData, null);
    }

    /**
     * Packs active snowflakes into outData (FLOATS_PER_FLAKE per vertex) with dynamic cfg.flakeSize scaling.
     */
    public int fillVertexBuffer(float[] outData, AppConfig cfg) {
        return fillVertexBufferRange(outData, cfg, 0.0f, Float.POSITIVE_INFINITY);
    }

    /**
     * Packs active snowflakes whose z lies in [minZInclusive, maxZExclusive) into outData.
     */
    public int fillVertexBufferRange(float[] outData, AppConfig cfg, float minZInclusive, float maxZExclusive) {
        int written = 0;
        float camShiftX = camX * 0.45f;
        float camShiftY = camY * 0.45f;
        float sizeScale = (cfg != null) ? clampF(cfg.flakeSize, 0.5f, 2.0f) : 1.0f;
        for (int i = 0; i < MAX_FLAKES; i++) {
            if (!factive[i]) continue;
            float z = fz[i];
            if (z < minZInclusive || z >= maxZExclusive) continue;
            float invZ = 1.0f / z;
            float ndcX = (fx[i] - camShiftX) * invZ;
            float ndcY = (fy[i] - camShiftY) * invZ;
            int off = written * FLOATS_PER_FLAKE;
            outData[off] = ndcX;
            outData[off + 1] = ndcY;
            outData[off + 2] = invZ;
            outData[off + 3] = fradius[i] * sizeScale;
            outData[off + 4] = falpha[i];
            outData[off + 5] = fsparkle[i];
            outData[off + 6] = fcrystal[i] ? 1.0f : 0.0f;
            outData[off + 7] = fphase[i];
            written++;
        }
        return written;
    }

    public int getActiveFlakeCount() {
        return activeCount;
    }

    public float getPileHeight(int bin) {
        if (bin < 0 || bin >= PILE_BINS) return 0.0f;
        return bottomPile[bin];
    }

    public float getTotalPileVolume() {
        float sum = 0.0f;
        for (int i = 0; i < PILE_BINS; i++) {
            sum += bottomPile[i];
        }
        return sum;
    }

    public float getFlakeZ(int index) {
        return fz[index];
    }

    public boolean isFlakeActive(int index) {
        return factive[index];
    }

    public float getFlakeSparkle(int index) {
        return fsparkle[index];
    }

    public float getCamX() {
        return camX;
    }

    public float getCamY() {
        return camY;
    }

    public float getTimeSec() {
        return timeSec;
    }

    public float getCurrentWind() {
        return currentWind;
    }

    public boolean isIdleThrottled() {
        return idleThrottled;
    }

    public boolean isSantaActive() {
        return santaActive;
    }

    public float getSantaX() {
        return santaX;
    }

    public float getSantaY() {
        return santaY;
    }

    public float getSantaZ() {
        return santaZ;
    }

    public boolean isSantaMovingRight() {
        return santaMovingRight;
    }

    private static float clampF(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
