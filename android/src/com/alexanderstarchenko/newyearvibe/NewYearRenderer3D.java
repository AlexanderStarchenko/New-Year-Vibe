package com.alexanderstarchenko.newyearvibe;

import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

public final class NewYearRenderer3D {
    private int width = 1;
    private int height = 1;
    private float aspect = 0.5625f;
    private float dpiScale = 2.5f;
    private float maxPointSize = 64.0f;

    // Shader programs & cached attribute/uniform locations
    private int progSky = 0;
    private int aSkyPos = -1, uSkyTime = -1, uSkyTheme = -1, uSkyCam = -1, uSkyAspect = -1;

    private int progMtn = 0;
    private int aMtnPosShade = -1, uMtnOffset = -1, uMtnTopColor = -1, uMtnBotColor = -1;

    private int progPile = 0;
    private int aPilePosGrad = -1, uPileTheme = -1, uPileTime = -1, uPileSparkles = -1;

    private int progSnow = 0;
    private int aSnowPosDepth = -1, aSnowProps = -1, aSnowPhase = -1;
    private int uSnowTime = -1, uSnowDpiScale = -1, uSnowMaxPointSize = -1, uSnowTheme = -1, uSnowEnableSparkles = -1;

    private int progFlat = 0;
    private int aFlatPos = -1, aFlatColor = -1, uFlatOffset = -1;

    private int progBulb = 0;
    private int aBulbPos = -1, aBulbColor = -1, uBulbOffset = -1, uBulbPointSize = -1;

    private int progFrost = 0;
    private int aFrostPos = -1, uFrostIntensity = -1, uFrostTheme = -1, uFrostAspect = -1;

    // Pre-allocated buffers (zero per-frame allocations)
    private final FloatBuffer quadBuf;
    private final FloatBuffer mtnBackBuf;
    private final FloatBuffer mtnFrontBuf;
    private final FloatBuffer pineBuf;
    private int mtnBackVerts = 0;
    private int mtnFrontVerts = 0;
    private int pineVerts = 0;

    private final FloatBuffer pileBuf;
    private final float[] pileScratch = new float[SnowSim3D.PILE_BINS * 2 * 3];

    private final FloatBuffer snowBuf;
    private final float[] snowScratch = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];

    private final FloatBuffer garlandWireBuf;
    private final FloatBuffer garlandBulbBuf;
    private int garlandWireVerts = 0;
    private int garlandBulbVerts = 0;
    private static final int MAX_BULBS = 32;
    private final float[] bulbScratch = new float[MAX_BULBS * 6];

    private final FloatBuffer santaTriBuf;
    private final float[] santaTriScratch = new float[1800 * 6]; // x, y, r, g, b, a
    private final ChristmasTreeRenderer3D treeRenderer = new ChristmasTreeRenderer3D();

    public NewYearRenderer3D() {
        quadBuf = allocFloatBuffer(4 * 2);
        quadBuf.put(new float[]{
                -1.0f, -1.0f,
                 1.0f, -1.0f,
                -1.0f,  1.0f,
                 1.0f,  1.0f
        });
        quadBuf.position(0);

        mtnBackBuf = allocFloatBuffer(128 * 3);
        mtnFrontBuf = allocFloatBuffer(128 * 3);
        pineBuf = allocFloatBuffer(512 * 3);
        buildLandscapeMeshes();

        pileBuf = allocFloatBuffer(SnowSim3D.PILE_BINS * 2 * 3);
        snowBuf = allocFloatBuffer(SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE);

        garlandWireBuf = allocFloatBuffer(128 * 6);
        garlandBulbBuf = allocFloatBuffer(MAX_BULBS * 6);
        buildGarlandWireMesh();

        santaTriBuf = allocFloatBuffer(1800 * 6);
    }

    private static FloatBuffer allocFloatBuffer(int floatCount) {
        return ByteBuffer.allocateDirect(floatCount * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
    }

    private void buildLandscapeMeshes() {
        // Back ridge: triangle strip from y=-1 to procedural alpine peaks
        final int steps = 40;
        float[] back = new float[(steps + 1) * 2 * 3];
        int bi = 0;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            float x = -1.4f + t * 2.8f;
            float peak = -0.34f
                    + 0.16f * (float) Math.sin(t * 7.5 + 0.4)
                    + 0.08f * (float) Math.cos(t * 16.0 - 1.1)
                    + 0.04f * (float) Math.sin(t * 29.0);
            back[bi++] = x; back[bi++] = -1.05f; back[bi++] = 0.0f;
            back[bi++] = x; back[bi++] = peak;  back[bi++] = 1.0f;
        }
        mtnBackVerts = (steps + 1) * 2;
        mtnBackBuf.clear();
        mtnBackBuf.put(back, 0, bi);
        mtnBackBuf.position(0);

        // Front ridge
        float[] front = new float[(steps + 1) * 2 * 3];
        int fi = 0;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            float x = -1.4f + t * 2.8f;
            float peak = -0.52f
                    + 0.12f * (float) Math.sin(t * 9.2 + 2.1)
                    + 0.07f * (float) Math.cos(t * 19.5 + 0.5);
            front[fi++] = x; front[fi++] = -1.05f; front[fi++] = 0.0f;
            front[fi++] = x; front[fi++] = peak;  front[fi++] = 0.8f;
        }
        mtnFrontVerts = (steps + 1) * 2;
        mtnFrontBuf.clear();
        mtnFrontBuf.put(front, 0, fi);
        mtnFrontBuf.position(0);

        // Foreground pine tree silhouettes along valley bottom
        final int trees = 26;
        float[] pines = new float[trees * 3 * 3 * 3]; // 3 stacked triangles per pine
        int pi = 0;
        for (int t = 0; t < trees; t++) {
            float frac = t / (float) (trees - 1);
            float cx = -1.30f + frac * 2.60f + (float) Math.sin(t * 4.3) * 0.03f;
            float baseH = -0.78f + (float) Math.sin(t * 2.9) * 0.04f;
            float treeH = 0.14f + 0.09f * (0.5f + 0.5f * (float) Math.cos(t * 5.7));
            float treeW = treeH * 0.42f;
            for (int tier = 0; tier < 3; tier++) {
                float ty0 = baseH + tier * (treeH * 0.28f);
                float ty1 = ty0 + treeH * 0.48f;
                float tw = treeW * (1.0f - tier * 0.24f);
                pines[pi++] = cx - tw; pines[pi++] = ty0; pines[pi++] = 0.15f;
                pines[pi++] = cx + tw; pines[pi++] = ty0; pines[pi++] = 0.15f;
                pines[pi++] = cx;      pines[pi++] = ty1; pines[pi++] = 0.65f + tier * 0.15f;
            }
        }
        pineVerts = pi / 3;
        pineBuf.clear();
        pineBuf.put(pines, 0, pi);
        pineBuf.position(0);
    }

    private void buildGarlandWireMesh() {
        final int swags = 3;
        final int segsPerSwag = 18;
        float[] wire = new float[(swags * segsPerSwag + 1) * 6];
        int wi = 0;
        float swagW = 2.6f / swags; // spans [-1.3 .. 1.3] so parallax never exposes edges
        for (int s = 0; s < swags; s++) {
            float x0 = -1.3f + s * swagW;
            float dip = (s % 2 == 0) ? 0.075f : 0.062f;
            int endK = (s == swags - 1) ? segsPerSwag : segsPerSwag - 1;
            for (int k = 0; k <= endK; k++) {
                float t = k / (float) segsPerSwag;
                float px = x0 + t * swagW;
                float py = 0.90f - dip * (4.0f * t * (1.0f - t));
                wire[wi++] = px; wire[wi++] = py;
                wire[wi++] = 0.09f; wire[wi++] = 0.22f; wire[wi++] = 0.14f; wire[wi++] = 0.88f;
            }
        }
        garlandWireVerts = wi / 6;
        garlandWireBuf.clear();
        garlandWireBuf.put(wire, 0, wi);
        garlandWireBuf.position(0);
    }

    public void onSurfaceCreated() {
        int[] range = new int[2];
        GLES20.glGetIntegerv(GLES20.GL_ALIASED_POINT_SIZE_RANGE, range, 0);
        maxPointSize = Math.max(16.0f, Math.min(96.0f, (float) range[1]));

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);

        progSky = createProgram(VS_QUAD, FS_SKY);
        if (progSky != 0) {
            aSkyPos = GLES20.glGetAttribLocation(progSky, "aPos");
            uSkyTime = GLES20.glGetUniformLocation(progSky, "uTime");
            uSkyTheme = GLES20.glGetUniformLocation(progSky, "uTheme");
            uSkyCam = GLES20.glGetUniformLocation(progSky, "uCam");
            uSkyAspect = GLES20.glGetUniformLocation(progSky, "uAspect");
        } else {
            aSkyPos = uSkyTime = uSkyTheme = uSkyCam = uSkyAspect = -1;
        }

        progMtn = createProgram(VS_MTN, FS_MTN);
        if (progMtn != 0) {
            aMtnPosShade = GLES20.glGetAttribLocation(progMtn, "aPosShade");
            uMtnOffset = GLES20.glGetUniformLocation(progMtn, "uOffset");
            uMtnTopColor = GLES20.glGetUniformLocation(progMtn, "uTopColor");
            uMtnBotColor = GLES20.glGetUniformLocation(progMtn, "uBotColor");
        } else {
            aMtnPosShade = uMtnOffset = uMtnTopColor = uMtnBotColor = -1;
        }

        progPile = createProgram(VS_PILE, FS_PILE);
        if (progPile != 0) {
            aPilePosGrad = GLES20.glGetAttribLocation(progPile, "aPosGrad");
            uPileTheme = GLES20.glGetUniformLocation(progPile, "uTheme");
            uPileTime = GLES20.glGetUniformLocation(progPile, "uTime");
            uPileSparkles = GLES20.glGetUniformLocation(progPile, "uSparkles");
        } else {
            aPilePosGrad = uPileTheme = uPileTime = uPileSparkles = -1;
        }

        progSnow = createProgram(VS_SNOW, FS_SNOW);
        if (progSnow != 0) {
            aSnowPosDepth = GLES20.glGetAttribLocation(progSnow, "aPosDepth");
            aSnowProps = GLES20.glGetAttribLocation(progSnow, "aProps");
            aSnowPhase = GLES20.glGetAttribLocation(progSnow, "aPhase");
            uSnowTime = GLES20.glGetUniformLocation(progSnow, "uTime");
            uSnowDpiScale = GLES20.glGetUniformLocation(progSnow, "uDpiScale");
            uSnowMaxPointSize = GLES20.glGetUniformLocation(progSnow, "uMaxPointSize");
            uSnowTheme = GLES20.glGetUniformLocation(progSnow, "uTheme");
            uSnowEnableSparkles = GLES20.glGetUniformLocation(progSnow, "uEnableSparkles");
        } else {
            aSnowPosDepth = aSnowProps = aSnowPhase = -1;
            uSnowTime = uSnowDpiScale = uSnowMaxPointSize = uSnowTheme = uSnowEnableSparkles = -1;
        }

        progFlat = createProgram(VS_FLAT, FS_FLAT);
        if (progFlat != 0) {
            aFlatPos = GLES20.glGetAttribLocation(progFlat, "aPos");
            aFlatColor = GLES20.glGetAttribLocation(progFlat, "aColor");
            uFlatOffset = GLES20.glGetUniformLocation(progFlat, "uOffset");
        } else {
            aFlatPos = aFlatColor = uFlatOffset = -1;
        }

        progBulb = createProgram(VS_FLAT, FS_BULB);
        if (progBulb != 0) {
            aBulbPos = GLES20.glGetAttribLocation(progBulb, "aPos");
            aBulbColor = GLES20.glGetAttribLocation(progBulb, "aColor");
            uBulbOffset = GLES20.glGetUniformLocation(progBulb, "uOffset");
            uBulbPointSize = GLES20.glGetUniformLocation(progBulb, "uPointSize");
        } else {
            aBulbPos = aBulbColor = uBulbOffset = uBulbPointSize = -1;
        }

        progFrost = createProgram(VS_QUAD, FS_FROST);
        if (progFrost != 0) {
            aFrostPos = GLES20.glGetAttribLocation(progFrost, "aPos");
            uFrostIntensity = GLES20.glGetUniformLocation(progFrost, "uFrostIntensity");
            uFrostTheme = GLES20.glGetUniformLocation(progFrost, "uTheme");
            uFrostAspect = GLES20.glGetUniformLocation(progFrost, "uAspect");
        } else {
            aFrostPos = uFrostIntensity = uFrostTheme = uFrostAspect = -1;
        }

        treeRenderer.onSurfaceCreated();
    }

    public void onSurfaceChanged(int w, int h, float density) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        aspect = width / (float) height;
        dpiScale = Math.max(1.0f, Math.min(4.5f, density));
        GLES20.glViewport(0, 0, width, height);
    }

    public void render(SnowSim3D sim, AppConfig cfg) {
        if (sim == null || cfg == null) return;
        render(sim, cfg, cfg.scene);
    }

    public void render(SnowSim3D sim, AppConfig cfg, int activeScene) {
        if (sim == null || cfg == null) return;

        final float time = sim.getTimeSec();
        final float camX = sim.getCamX();
        final float camY = sim.getCamY();
        final int theme = cfg.theme;

        GLES20.glClearColor(0.03f, 0.06f, 0.14f, 1.0f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        // 1. Night Sky + Stars + Aurora
        if (progSky != 0 && aSkyPos >= 0) {
            GLES20.glUseProgram(progSky);
            int skyPos = setQuadAttrib(aSkyPos);
            GLES20.glUniform1f(uSkyTime, time);
            GLES20.glUniform1f(uSkyTheme, (float) theme);
            GLES20.glUniform2f(uSkyCam, camX, camY);
            GLES20.glUniform1f(uSkyAspect, aspect);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(skyPos);
        }

        if (activeScene == AppConfig.SCENE_TREE) {
            // 2a. Night snowy clearing behind tree & Santa
            treeRenderer.renderClearing(time, theme, camX, camY, aspect);

            // 2b. High-detail Santa Sleigh flying across upper night sky
            if (cfg.enableSantaSleigh && sim.isSantaActive()) {
                drawSanta(sim, time, camX, camY);
            }

            // 2c. Far/mid snowflakes falling behind the Christmas tree
            int backCount = sim.fillVertexBufferRange(snowScratch, cfg, 1.15f, 10.0f);
            drawSnowVertices(backCount, time, theme, cfg.enableSparkles);

            // 2d. Volumetric 3D Christmas Tree, tinsel, lights, baubles, star, gifts & bunnies
            treeRenderer.renderTreeForeground(
                    time, theme, camX, camY, aspect, dpiScale, maxPointSize,
                    cfg.enableSparkles, cfg.showTreeBody);

            // 2e. Foreground bokeh snowflakes drifting in front of the tree
            int frontCount = sim.fillVertexBufferRange(snowScratch, cfg, 0.0f, 1.15f);
            drawSnowVertices(frontCount, time, theme, cfg.enableSparkles);
        } else {
            // 2. 3D Parallax Mountains & Pine Forest
            if (cfg.enableMountains && progMtn != 0 && aMtnPosShade >= 0) {
                GLES20.glUseProgram(progMtn);

                // Back ridge
                if (theme == 1) {
                    GLES20.glUniform3f(uMtnTopColor, 0.16f, 0.34f, 0.42f);
                    GLES20.glUniform3f(uMtnBotColor, 0.04f, 0.12f, 0.18f);
                } else if (theme == 2) {
                    GLES20.glUniform3f(uMtnTopColor, 0.34f, 0.28f, 0.32f);
                    GLES20.glUniform3f(uMtnBotColor, 0.12f, 0.08f, 0.14f);
                } else {
                    GLES20.glUniform3f(uMtnTopColor, 0.24f, 0.36f, 0.56f);
                    GLES20.glUniform3f(uMtnBotColor, 0.07f, 0.13f, 0.25f);
                }
                GLES20.glUniform2f(uMtnOffset, -camX * 0.18f, -camY * 0.08f);
                drawMtnBuffer(mtnBackBuf, mtnBackVerts, GLES20.GL_TRIANGLE_STRIP);

                // Front ridge
                if (theme == 1) {
                    GLES20.glUniform3f(uMtnTopColor, 0.11f, 0.26f, 0.32f);
                    GLES20.glUniform3f(uMtnBotColor, 0.02f, 0.07f, 0.11f);
                } else if (theme == 2) {
                    GLES20.glUniform3f(uMtnTopColor, 0.24f, 0.19f, 0.22f);
                    GLES20.glUniform3f(uMtnBotColor, 0.07f, 0.04f, 0.08f);
                } else {
                    GLES20.glUniform3f(uMtnTopColor, 0.15f, 0.25f, 0.42f);
                    GLES20.glUniform3f(uMtnBotColor, 0.04f, 0.08f, 0.17f);
                }
                GLES20.glUniform2f(uMtnOffset, -camX * 0.36f, -camY * 0.14f);
                drawMtnBuffer(mtnFrontBuf, mtnFrontVerts, GLES20.GL_TRIANGLE_STRIP);

                // Pine silhouettes
                GLES20.glUniform3f(uMtnTopColor, 0.12f, 0.24f, 0.26f);
                GLES20.glUniform3f(uMtnBotColor, 0.02f, 0.06f, 0.10f);
                GLES20.glUniform2f(uMtnOffset, -camX * 0.55f, -camY * 0.18f);
                drawMtnBuffer(pineBuf, pineVerts, GLES20.GL_TRIANGLES);
            }

            // 3. Santa Sleigh + Reindeer + Golden Stardust
            if (cfg.enableSantaSleigh && sim.isSantaActive()) {
                drawSanta(sim, time, camX, camY);
            }
        }

        // Bottom thin snow layer
        if (progPile != 0 && aPilePosGrad >= 0) {
            drawBottomPile(sim, cfg, time, theme);
        }

        if (activeScene != AppConfig.SCENE_TREE) {
            // 5. 3D Volumetric Snowflakes (1 draw call)
            int flakeCount = sim.fillVertexBuffer(snowScratch, cfg);
            drawSnowVertices(flakeCount, time, theme, cfg.enableSparkles);
        }

        // 6. Top Festive Garland (below status bar)
        if (cfg.enableGarlands) {
            drawTopGarland(time, theme, camX, camY);
        }

        // 7. Strong Procedural Corner Frost
        if (cfg.enableFrostCorners && cfg.frostIntensity > 0.01f && progFrost != 0 && aFrostPos >= 0) {
            GLES20.glUseProgram(progFrost);
            int frostPos = setQuadAttrib(aFrostPos);
            GLES20.glUniform1f(uFrostIntensity, cfg.frostIntensity);
            GLES20.glUniform1f(uFrostTheme, (float) theme);
            GLES20.glUniform1f(uFrostAspect, aspect);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(frostPos);
        }
    }

    private void drawSnowVertices(int flakeCount, float time, int theme, boolean enableSparkles) {
        if (flakeCount <= 0 || progSnow == 0 || aSnowPosDepth < 0 || aSnowProps < 0 || aSnowPhase < 0) return;

        snowBuf.clear();
        snowBuf.put(snowScratch, 0, flakeCount * SnowSim3D.FLOATS_PER_FLAKE);
        snowBuf.position(0);

        GLES20.glUseProgram(progSnow);
        int stride = SnowSim3D.FLOATS_PER_FLAKE * 4;

        GLES20.glEnableVertexAttribArray(aSnowPosDepth);
        snowBuf.position(0);
        GLES20.glVertexAttribPointer(aSnowPosDepth, 3, GLES20.GL_FLOAT, false, stride, snowBuf);

        GLES20.glEnableVertexAttribArray(aSnowProps);
        snowBuf.position(3);
        GLES20.glVertexAttribPointer(aSnowProps, 4, GLES20.GL_FLOAT, false, stride, snowBuf);

        GLES20.glEnableVertexAttribArray(aSnowPhase);
        snowBuf.position(7);
        GLES20.glVertexAttribPointer(aSnowPhase, 1, GLES20.GL_FLOAT, false, stride, snowBuf);

        GLES20.glUniform1f(uSnowTime, time);
        GLES20.glUniform1f(uSnowDpiScale, dpiScale);
        GLES20.glUniform1f(uSnowMaxPointSize, maxPointSize);
        GLES20.glUniform1f(uSnowTheme, (float) theme);
        GLES20.glUniform1f(uSnowEnableSparkles, enableSparkles ? 1.0f : 0.0f);

        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, flakeCount);

        GLES20.glDisableVertexAttribArray(aSnowPosDepth);
        GLES20.glDisableVertexAttribArray(aSnowProps);
        GLES20.glDisableVertexAttribArray(aSnowPhase);
    }

    private void drawMtnBuffer(FloatBuffer buf, int vertCount, int mode) {
        if (aMtnPosShade < 0) return;
        GLES20.glEnableVertexAttribArray(aMtnPosShade);
        buf.position(0);
        GLES20.glVertexAttribPointer(aMtnPosShade, 3, GLES20.GL_FLOAT, false, 12, buf);
        GLES20.glDrawArrays(mode, 0, vertCount);
        GLES20.glDisableVertexAttribArray(aMtnPosShade);
    }

    private void drawBottomPile(SnowSim3D sim, AppConfig cfg, float time, int theme) {
        if (cfg.maxBottomPileFrac <= 0.001f || sim.getTotalPileVolume() <= 0.001f) return;

        int pi = 0;
        for (int i = 0; i < SnowSim3D.PILE_BINS; i++) {
            float x = -1.0f + (i / (float) (SnowSim3D.PILE_BINS - 1)) * 2.0f;
            float h = sim.getPileHeight(i);
            float topY = -1.0f + (SnowSim3D.PILE_BASE_FRAC + h) * 2.0f;
            pileScratch[pi++] = x; pileScratch[pi++] = -1.02f; pileScratch[pi++] = 0.0f;
            pileScratch[pi++] = x; pileScratch[pi++] = topY;   pileScratch[pi++] = 1.0f;
        }
        pileBuf.clear();
        pileBuf.put(pileScratch, 0, pi);
        pileBuf.position(0);

        GLES20.glUseProgram(progPile);
        GLES20.glEnableVertexAttribArray(aPilePosGrad);
        GLES20.glVertexAttribPointer(aPilePosGrad, 3, GLES20.GL_FLOAT, false, 12, pileBuf);

        GLES20.glUniform1f(uPileTheme, (float) theme);
        GLES20.glUniform1f(uPileTime, time);
        GLES20.glUniform1f(uPileSparkles, cfg.enableSparkles ? 1.0f : 0.0f);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, SnowSim3D.PILE_BINS * 2);
        GLES20.glDisableVertexAttribArray(aPilePosGrad);
    }

    private void drawTopGarland(float time, int theme, float camX, float camY) {
        float offsetX = -camX * 0.32f;
        float offsetY = -camY * 0.06f;

        if (progFlat != 0 && aFlatPos >= 0 && aFlatColor >= 0) {
            GLES20.glUseProgram(progFlat);
            GLES20.glUniform2f(uFlatOffset, offsetX, offsetY);

            GLES20.glEnableVertexAttribArray(aFlatPos);
            GLES20.glEnableVertexAttribArray(aFlatColor);
            garlandWireBuf.position(0);
            GLES20.glVertexAttribPointer(aFlatPos, 2, GLES20.GL_FLOAT, false, 24, garlandWireBuf);
            garlandWireBuf.position(2);
            GLES20.glVertexAttribPointer(aFlatColor, 4, GLES20.GL_FLOAT, false, 24, garlandWireBuf);
            GLES20.glLineWidth(Math.max(2.0f, dpiScale * 1.4f));
            GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, garlandWireVerts);
            GLES20.glDisableVertexAttribArray(aFlatPos);
            GLES20.glDisableVertexAttribArray(aFlatColor);
        }

        if (progBulb == 0 || aBulbPos < 0 || aBulbColor < 0) return;

        // Bulbs
        int bi = 0;
        int idx = 0;
        final int swags = 3;
        final float swagW = 2.6f / swags;
        final float[][] palette = getBulbPalette(theme);

        for (int s = 0; s < swags; s++) {
            float x0 = -1.3f + s * swagW;
            float dip = (s % 2 == 0) ? 0.075f : 0.062f;
            for (int b = 1; b <= 6; b++) {
                if (idx >= MAX_BULBS) break;
                float t = b / 7.0f;
                float bx = x0 + t * swagW;
                float by = 0.90f - dip * (4.0f * t * (1.0f - t)) - 0.012f;
                float pulse = 0.65f + 0.35f * (float) Math.sin(time * 2.6f + idx * 0.85f);
                float[] c = palette[idx % palette.length];
                bulbScratch[bi++] = bx;
                bulbScratch[bi++] = by;
                bulbScratch[bi++] = c[0];
                bulbScratch[bi++] = c[1];
                bulbScratch[bi++] = c[2];
                bulbScratch[bi++] = pulse;
                idx++;
            }
        }
        garlandBulbVerts = idx;
        garlandBulbBuf.clear();
        garlandBulbBuf.put(bulbScratch, 0, bi);
        garlandBulbBuf.position(0);

        GLES20.glUseProgram(progBulb);
        GLES20.glUniform2f(uBulbOffset, offsetX, offsetY);
        GLES20.glUniform1f(uBulbPointSize, Math.min(maxPointSize, 16.0f * dpiScale));

        GLES20.glEnableVertexAttribArray(aBulbPos);
        GLES20.glEnableVertexAttribArray(aBulbColor);
        garlandBulbBuf.position(0);
        GLES20.glVertexAttribPointer(aBulbPos, 2, GLES20.GL_FLOAT, false, 24, garlandBulbBuf);
        garlandBulbBuf.position(2);
        GLES20.glVertexAttribPointer(aBulbColor, 4, GLES20.GL_FLOAT, false, 24, garlandBulbBuf);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, garlandBulbVerts);
        GLES20.glDisableVertexAttribArray(aBulbPos);
        GLES20.glDisableVertexAttribArray(aBulbColor);
    }

    private void drawSanta(SnowSim3D sim, float time, float camX, float camY) {
        float sx = (sim.getSantaX() - camX * 0.35f) / sim.getSantaZ();
        float sy = (sim.getSantaY() - camY * 0.35f) / sim.getSantaZ()
                + (float) Math.sin(time * 3.8f) * 0.008f;
        float dir = sim.isSantaMovingRight() ? 1.0f : -1.0f;
        float scX = 0.0029f * dir / Math.max(0.45f, aspect);
        float scY = 0.0029f;

        // Golden stardust trail (24 twinkling points behind sleigh)
        if (progBulb != 0 && aBulbPos >= 0 && aBulbColor >= 0) {
            GLES20.glUseProgram(progBulb);
            GLES20.glUniform2f(uBulbOffset, 0.0f, 0.0f);
            GLES20.glUniform1f(uBulbPointSize, Math.min(maxPointSize, 6.2f * dpiScale));
            GLES20.glEnableVertexAttribArray(aBulbPos);
            GLES20.glEnableVertexAttribArray(aBulbColor);
            int bi = 0;
            for (int i = 0; i < 24; i++) {
                float fade = 1.0f - i / 24.0f;
                float twinkle = 0.7f + 0.3f * (float) Math.sin(time * 7.5f + i * 1.3f);
                bulbScratch[bi++] = sx - dir * (0.048f + i * 0.015f);
                bulbScratch[bi++] = sy + 0.003f + (float) Math.sin(time * 5.0f + i * 0.85f) * (0.005f + i * 0.0007f);
                bulbScratch[bi++] = 1.0f;
                bulbScratch[bi++] = 0.86f + 0.10f * twinkle;
                bulbScratch[bi++] = 0.42f + 0.25f * fade;
                bulbScratch[bi++] = 0.90f * fade * twinkle;
            }
            garlandBulbBuf.clear();
            garlandBulbBuf.put(bulbScratch, 0, bi);
            garlandBulbBuf.position(0);
            GLES20.glVertexAttribPointer(aBulbPos, 2, GLES20.GL_FLOAT, false, 24, garlandBulbBuf);
            garlandBulbBuf.position(2);
            GLES20.glVertexAttribPointer(aBulbColor, 4, GLES20.GL_FLOAT, false, 24, garlandBulbBuf);
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 24);
            GLES20.glDisableVertexAttribArray(aBulbPos);
            GLES20.glDisableVertexAttribArray(aBulbColor);
        }

        if (progFlat == 0 || aFlatPos < 0 || aFlatColor < 0) return;

        int ti = 0;

        // 1. Curved golden sleigh runners + struts
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, -23.0f, -12.0f, -13.0f, -14.2f, 1.05f, 0.96f, 0.80f, 0.32f, 0.98f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, -13.0f, -14.2f,  13.0f, -14.2f, 1.05f, 0.96f, 0.80f, 0.32f, 0.98f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY,  13.0f, -14.2f,  20.0f, -11.8f, 1.05f, 0.96f, 0.80f, 0.32f, 0.98f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY,  20.0f, -11.8f,  23.5f,  -7.5f, 0.95f, 0.98f, 0.85f, 0.40f, 0.98f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY,  23.5f,  -7.5f,  21.0f,  -4.8f, 0.85f, 0.98f, 0.85f, 0.40f, 0.98f);
        // Runner struts
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, -12.0f, -14.0f, -10.5f, -8.5f, 0.85f, 0.88f, 0.70f, 0.28f, 0.96f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY,   9.5f, -14.0f,  10.5f, -8.5f, 0.85f, 0.88f, 0.70f, 0.28f, 0.96f);

        // 2. Toy sack behind Santa + peeking colorful presents
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -15.5f, 4.5f, -11.2f, 9.2f, 0.20f, 0.76f, 0.42f, 0.96f);
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -11.5f, 4.5f,  -7.2f, 8.8f, 0.25f, 0.56f, 0.95f, 0.96f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -11.5f, 0.5f, 6.2f, 6.2f, 10, 0.46f, 0.28f, 0.16f, 0.98f);
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -13.5f, 5.2f, -9.2f, 6.6f, 0.94f, 0.76f, 0.28f, 0.98f);

        // 3. Sculpted 3D crimson sleigh body & backrest + gold trim
        ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, -21.0f,  5.5f, -17.5f, -9.5f, -12.5f, -9.5f, 0.66f, 0.10f, 0.14f, 0.98f);
        ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, -21.0f,  5.5f, -12.5f, -9.5f, -14.0f,  3.8f, 0.78f, 0.13f, 0.17f, 0.98f);
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -15.0f, -9.8f,  13.5f, -2.5f, 0.76f, 0.12f, 0.16f, 0.98f);
        // Sleigh front curved prow
        ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY,  13.5f, -9.8f,  18.5f, -6.5f,  17.5f,  1.5f, 0.84f, 0.15f, 0.19f, 0.98f);
        ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY,  13.5f, -9.8f,  17.5f,  1.5f,  12.0f, -2.5f, 0.80f, 0.14f, 0.18f, 0.98f);
        // Underside shading & bright gold trim lines
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -16.5f, -10.5f, 14.5f, -8.5f, 0.48f, 0.07f, 0.10f, 0.96f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, -20.8f,  5.5f, -14.0f,  3.8f, 0.75f, 0.98f, 0.82f, 0.34f, 0.96f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, -14.0f, -2.5f,  12.5f, -2.5f, 0.75f, 0.98f, 0.82f, 0.34f, 0.96f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY,  12.5f, -2.5f,  17.6f,  1.5f, 0.75f, 0.98f, 0.82f, 0.34f, 0.96f);

        // 4. Detailed Santa Claus
        // Red coat torso + white fur shoulder/hem trim + belt & gold buckle
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -2.5f, 0.8f, 5.6f, 5.8f, 10, 0.86f, 0.14f, 0.18f, 0.98f);
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -7.8f, -1.6f, 2.8f, 0.4f, 0.12f, 0.10f, 0.10f, 0.96f);
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, -1.5f, -1.7f, 1.0f, 0.5f, 0.96f, 0.80f, 0.28f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -2.2f, 5.2f, 4.6f, 1.5f, 8, 0.96f, 0.97f, 1.0f, 0.98f);
        // Reaching arm + white cuff + mitten holding reins
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, -0.5f, 3.5f, 5.8f, 2.2f, 1.65f, 0.86f, 0.14f, 0.18f, 0.98f);
        ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, 4.6f, 0.9f, 6.4f, 3.6f, 0.96f, 0.97f, 1.0f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, 7.0f, 2.3f, 1.7f, 1.5f, 8, 0.72f, 0.12f, 0.16f, 0.98f);
        // Rosy face + multi-lobed fluffy white beard + hat + pom-pom
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -2.2f, 8.6f, 3.2f, 3.2f, 10, 0.98f, 0.78f, 0.68f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -1.6f, 6.0f, 3.4f, 2.7f, 8, 0.97f, 0.98f, 1.0f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -3.2f, 5.0f, 2.2f, 1.8f, 8, 0.95f, 0.96f, 1.0f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY,  0.2f, 5.6f, 2.0f, 1.6f, 8, 0.95f, 0.96f, 1.0f, 0.98f);
        // Hat cone + drooping tail + white brim + pom-pom
        ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, -6.0f, 10.6f, 1.2f, 10.6f, -5.2f, 17.5f, 0.86f, 0.14f, 0.18f, 0.98f);
        ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, -5.8f, 16.5f, -4.0f, 15.2f, -8.8f, 14.5f, 0.80f, 0.12f, 0.16f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -2.4f, 10.8f, 3.8f, 1.25f, 8, 0.97f, 0.98f, 1.0f, 0.98f);
        ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, -9.2f, 14.4f, 1.65f, 1.65f, 8, 0.98f, 0.99f, 1.0f, 0.98f);

        // 5. Golden reins connecting Santa's hand to all 3 reindeer
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, 7.2f, 2.3f, 39.0f, 1.8f, 0.42f, 0.96f, 0.84f, 0.48f, 0.88f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, 39.0f, 1.8f, 65.0f, 1.8f, 0.40f, 0.96f, 0.84f, 0.48f, 0.86f);
        ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, 65.0f, 1.8f, 91.0f, 1.8f, 0.38f, 0.96f, 0.84f, 0.48f, 0.84f);

        // 6. Three detailed galloping reindeer
        for (int d = 0; d < 3; d++) {
            float dx = DEER_X[d];
            float gPhase = time * 8.2f + d * 1.15f;
            float fg = (float) Math.sin(gPhase) * 3.8f;
            float bg = (float) Math.sin(gPhase + 2.4f) * 3.8f;
            float dy = (float) Math.cos(gPhase) * 1.1f;

            // Back legs (far side, darker shade)
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx - 5.2f, -4.5f + dy, dx - 6.8f - bg * 0.55f, -9.0f + dy, 0.95f, 0.30f, 0.18f, 0.11f, 0.96f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx - 6.8f - bg * 0.55f, -9.0f + dy, dx - 8.5f - bg, -12.8f + dy, 0.72f, 0.26f, 0.15f, 0.10f, 0.96f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 4.0f, -4.2f + dy, dx + 5.5f + fg * 0.55f, -8.8f + dy, 0.95f, 0.30f, 0.18f, 0.11f, 0.96f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 5.5f + fg * 0.55f, -8.8f + dy, dx + 7.2f + fg, -12.6f + dy, 0.72f, 0.26f, 0.15f, 0.10f, 0.96f);

            // White fluffy tail
            ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, dx - 7.5f, -1.8f + dy, dx - 10.6f, -0.5f + dy, dx - 8.6f, 0.6f + dy, 0.92f, 0.88f, 0.82f, 0.96f);

            // Chestnut torso + soft lighter belly
            ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx, -2.5f + dy, 8.2f, 4.1f, 10, 0.48f, 0.30f, 0.19f, 0.98f);
            ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 0.4f, -4.1f + dy, 5.8f, 1.7f, 8, 0.64f, 0.45f, 0.31f, 0.96f);

            // Near legs (lit chestnut)
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx - 5.6f, -4.0f + dy, dx - 6.0f + fg * 0.45f, -8.8f + dy, 1.05f, 0.44f, 0.27f, 0.17f, 0.98f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx - 6.0f + fg * 0.45f, -8.8f + dy, dx - 7.6f - bg * 0.8f, -12.8f + dy, 0.78f, 0.36f, 0.22f, 0.14f, 0.98f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 4.4f, -3.8f + dy, dx + 6.4f + fg * 0.65f, -8.6f + dy, 1.05f, 0.44f, 0.27f, 0.17f, 0.98f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 6.4f + fg * 0.65f, -8.6f + dy, dx + 8.8f + fg * 0.95f, -12.5f + dy, 0.78f, 0.36f, 0.22f, 0.14f, 0.98f);

            // Arched neck & sculpted head + muzzle + ear
            ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, dx + 4.0f, -2.5f + dy, dx + 7.5f, 0.2f + dy, dx + 10.6f, 6.2f + dy, 0.48f, 0.30f, 0.19f, 0.98f);
            ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, dx + 4.0f, -2.5f + dy, dx + 10.6f, 6.2f + dy, dx + 6.8f, 6.5f + dy, 0.48f, 0.30f, 0.19f, 0.98f);
            // Red & gold harness collar
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 4.6f, -1.8f + dy, dx + 7.8f, 2.2f + dy, 1.0f, 0.82f, 0.16f, 0.20f, 0.98f);
            ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, dx + 5.6f, -0.3f + dy, dx + 7.2f, 1.1f + dy, 0.98f, 0.82f, 0.30f, 0.98f);

            // Head, tan muzzle, ear, eye
            ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 9.8f, 6.8f + dy, 3.7f, 2.4f, 8, 0.50f, 0.31f, 0.20f, 0.98f);
            ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 12.6f, 6.2f + dy, 2.1f, 1.4f, 8, 0.66f, 0.47f, 0.33f, 0.98f);
            ti = pushTri(santaTriScratch, ti, sx, sy, scX, scY, dx + 7.2f, 8.2f + dy, dx + 8.6f, 8.8f + dy, dx + 6.5f, 11.2f + dy, 0.48f, 0.30f, 0.19f, 0.98f);
            ti = pushQuad(santaTriScratch, ti, sx, sy, scX, scY, dx + 10.2f, 7.1f + dy, dx + 11.0f, 7.9f + dy, 0.08f, 0.08f, 0.10f, 0.98f);

            // Branched golden-brown antlers
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 8.6f, 8.8f + dy, dx + 6.2f, 15.6f + dy, 0.52f, 0.78f, 0.60f, 0.36f, 0.96f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 7.6f, 11.8f + dy, dx + 10.6f, 14.0f + dy, 0.42f, 0.78f, 0.60f, 0.36f, 0.96f);
            ti = pushThickLine(santaTriScratch, ti, sx, sy, scX, scY, dx + 6.9f, 13.8f + dy, dx + 4.4f, 14.8f + dy, 0.40f, 0.78f, 0.60f, 0.36f, 0.96f);

            // Lead reindeer glowing Rudolph nose
            if (d == 2) {
                float glowPulse = 0.85f + 0.15f * (float) Math.sin(time * 6.5f);
                ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 14.6f, 6.5f + dy, 4.4f * glowPulse, 4.4f * glowPulse, 10, 1.0f, 0.22f, 0.22f, 0.28f);
                ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 14.6f, 6.5f + dy, 2.5f * glowPulse, 2.5f * glowPulse, 10, 1.0f, 0.28f, 0.24f, 0.58f);
                ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 14.6f, 6.5f + dy, 1.45f, 1.45f, 8, 1.0f, 0.24f, 0.20f, 1.0f);
                ti = pushEllipse(santaTriScratch, ti, sx, sy, scX, scY, dx + 14.2f, 6.9f + dy, 0.55f, 0.55f, 6, 1.0f, 0.92f, 0.92f, 0.95f);
            }
        }

        int vertCount = ti / 6;
        if (vertCount <= 0) return;
        santaTriBuf.clear();
        santaTriBuf.put(santaTriScratch, 0, ti);
        santaTriBuf.position(0);

        GLES20.glUseProgram(progFlat);
        GLES20.glUniform2f(uFlatOffset, 0.0f, 0.0f);
        GLES20.glEnableVertexAttribArray(aFlatPos);
        GLES20.glEnableVertexAttribArray(aFlatColor);
        santaTriBuf.position(0);
        GLES20.glVertexAttribPointer(aFlatPos, 2, GLES20.GL_FLOAT, false, 24, santaTriBuf);
        santaTriBuf.position(2);
        GLES20.glVertexAttribPointer(aFlatColor, 4, GLES20.GL_FLOAT, false, 24, santaTriBuf);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertCount);
        GLES20.glDisableVertexAttribArray(aFlatPos);
        GLES20.glDisableVertexAttribArray(aFlatColor);
    }

    private static int pushTri(float[] buf, int idx, float ox, float oy, float sx, float sy,
                               float x0, float y0, float x1, float y1, float x2, float y2,
                               float r, float g, float b, float a) {
        if (idx + 18 > buf.length) return idx;
        buf[idx++] = ox + x0 * sx; buf[idx++] = oy + y0 * sy; buf[idx++] = r; buf[idx++] = g; buf[idx++] = b; buf[idx++] = a;
        buf[idx++] = ox + x1 * sx; buf[idx++] = oy + y1 * sy; buf[idx++] = r; buf[idx++] = g; buf[idx++] = b; buf[idx++] = a;
        buf[idx++] = ox + x2 * sx; buf[idx++] = oy + y2 * sy; buf[idx++] = r; buf[idx++] = g; buf[idx++] = b; buf[idx++] = a;
        return idx;
    }

    private static int pushQuad(float[] buf, int idx, float ox, float oy, float sx, float sy,
                                float x0, float y0, float x1, float y1,
                                float r, float g, float b, float a) {
        idx = pushTri(buf, idx, ox, oy, sx, sy, x0, y0, x1, y0, x1, y1, r, g, b, a);
        idx = pushTri(buf, idx, ox, oy, sx, sy, x0, y0, x1, y1, x0, y1, r, g, b, a);
        return idx;
    }

    private static int pushEllipse(float[] buf, int idx, float ox, float oy, float sx, float sy,
                                   float cx, float cy, float rx, float ry, int segs,
                                   float r, float g, float b, float a) {
        float step = (float) ((Math.PI * 2.0) / segs);
        for (int i = 0; i < segs; i++) {
            float a0 = i * step;
            float a1 = (i + 1) * step;
            idx = pushTri(buf, idx, ox, oy, sx, sy,
                    cx, cy,
                    cx + (float) Math.cos(a0) * rx, cy + (float) Math.sin(a0) * ry,
                    cx + (float) Math.cos(a1) * rx, cy + (float) Math.sin(a1) * ry,
                    r, g, b, a);
        }
        return idx;
    }

    private static int pushThickLine(float[] buf, int idx, float ox, float oy, float sx, float sy,
                                     float x0, float y0, float x1, float y1, float halfW,
                                     float r, float g, float b, float a) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4f) return idx;
        float nx = (-dy / len) * halfW;
        float ny = (dx / len) * halfW;
        idx = pushTri(buf, idx, ox, oy, sx, sy, x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 + nx, y1 + ny, r, g, b, a);
        idx = pushTri(buf, idx, ox, oy, sx, sy, x0 - nx, y0 - ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny, r, g, b, a);
        return idx;
    }

    private static final float[] DEER_X = {34.0f, 60.0f, 86.0f};
    private static final float[][] BULB_PALETTE_CLASSIC = {
            {1.00f, 0.36f, 0.36f},
            {1.00f, 0.84f, 0.31f},
            {0.35f, 0.89f, 0.54f},
            {0.35f, 0.71f, 1.00f}
    };
    private static final float[][] BULB_PALETTE_AURORA = {
            {0.30f, 0.95f, 0.66f},
            {0.44f, 0.96f, 0.91f},
            {0.72f, 0.62f, 1.00f},
            {0.89f, 0.96f, 1.00f}
    };
    private static final float[][] BULB_PALETTE_GOLDEN = {
            {1.00f, 0.83f, 0.36f},
            {1.00f, 0.66f, 0.25f},
            {0.90f, 0.27f, 0.30f},
            {1.00f, 0.95f, 0.80f}
    };

    private static float[][] getBulbPalette(int theme) {
        if (theme == 1) return BULB_PALETTE_AURORA;
        if (theme == 2) return BULB_PALETTE_GOLDEN;
        return BULB_PALETTE_CLASSIC;
    }

    private int setQuadAttrib(int loc) {
        if (loc < 0) return -1;
        GLES20.glEnableVertexAttribArray(loc);
        quadBuf.position(0);
        GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 8, quadBuf);
        return loc;
    }

    private static int createProgram(String vsSrc, String fsSrc) {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc);
        if (vs == 0 || fs == 0) {
            if (vs != 0) GLES20.glDeleteShader(vs);
            if (fs != 0) GLES20.glDeleteShader(fs);
            return 0;
        }
        int prog = GLES20.glCreateProgram();
        if (prog == 0) {
            GLES20.glDeleteShader(vs);
            GLES20.glDeleteShader(fs);
            return 0;
        }
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        int[] linkStatus = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
        if (linkStatus[0] == 0) {
            GLES20.glDeleteProgram(prog);
            return 0;
        }
        return prog;
    }

    private static int compileShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        if (s == 0) return 0;
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] compileStatus = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, compileStatus, 0);
        if (compileStatus[0] == 0) {
            GLES20.glDeleteShader(s);
            return 0;
        }
        return s;
    }

    // ---- Shaders ----

    private static final String VS_QUAD =
            "attribute vec2 aPos;\n" +
            "varying vec2 vUv;\n" +
            "void main() {\n" +
            "  vUv = aPos * 0.5 + 0.5;\n" +
            "  gl_Position = vec4(aPos, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_SKY =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "uniform float uTime;\n" +
            "uniform float uTheme;\n" +
            "uniform vec2 uCam;\n" +
            "uniform float uAspect;\n" +
            "float hash(vec2 p) {\n" +
            "  return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);\n" +
            "}\n" +
            "void main() {\n" +
            "  vec3 topC, botC, aurA, aurB;\n" +
            "  if (uTheme > 0.5 && uTheme < 1.5) {\n" +
            "    topC = vec3(0.02, 0.08, 0.12);\n" +
            "    botC = vec3(0.06, 0.22, 0.26);\n" +
            "    aurA = vec3(0.18, 0.92, 0.68);\n" +
            "    aurB = vec3(0.55, 0.42, 0.96);\n" +
            "  } else if (uTheme >= 1.5) {\n" +
            "    topC = vec3(0.09, 0.05, 0.11);\n" +
            "    botC = vec3(0.24, 0.15, 0.18);\n" +
            "    aurA = vec3(0.95, 0.72, 0.34);\n" +
            "    aurB = vec3(0.86, 0.42, 0.38);\n" +
            "  } else {\n" +
            "    topC = vec3(0.03, 0.06, 0.16);\n" +
            "    botC = vec3(0.10, 0.20, 0.38);\n" +
            "    aurA = vec3(0.28, 0.66, 0.92);\n" +
            "    aurB = vec3(0.45, 0.85, 0.95);\n" +
            "  }\n" +
            "  vec3 col = mix(botC, topC, pow(max(vUv.y, 0.0001), 0.85));\n" +
            // Subtle aurora curtains
            "  float wx = vUv.x * 3.8 + uCam.x * 0.28 + sin(vUv.y * 5.0 + uTime * 0.35) * 0.35;\n" +
            "  float band = sin(wx + uTime * 0.22) * 0.5 + 0.5;\n" +
            "  float vertMask = smoothstep(0.32, 0.72, vUv.y) * (1.0 - smoothstep(0.82, 1.0, vUv.y));\n" +
            "  float aurStrength = (uTheme > 0.5 && uTheme < 1.5) ? 0.34 : 0.14;\n" +
            "  vec3 aurCol = mix(aurA, aurB, sin(wx * 0.7 - uTime * 0.18) * 0.5 + 0.5);\n" +
            "  col += aurCol * pow(max(band, 0.0001), 2.2) * vertMask * aurStrength;\n" +
            // Starfield with subtle parallax
            "  vec2 starUv = (vUv + uCam * 0.035) * vec2(uAspect * 28.0, 28.0);\n" +
            "  vec2 cell = floor(starUv);\n" +
            "  vec2 f = fract(starUv) - 0.5;\n" +
            "  float rnd = hash(cell);\n" +
            "  if (rnd > 0.92 && vUv.y > 0.28) {\n" +
            "    float d = length(f);\n" +
            "    float twinkle = 0.55 + 0.45 * sin(uTime * 2.4 + rnd * 40.0);\n" +
            "    float star = smoothstep(0.14, 0.0, d) * twinkle * smoothstep(0.28, 0.55, vUv.y);\n" +
            "    col += vec3(0.92, 0.96, 1.0) * star;\n" +
            "  }\n" +
            "  gl_FragColor = vec4(col, 1.0);\n" +
            "}\n";

    private static final String VS_MTN =
            "attribute vec3 aPosShade;\n" +
            "uniform vec2 uOffset;\n" +
            "varying float vShade;\n" +
            "void main() {\n" +
            "  vShade = aPosShade.z;\n" +
            "  gl_Position = vec4(aPosShade.xy + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_MTN =
            "precision mediump float;\n" +
            "varying float vShade;\n" +
            "uniform vec3 uTopColor;\n" +
            "uniform vec3 uBotColor;\n" +
            "void main() {\n" +
            "  vec3 col = mix(uBotColor, uTopColor, smoothstep(0.2, 1.0, vShade));\n" +
            "  gl_FragColor = vec4(col, 1.0);\n" +
            "}\n";

    private static final String VS_PILE =
            "attribute vec3 aPosGrad;\n" +
            "varying float vGrad;\n" +
            "varying float vX;\n" +
            "void main() {\n" +
            "  vGrad = aPosGrad.z;\n" +
            "  vX = aPosGrad.x;\n" +
            "  gl_Position = vec4(aPosGrad.xy, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_PILE =
            "precision mediump float;\n" +
            "varying float vGrad;\n" +
            "varying float vX;\n" +
            "uniform float uTheme;\n" +
            "uniform float uTime;\n" +
            "uniform float uSparkles;\n" +
            "void main() {\n" +
            "  vec3 topC, botC;\n" +
            "  if (uTheme > 0.5 && uTheme < 1.5) {\n" +
            "    topC = vec3(0.89, 1.0, 0.97);\n" +
            "    botC = vec3(0.54, 0.88, 0.86);\n" +
            "  } else if (uTheme >= 1.5) {\n" +
            "    topC = vec3(1.0, 0.99, 0.95);\n" +
            "    botC = vec3(0.95, 0.86, 0.68);\n" +
            "  } else {\n" +
            "    topC = vec3(0.98, 0.99, 1.0);\n" +
            "    botC = vec3(0.76, 0.86, 0.96);\n" +
            "  }\n" +
            "  vec3 col = mix(botC, topC, smoothstep(0.0, 0.92, vGrad));\n" +
            "  float rim = smoothstep(0.91, 1.0, vGrad);\n" +
            "  col = mix(col, vec3(1.0), rim * 0.65);\n" +
            "  if (uSparkles > 0.5 && vGrad > 0.55) {\n" +
            "    float sp = sin(vX * 48.0 + uTime * 3.1) * sin(vGrad * 26.0 - uTime * 2.2);\n" +
            "    if (sp > 0.94) col += vec3(0.28);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(col, 0.96);\n" +
            "}\n";

    private static final String VS_SNOW =
            "attribute vec3 aPosDepth;\n" +
            "attribute vec4 aProps;\n" +
            "attribute float aPhase;\n" +
            "uniform float uDpiScale;\n" +
            "uniform float uMaxPointSize;\n" +
            "varying float vInvZ;\n" +
            "varying float vAlpha;\n" +
            "varying float vSparkle;\n" +
            "varying float vCrystal;\n" +
            "varying float vPhase;\n" +
            "void main() {\n" +
            "  vInvZ = aPosDepth.z;\n" +
            "  vAlpha = aProps.y;\n" +
            "  vSparkle = aProps.z;\n" +
            "  vCrystal = aProps.w;\n" +
            "  vPhase = aPhase;\n" +
            "  gl_Position = vec4(aPosDepth.xy, 0.0, 1.0);\n" +
            "  gl_PointSize = clamp(aProps.x * vInvZ * uDpiScale, 2.5, uMaxPointSize);\n" +
            "}\n";

    private static final String FS_SNOW =
            "precision mediump float;\n" +
            "uniform float uTime;\n" +
            "uniform float uTheme;\n" +
            "uniform float uEnableSparkles;\n" +
            "varying float vInvZ;\n" +
            "varying float vAlpha;\n" +
            "varying float vSparkle;\n" +
            "varying float vCrystal;\n" +
            "varying float vPhase;\n" +
            "void main() {\n" +
            "  vec2 p = gl_PointCoord - vec2(0.5);\n" +
            "  float r = length(p) * 2.0;\n" +
            "  if (r > 1.0) discard;\n" +
            "  vec3 baseCol;\n" +
            "  if (uTheme > 0.5 && uTheme < 1.5) baseCol = vec3(0.88, 1.0, 0.97);\n" +
            "  else if (uTheme >= 1.5) baseCol = vec3(1.0, 0.98, 0.92);\n" +
            "  else baseCol = vec3(0.96, 0.98, 1.0);\n" +
            "  float shapeAlpha = 0.0;\n" +
            "  if (vCrystal > 0.5) {\n" +
            "    float ang = atan(p.y, p.x + 0.0001) + vPhase + uTime * 0.45;\n" +
            "    float arms = abs(cos(ang * 3.0));\n" +
            "    float star = smoothstep(0.55, 0.92, arms) * (1.0 - smoothstep(0.25, 1.0, r));\n" +
            "    float core = 1.0 - smoothstep(0.0, 0.35, r);\n" +
            "    shapeAlpha = clamp(star + core * 0.9, 0.0, 1.0);\n" +
            "  } else if (vInvZ > 1.25) {\n" +
            // Soft foreground 3D bokeh
            "    shapeAlpha = smoothstep(1.0, 0.18, r) * 0.72;\n" +
            "  } else {\n" +
            "    shapeAlpha = smoothstep(1.0, 0.25, r);\n" +
            "  }\n" +
            "  if (uEnableSparkles > 0.5 && vSparkle > 0.72) {\n" +
            "    float glint = 0.5 + 0.5 * sin(uTime * 5.8 + vPhase * 3.0);\n" +
            "    if (glint > 0.65) {\n" +
            "      float glintCross = max(smoothstep(0.14, 0.0, abs(p.x)) * (1.0 - r),\n" +
            "                        smoothstep(0.14, 0.0, abs(p.y)) * (1.0 - r));\n" +
            "      baseCol = mix(baseCol, vec3(1.0), glintCross * 0.8);\n" +
            "      shapeAlpha = max(shapeAlpha, glintCross * glint);\n" +
            "    }\n" +
            "  }\n" +
            "  gl_FragColor = vec4(baseCol, shapeAlpha * vAlpha);\n" +
            "}\n";

    private static final String VS_FLAT =
            "attribute vec2 aPos;\n" +
            "attribute vec4 aColor;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform float uPointSize;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  vColor = aColor;\n" +
            "  gl_Position = vec4(aPos + uOffset, 0.0, 1.0);\n" +
            "  gl_PointSize = uPointSize;\n" +
            "}\n";

    private static final String FS_FLAT =
            "precision mediump float;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  gl_FragColor = vColor;\n" +
            "}\n";

    private static final String FS_BULB =
            "precision mediump float;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  vec2 p = gl_PointCoord - vec2(0.5);\n" +
            "  float r = length(p) * 2.0;\n" +
            "  if (r > 1.0) discard;\n" +
            "  float halo = smoothstep(1.0, 0.15, r) * 0.55;\n" +
            "  float core = smoothstep(0.52, 0.12, r);\n" +
            "  vec3 col = mix(vColor.rgb, vec3(1.0), core * 0.45);\n" +
            "  float a = clamp(halo + core, 0.0, 1.0) * vColor.a;\n" +
            "  gl_FragColor = vec4(col, a);\n" +
            "}\n";

    private static final String FS_FROST =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "uniform float uFrostIntensity;\n" +
            "uniform float uTheme;\n" +
            "uniform float uAspect;\n" +
            "void main() {\n" +
            "  vec2 c0 = vec2(vUv.x * uAspect, vUv.y);\n" +
            "  vec2 c1 = vec2((1.0 - vUv.x) * uAspect, vUv.y);\n" +
            "  vec2 c2 = vec2(vUv.x * uAspect, 1.0 - vUv.y);\n" +
            "  vec2 c3 = vec2((1.0 - vUv.x) * uAspect, 1.0 - vUv.y);\n" +
            "  float d0 = length(c0); float d1 = length(c1);\n" +
            "  float d2 = length(c2); float d3 = length(c3);\n" +
            "  float d = min(min(d0, d1), min(d2, d3));\n" +
            "  vec2 nearC = (d == d0) ? c0 : ((d == d1) ? c1 : ((d == d2) ? c2 : c3));\n" +
            "  float reach = mix(0.18, 0.36, uFrostIntensity);\n" +
            "  float radial = clamp(1.0 - d / reach, 0.0, 1.0);\n" +
            "  float ang = atan(nearC.y, nearC.x + 0.0001);\n" +
            // Multi-octave icy fern crystalline veins
            "  float veins = 0.5 + 0.5 * sin(ang * 18.0 + sin(d * 55.0) * 1.4);\n" +
            "  float micro = 0.5 + 0.5 * cos(ang * 42.0 - d * 90.0);\n" +
            "  float edgeRim = smoothstep(0.06, 0.0, min(min(vUv.x, 1.0 - vUv.x), min(vUv.y, 1.0 - vUv.y))) * 0.42;\n" +
            "  float radPow = (radial > 0.0001) ? pow(radial, 1.35) : 0.0;\n" +
            "  float pattern = radPow * (0.45 + 0.40 * veins + 0.25 * micro) + edgeRim * (0.4 + 0.6 * radial);\n" +
            "  float alpha = clamp(pattern * uFrostIntensity * 0.92, 0.0, 0.88);\n" +
            "  if (alpha < 0.005) discard;\n" +
            "  vec3 frostCol;\n" +
            "  if (uTheme > 0.5 && uTheme < 1.5) frostCol = mix(vec3(0.56, 0.92, 0.88), vec3(0.88, 1.0, 0.98), radial);\n" +
            "  else if (uTheme >= 1.5) frostCol = mix(vec3(0.96, 0.88, 0.70), vec3(1.0, 0.99, 0.94), radial);\n" +
            "  else frostCol = mix(vec3(0.72, 0.88, 1.0), vec3(0.95, 0.98, 1.0), radial);\n" +
            "  gl_FragColor = vec4(frostCol, alpha);\n" +
            "}\n";
}
