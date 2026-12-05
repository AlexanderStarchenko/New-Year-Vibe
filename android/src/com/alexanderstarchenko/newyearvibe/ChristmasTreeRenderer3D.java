package com.alexanderstarchenko.newyearvibe;

import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

public final class ChristmasTreeRenderer3D {
    // 1:1 aspect projection parameters computed per frame
    private float scaleX = 1.0f;
    private float scaleY = 1.0f;
    private static final float BASE_OFFSET_Y = -0.05f;

    // Shader programs & cached attribute/uniform locations
    private int progClearing = 0;
    private int aClearPos = -1, uClearScale = -1, uClearOffset = -1, uClearCam = -1, uClearTime = -1, uClearTheme = -1;

    private int progTreeFlat = 0;
    private int aFlatPosDepth = -1, aFlatColor = -1, uFlatScale = -1, uFlatOffset = -1, uFlatCam = -1;

    private int progTree = 0;
    private int aTreePosDepthShade = -1, aTreeFrondData = -1;
    private int uTreeScale = -1, uTreeOffset = -1, uTreeCam = -1, uTreeTime = -1, uTreeTheme = -1, uTreeSparkles = -1;

    private int progTinsel = 0;
    private int aTinselPosDepth = -1, aTinselUvNorm = -1;
    private int uTinselScale = -1, uTinselOffset = -1, uTinselCam = -1, uTinselTime = -1, uTinselTheme = -1;

    private int progTreeBulb = 0;
    private int aBulbPosDepth = -1, aBulbColor = -1;
    private int uBulbScale = -1, uBulbOffset = -1, uBulbCam = -1, uBulbPointSize = -1;

    private int progOrnament = 0;
    private int aOrnPosDepth = -1, aOrnUvSeed = -1, aOrnColor = -1;
    private int uOrnScale = -1, uOrnOffset = -1, uOrnCam = -1, uOrnTime = -1;

    private int progStar = 0;
    private int aStarPosUv = -1;
    private int uStarScale = -1, uStarOffset = -1, uStarCam = -1, uStarTime = -1, uStarDepth = -1;

    private int progBunny = 0;
    private int aBunnyPosUv = -1, aBunnyInfo = -1;
    private int uBunnyScale = -1, uBunnyOffset = -1, uBunnyCam = -1, uBunnyTime = -1, uBunnyTheme = -1;

    // Static and scratch buffers (zero per-frame heap allocations)
    private final FloatBuffer clearQuadBuf;
    private final FloatBuffer treeBuf;
    private int treeVerts = 0;

    private final FloatBuffer tinselBuf;
    private int tinselVerts = 0;

    private final FloatBuffer trunkGiftTriBuf;
    private int trunkGiftTriVerts = 0;

    private final FloatBuffer garlandWireBuf;
    private int garlandWireVerts = 0;

    private static final int MAX_TREE_BULBS = 64;
    private final FloatBuffer treeBulbBuf;
    private final float[] treeBulbScratch = new float[MAX_TREE_BULBS * 7];
    private final BulbSpec[] bulbSpecs = new BulbSpec[MAX_TREE_BULBS];
    private int bulbSpecCount = 0;

    private final FloatBuffer ornamentBuf;
    private int ornamentVerts = 0;

    private final FloatBuffer starBuf;

    private final FloatBuffer bunnyBuf;
    private final float[] bunnyScratch = new float[12 * 7]; // 2 quads * 6 verts * 7 floats

    private static final class BulbSpec {
        float x, y, depth, phase;
    }

    public ChristmasTreeRenderer3D() {
        clearQuadBuf = allocFloatBuffer(4 * 2);
        clearQuadBuf.put(new float[]{
                -1.0f, -1.0f,
                 1.0f, -1.0f,
                -1.0f,  0.05f,
                 1.0f,  0.05f
        });
        clearQuadBuf.position(0);

        treeBuf = allocFloatBuffer(2600 * 7);
        buildTreeMesh();

        tinselBuf = allocFloatBuffer(600 * 6);
        buildTinselMesh();

        trunkGiftTriBuf = allocFloatBuffer(900 * 7);
        buildTrunkAndGifts();

        garlandWireBuf = allocFloatBuffer(320 * 7);
        buildTreeGarlandWire();

        treeBulbBuf = allocFloatBuffer(MAX_TREE_BULBS * 7);
        ornamentBuf = allocFloatBuffer(32 * 6 * 9);
        buildOrnaments();

        starBuf = allocFloatBuffer(6 * 4);
        buildStarMesh();

        bunnyBuf = allocFloatBuffer(12 * 7);
    }

    private static FloatBuffer allocFloatBuffer(int floatCount) {
        return ByteBuffer.allocateDirect(floatCount * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
    }

    private void updateProjection(float aspect) {
        float safeAspect = Math.max(0.38f, aspect);
        float sceneScale = Math.min(1.0f, safeAspect / 0.52f);
        scaleX = sceneScale / safeAspect;
        scaleY = sceneScale;
    }

    private void buildTreeMesh() {
        final float[] scratch = new float[2600 * 7];
        int vi = 0;
        final int tiers = 8;

        for (int t = 0; t < tiers; t++) {
            float frac = t / (float) (tiers - 1);
            float botY = -0.56f + t * 0.137f;
            float tierH = 0.40f - frac * 0.20f;
            float topY = botY + tierH;
            float halfW = 0.43f * (1.0f - 0.79f * frac);

            // 1. Dark under-tier self-shadow skirt for volumetric overhang depth
            int shadowSegs = 12;
            float sTopY = topY - 0.02f;
            float sBotY = botY - 0.028f;
            float sHalfW = halfW * 1.02f;
            for (int i = 0; i < shadowSegs; i++) {
                float u0 = -1.0f + 2.0f * (i / (float) shadowSegs);
                float u1 = -1.0f + 2.0f * ((i + 1) / (float) shadowSegs);
                float x0 = u0 * sHalfW;
                float x1 = u1 * sHalfW;
                float d0 = sBotY - 0.025f * (1.0f - u0 * u0);
                float d1 = sBotY - 0.025f * (1.0f - u1 * u1);
                float depth0 = 0.24f + 0.04f * (1.0f - Math.abs(u0));
                float depth1 = 0.24f + 0.04f * (1.0f - Math.abs(u1));
                float shade = 0.24f;
                vi = pushTreeVert(scratch, vi, 0.0f, sTopY, 0.26f, shade, 0.0f, 0.0f, 0.0f);
                vi = pushTreeVert(scratch, vi, x0, d0, depth0, shade, -0.7f, 1.0f, clampF(u0, -0.95f, 0.95f));
                vi = pushTreeVert(scratch, vi, x1, d1, depth1, shade, 0.7f, 1.0f, clampF(u1, -0.95f, 0.95f));
            }

            // 2. Sculpted overlapping scalloped pine boughs across the tier
            int fronds = (t <= 2) ? 9 : (t <= 5 ? 8 : 7);
            for (int f = 0; f < fronds; f++) {
                float c = (fronds == 1) ? 0.0f : (-1.0f + 2.0f * (f / (float) (fronds - 1)));
                float archDrop = 0.048f * (1.0f - c * c);
                float layerDepth = 0.26f + 0.16f * (1.0f - c * c) + ((f & 1) == 0 ? 0.012f : 0.0f);

                // Overlap slightly over neighbors; center frond slightly closer & fuller
                float frondHalfSpan = (halfW / fronds) * 1.48f;
                float apexX = c * halfW * 0.16f;
                float apexY = topY + 0.015f * (1.0f - c * c);
                float midBaseX = c * (halfW - frondHalfSpan * 0.45f);
                float botBaseY = botY - archDrop + (float) Math.sin(t * 2.1 + f * 1.3) * 0.010f;
                float shadeBias = 0.84f + 0.16f * (1.0f - c * c) - ((f & 1) == 1 ? 0.06f : 0.0f);

                final int segs = 5;
                for (int s = 0; s < segs; s++) {
                    float f0 = s / (float) segs;
                    float f1 = (s + 1) / (float) segs;
                    float u0 = -1.0f + 2.0f * f0;
                    float u1 = -1.0f + 2.0f * f1;
                    float bx0 = midBaseX + u0 * frondHalfSpan;
                    float bx1 = midBaseX + u1 * frondHalfSpan;
                    float scallop0 = 0.028f * (1.0f - u0 * u0);
                    float scallop1 = 0.028f * (1.0f - u1 * u1);
                    float by0 = botBaseY - scallop0;
                    float by1 = botBaseY - scallop1;
                    float nx0 = clampF(bx0 / Math.max(0.05f, halfW), -0.95f, 0.95f);
                    float nx1 = clampF(bx1 / Math.max(0.05f, halfW), -0.95f, 0.95f);
                    float nxTop = clampF(c * 0.45f, -0.95f, 0.95f);

                    vi = pushTreeVert(scratch, vi, apexX, apexY, layerDepth - 0.01f, shadeBias, 0.0f, 0.0f, nxTop);
                    vi = pushTreeVert(scratch, vi, bx0, by0, layerDepth, shadeBias, u0, 1.0f, nx0);
                    vi = pushTreeVert(scratch, vi, bx1, by1, layerDepth, shadeBias, u1, 1.0f, nx1);
                }
            }
        }

        treeVerts = vi / 7;
        treeBuf.clear();
        treeBuf.put(scratch, 0, vi);
        treeBuf.position(0);
    }

    private static int pushTreeVert(float[] buf, int idx, float x, float y, float depth, float shade,
                                    float u, float v, float nx) {
        if (idx + 7 > buf.length) return idx;
        buf[idx++] = x;
        buf[idx++] = y;
        buf[idx++] = depth;
        buf[idx++] = shade;
        buf[idx++] = u;
        buf[idx++] = v;
        buf[idx++] = nx;
        return idx;
    }

    private static float treeConeHalfWidthAt(float wy) {
        // wy in [-0.56 .. +0.60]
        float t = clampF((wy - (-0.56f)) / 1.16f, 0.0f, 1.0f);
        return Math.max(0.035f, 0.415f * (1.0f - 0.83f * t));
    }

    private void buildTinselMesh() {
        // 4 delicate fluffy sparse tinsel ribbons draped across the tree
        final float[][] ribbons = {
                {-0.33f, -0.35f,  0.35f, -0.45f, 0.036f},
                { 0.30f, -0.14f, -0.29f, -0.24f, 0.030f},
                {-0.23f,  0.08f,  0.22f, -0.02f, 0.026f},
                { 0.15f,  0.29f, -0.15f,  0.19f, 0.020f}
        };
        final int segs = 20;
        final float halfThick = 0.0125f;
        float[] scratch = new float[600 * 6];
        int vi = 0;

        for (int r = 0; r < ribbons.length; r++) {
            float x0 = ribbons[r][0];
            float y0 = ribbons[r][1];
            float x1 = ribbons[r][2];
            float y1 = ribbons[r][3];
            float sag = ribbons[r][4];

            for (int i = 0; i < segs; i++) {
                float t0 = i / (float) segs;
                float t1 = (i + 1) / (float) segs;

                float px0 = x0 + (x1 - x0) * t0;
                float py0 = y0 + (y1 - y0) * t0 - sag * 4.0f * t0 * (1.0f - t0);
                float px1 = x0 + (x1 - x0) * t1;
                float py1 = y0 + (y1 - y0) * t1 - sag * 4.0f * t1 * (1.0f - t1);

                float tx = px1 - px0;
                float ty = py1 - py0;
                float len = Math.max(1e-4f, (float) Math.sqrt(tx * tx + ty * ty));
                float nx = -ty / len;
                float ny = tx / len;

                float hw0 = treeConeHalfWidthAt(py0);
                float hw1 = treeConeHalfWidthAt(py1);
                float arch0 = clampF(1.0f - (px0 / hw0) * (px0 / hw0), 0.0f, 1.0f);
                float arch1 = clampF(1.0f - (px1 / hw1) * (px1 / hw1), 0.0f, 1.0f);
                float depth0 = 0.34f + 0.14f * arch0;
                float depth1 = 0.34f + 0.14f * arch1;
                float u0 = t0 + r * 0.37f;
                float u1 = t1 + r * 0.37f;

                vi = pushTinselVert(scratch, vi, px0 + nx * halfThick, py0 + ny * halfThick, depth0, -1.0f, u0, px0 / hw0);
                vi = pushTinselVert(scratch, vi, px0 - nx * halfThick, py0 - ny * halfThick, depth0,  1.0f, u0, px0 / hw0);
                vi = pushTinselVert(scratch, vi, px1 + nx * halfThick, py1 + ny * halfThick, depth1, -1.0f, u1, px1 / hw1);

                vi = pushTinselVert(scratch, vi, px0 - nx * halfThick, py0 - ny * halfThick, depth0,  1.0f, u0, px0 / hw0);
                vi = pushTinselVert(scratch, vi, px1 - nx * halfThick, py1 - ny * halfThick, depth1,  1.0f, u1, px1 / hw1);
                vi = pushTinselVert(scratch, vi, px1 + nx * halfThick, py1 + ny * halfThick, depth1, -1.0f, u1, px1 / hw1);
            }
        }

        tinselVerts = vi / 6;
        tinselBuf.clear();
        tinselBuf.put(scratch, 0, vi);
        tinselBuf.position(0);
    }

    private static int pushTinselVert(float[] buf, int idx, float x, float y, float depth,
                                      float acrossU, float alongV, float nx) {
        if (idx + 6 > buf.length) return idx;
        buf[idx++] = x;
        buf[idx++] = y;
        buf[idx++] = depth;
        buf[idx++] = acrossU;
        buf[idx++] = alongV;
        buf[idx++] = clampF(nx, -0.95f, 0.95f);
        return idx;
    }

    private void buildTrunkAndGifts() {
        float[] scratch = new float[900 * 7];
        int vi = 0;

        // 1. 3D Shaded tree trunk from y=-0.67 to y=-0.42
        int trunkCols = 6;
        float depthTrunk = 0.28f;
        for (int c = 0; c < trunkCols; c++) {
            float u0 = -1.0f + 2.0f * (c / (float) trunkCols);
            float u1 = -1.0f + 2.0f * ((c + 1) / (float) trunkCols);
            float xB0 = u0 * 0.062f;
            float xB1 = u1 * 0.062f;
            float xT0 = u0 * 0.048f;
            float xT1 = u1 * 0.048f;
            float shade0 = 0.55f + 0.45f * (1.0f - Math.abs(u0 * 0.85f + 0.15f));
            float shade1 = 0.55f + 0.45f * (1.0f - Math.abs(u1 * 0.85f + 0.15f));
            float r0 = 0.28f * shade0, g0 = 0.17f * shade0, b0 = 0.10f * shade0;
            float r1 = 0.28f * shade1, g1 = 0.17f * shade1, b1 = 0.10f * shade1;

            vi = pushFlatVert(scratch, vi, xB0, -0.67f, depthTrunk, r0, g0, b0, 1.0f);
            vi = pushFlatVert(scratch, vi, xB1, -0.67f, depthTrunk, r1, g1, b1, 1.0f);
            vi = pushFlatVert(scratch, vi, xT1, -0.42f, depthTrunk, r1 * 0.48f, g1 * 0.48f, b1 * 0.48f, 1.0f);

            vi = pushFlatVert(scratch, vi, xB0, -0.67f, depthTrunk, r0, g0, b0, 1.0f);
            vi = pushFlatVert(scratch, vi, xT1, -0.42f, depthTrunk, r1 * 0.48f, g1 * 0.48f, b1 * 0.48f, 1.0f);
            vi = pushFlatVert(scratch, vi, xT0, -0.42f, depthTrunk, r0 * 0.48f, g0 * 0.48f, b0 * 0.48f, 1.0f);
        }

        // 2. Six 3D perspective gift boxes arranged neatly around tree base (back row -> front row)
        // params: baseX, baseY, wFront, hFront, sideDX, sideDY, depth, boxRGB(3), ribbonRGB(3)
        final float[][] boxes = {
                // Back-left royal blue + silver
                {-0.18f, -0.68f, 0.115f, 0.095f, -0.036f, 0.024f, 0.36f, 0.15f, 0.36f, 0.78f,  0.88f, 0.92f, 0.98f},
                // Back-right emerald green + gold
                { 0.19f, -0.68f, 0.112f, 0.092f,  0.038f, 0.024f, 0.36f, 0.12f, 0.56f, 0.32f,  0.96f, 0.80f, 0.28f},
                // Mid-left crimson red + gold
                {-0.26f, -0.74f, 0.122f, 0.096f, -0.040f, 0.026f, 0.41f, 0.78f, 0.14f, 0.19f,  0.98f, 0.82f, 0.30f},
                // Mid-right plum violet + gold
                { 0.26f, -0.74f, 0.112f, 0.086f,  0.038f, 0.024f, 0.41f, 0.52f, 0.20f, 0.62f,  0.96f, 0.82f, 0.36f},
                // Front-center-left warm gold + crimson
                {-0.09f, -0.78f, 0.128f, 0.088f,  0.036f, 0.022f, 0.47f, 0.88f, 0.66f, 0.20f,  0.82f, 0.14f, 0.20f},
                // Front-center-right crisp cream + scarlet
                { 0.09f, -0.77f, 0.118f, 0.080f, -0.034f, 0.022f, 0.47f, 0.92f, 0.90f, 0.86f,  0.86f, 0.16f, 0.20f}
        };

        for (float[] b : boxes) {
            vi = addGiftBox3D(scratch, vi,
                    b[0], b[1], b[2], b[3], b[4], b[5], b[6],
                    b[7], b[8], b[9], b[10], b[11], b[12]);
        }

        trunkGiftTriVerts = vi / 7;
        trunkGiftTriBuf.clear();
        trunkGiftTriBuf.put(scratch, 0, vi);
        trunkGiftTriBuf.position(0);
    }

    private static int addGiftBox3D(float[] buf, int vi,
                                    float cx, float baseY, float wFront, float hFront,
                                    float sideDX, float sideDY, float depth,
                                    float br, float bg, float bb,
                                    float rr, float rg, float rb) {
        float xL = cx - wFront * 0.5f;
        float xR = cx + wFront * 0.5f;
        float yT = baseY + hFront;

        // Ground shadow strip
        vi = pushFlatQuad(buf, vi, xL - 0.012f, baseY - 0.014f, xR + 0.012f, baseY + 0.004f, depth,
                0.02f, 0.04f, 0.10f, 0.35f);

        // Front box face (lit)
        vi = pushFlatQuad(buf, vi, xL, baseY, xR, yT, depth, br, bg, bb, 1.0f);

        // Side 3D perspective face (darker shaded)
        float sx0 = (sideDX >= 0.0f) ? xR : xL;
        float sx1 = sx0 + sideDX;
        float sbY = baseY + sideDY;
        float stY = yT + sideDY;
        float sR = br * 0.68f, sG = bg * 0.68f, sB = bb * 0.68f;
        vi = pushFlatTri(buf, vi, sx0, baseY, sx1, sbY, sx1, stY, depth, sR, sG, sB, 1.0f);
        vi = pushFlatTri(buf, vi, sx0, baseY, sx1, stY, sx0, yT, depth, sR, sG, sB, 1.0f);

        // Top slanted face
        float topL_x = (sideDX >= 0.0f) ? xL + sideDX : sx1;
        float topR_x = (sideDX >= 0.0f) ? sx1 : xR + sideDX;
        float tR = Math.min(1.0f, br * 1.15f + 0.06f);
        float tG = Math.min(1.0f, bg * 1.15f + 0.06f);
        float tB = Math.min(1.0f, bb * 1.15f + 0.06f);
        vi = pushFlatTri(buf, vi, xL, yT, xR, yT, topR_x, stY, depth, tR, tG, tB, 1.0f);
        vi = pushFlatTri(buf, vi, xL, yT, topR_x, stY, topL_x, stY, depth, tR, tG, tB, 1.0f);

        // Vertical front satin ribbon + shadow under lid
        float ribHalfW = wFront * 0.10f;
        vi = pushFlatQuad(buf, vi, cx - ribHalfW, baseY, cx + ribHalfW, yT, depth, rr, rg, rb, 1.0f);

        // Horizontal ribbon across front & side
        float midY = baseY + hFront * 0.44f;
        float ribHalfH = hFront * 0.09f;
        vi = pushFlatQuad(buf, vi, xL, midY - ribHalfH, xR, midY + ribHalfH, depth, rr, rg, rb, 1.0f);
        vi = pushFlatTri(buf, vi, sx0, midY - ribHalfH, sx1, midY + sideDY - ribHalfH, sx1, midY + sideDY + ribHalfH, depth,
                rr * 0.72f, rg * 0.72f, rb * 0.72f, 1.0f);
        vi = pushFlatTri(buf, vi, sx0, midY - ribHalfH, sx1, midY + sideDY + ribHalfH, sx0, midY + ribHalfH, depth,
                rr * 0.72f, rg * 0.72f, rb * 0.72f, 1.0f);

        // Lid overhang shadow
        float lidH = hFront * 0.22f;
        float lidY0 = yT - lidH;
        vi = pushFlatQuad(buf, vi, xL - 0.004f, lidY0 - 0.005f, xR + 0.004f, lidY0, depth,
                br * 0.42f, bg * 0.42f, bb * 0.42f, 0.8f);
        // Lid front
        vi = pushFlatQuad(buf, vi, xL - 0.004f, lidY0, xR + 0.004f, yT + 0.002f, depth,
                Math.min(1.0f, br * 1.06f), Math.min(1.0f, bg * 1.06f), Math.min(1.0f, bb * 1.06f), 1.0f);
        vi = pushFlatQuad(buf, vi, cx - ribHalfW, lidY0, cx + ribHalfW, yT + 0.002f, depth, rr, rg, rb, 1.0f);

        // Ribbon along top lid face
        float topRibX = cx + sideDX * 0.5f;
        float topMidY = yT + sideDY * 0.5f;
        vi = pushFlatTri(buf, vi, cx - ribHalfW, yT, cx + ribHalfW, yT, cx + sideDX + ribHalfW, stY, depth,
                Math.min(1.0f, rr * 1.08f), Math.min(1.0f, rg * 1.08f), Math.min(1.0f, rb * 1.08f), 1.0f);
        vi = pushFlatTri(buf, vi, cx - ribHalfW, yT, cx + sideDX + ribHalfW, stY, cx + sideDX - ribHalfW, stY, depth,
                Math.min(1.0f, rr * 1.08f), Math.min(1.0f, rg * 1.08f), Math.min(1.0f, rb * 1.08f), 1.0f);

        // Double-loop bow + knot on lid top
        float bowX = topRibX;
        float bowY = topMidY + 0.003f;
        float bw = wFront * 0.21f;
        float bh = hFront * 0.21f;
        vi = pushFlatTri(buf, vi, bowX, bowY, bowX - bw, bowY + bh * 0.3f, bowX - bw * 0.6f, bowY + bh, depth, rr, rg, rb, 1.0f);
        vi = pushFlatTri(buf, vi, bowX, bowY, bowX + bw * 0.6f, bowY + bh, bowX + bw, bowY + bh * 0.3f, depth, rr, rg, rb, 1.0f);
        vi = pushFlatQuad(buf, vi, bowX - 0.009f, bowY - 0.004f, bowX + 0.009f, bowY + 0.011f, depth,
                Math.min(1.0f, rr + 0.1f), Math.min(1.0f, rg + 0.1f), Math.min(1.0f, rb + 0.1f), 1.0f);

        return vi;
    }

    private static int pushFlatVert(float[] buf, int idx, float x, float y, float depth,
                                    float r, float g, float b, float a) {
        if (idx + 7 > buf.length) return idx;
        buf[idx++] = x;
        buf[idx++] = y;
        buf[idx++] = depth;
        buf[idx++] = r;
        buf[idx++] = g;
        buf[idx++] = b;
        buf[idx++] = a;
        return idx;
    }

    private static int pushFlatTri(float[] buf, int idx, float x0, float y0, float x1, float y1,
                                   float x2, float y2, float depth, float r, float g, float b, float a) {
        idx = pushFlatVert(buf, idx, x0, y0, depth, r, g, b, a);
        idx = pushFlatVert(buf, idx, x1, y1, depth, r, g, b, a);
        idx = pushFlatVert(buf, idx, x2, y2, depth, r, g, b, a);
        return idx;
    }

    private static int pushFlatQuad(float[] buf, int idx, float x0, float y0, float x1, float y1,
                                    float depth, float r, float g, float b, float a) {
        idx = pushFlatTri(buf, idx, x0, y0, x1, y0, x1, y1, depth, r, g, b, a);
        idx = pushFlatTri(buf, idx, x0, y0, x1, y1, x0, y1, depth, r, g, b, a);
        return idx;
    }

    private void buildTreeGarlandWire() {
        // 5 catenary fairy-light strands across the tree + 54 bulb anchors
        final float[][] strands = {
                {-0.36f, -0.37f,  0.37f, -0.49f, 0.044f, 15},
                {-0.31f, -0.17f,  0.30f, -0.29f, 0.040f, 13},
                {-0.25f,  0.03f,  0.24f, -0.09f, 0.034f, 11},
                {-0.18f,  0.23f,  0.17f,  0.12f, 0.028f,  9},
                {-0.11f,  0.42f,  0.10f,  0.33f, 0.020f,  6}
        };
        float[] wire = new float[320 * 7];
        int wi = 0;
        bulbSpecCount = 0;

        for (int s = 0; s < strands.length; s++) {
            float x0 = strands[s][0];
            float y0 = strands[s][1];
            float x1 = strands[s][2];
            float y1 = strands[s][3];
            float sag = strands[s][4];
            int bulbs = (int) strands[s][5];

            int segs = 22;
            for (int i = 0; i < segs; i++) {
                float t0 = i / (float) segs;
                float t1 = (i + 1) / (float) segs;
                float px0 = x0 + (x1 - x0) * t0;
                float py0 = y0 + (y1 - y0) * t0 - sag * 4.0f * t0 * (1.0f - t0);
                float px1 = x0 + (x1 - x0) * t1;
                float py1 = y0 + (y1 - y0) * t1 - sag * 4.0f * t1 * (1.0f - t1);

                float hw0 = treeConeHalfWidthAt(py0);
                float hw1 = treeConeHalfWidthAt(py1);
                float d0 = 0.34f + 0.14f * clampF(1.0f - (px0 / hw0) * (px0 / hw0), 0.0f, 1.0f);
                float d1 = 0.34f + 0.14f * clampF(1.0f - (px1 / hw1) * (px1 / hw1), 0.0f, 1.0f);

                wi = pushFlatVert(wire, wi, px0, py0, d0, 0.08f, 0.24f, 0.14f, 0.85f);
                wi = pushFlatVert(wire, wi, px1, py1, d1, 0.08f, 0.24f, 0.14f, 0.85f);
            }

            for (int b = 0; b < bulbs && bulbSpecCount < MAX_TREE_BULBS; b++) {
                float t = (b + 0.5f) / (float) bulbs;
                float bx = x0 + (x1 - x0) * t;
                float by = y0 + (y1 - y0) * t - sag * 4.0f * t * (1.0f - t);
                float hw = treeConeHalfWidthAt(by);
                float bd = 0.34f + 0.14f * clampF(1.0f - (bx / hw) * (bx / hw), 0.0f, 1.0f);
                BulbSpec spec = new BulbSpec();
                spec.x = bx;
                spec.y = by;
                spec.depth = bd;
                spec.phase = s * 1.4f + b * 0.72f;
                bulbSpecs[bulbSpecCount++] = spec;
            }
        }

        garlandWireVerts = wi / 7;
        garlandWireBuf.clear();
        garlandWireBuf.put(wire, 0, wi);
        garlandWireBuf.position(0);
    }

    private void buildOrnaments() {
        // 28 3D glass baubles placed across tiers 0..7
        // x, y, radius, paletteIndex, styleSeed
        final float[][] items = {
                // Tier 0-1 (bottom)
                {-0.33f, -0.45f, 0.032f, 0, 1.0f},
                {-0.18f, -0.48f, 0.035f, 1, 2.0f},
                {-0.02f, -0.43f, 0.034f, 2, 1.0f},
                { 0.14f, -0.49f, 0.036f, 3, 2.0f},
                { 0.30f, -0.44f, 0.031f, 4, 1.0f},
                // Tier 2
                {-0.27f, -0.32f, 0.030f, 5, 2.0f},
                {-0.11f, -0.30f, 0.033f, 0, 1.0f},
                { 0.06f, -0.34f, 0.032f, 6, 2.0f},
                { 0.24f, -0.30f, 0.030f, 1, 1.0f},
                // Tier 3
                {-0.24f, -0.15f, 0.029f, 2, 1.0f},
                {-0.06f, -0.19f, 0.032f, 4, 2.0f},
                { 0.11f, -0.16f, 0.030f, 0, 1.0f},
                { 0.23f, -0.19f, 0.027f, 5, 2.0f},
                // Tier 4
                {-0.19f, -0.01f, 0.028f, 1, 2.0f},
                {-0.01f,  0.02f, 0.030f, 3, 1.0f},
                { 0.15f, -0.02f, 0.028f, 6, 2.0f},
                // Tier 5
                {-0.15f,  0.14f, 0.026f, 0, 1.0f},
                { 0.02f,  0.11f, 0.028f, 1, 2.0f},
                { 0.14f,  0.15f, 0.025f, 2, 1.0f},
                // Tier 6
                {-0.10f,  0.28f, 0.024f, 4, 2.0f},
                { 0.04f,  0.26f, 0.025f, 5, 1.0f},
                { 0.11f,  0.30f, 0.023f, 0, 2.0f},
                // Tier 7 (upper)
                {-0.05f,  0.40f, 0.022f, 1, 1.0f},
                { 0.06f,  0.41f, 0.022f, 3, 2.0f},
                { 0.00f,  0.50f, 0.022f, 6, 1.0f},
                // Extra balanced fillers
                {-0.22f, -0.39f, 0.028f, 6, 2.0f},
                { 0.20f, -0.38f, 0.027f, 2, 1.0f},
                {-0.08f,  0.07f, 0.026f, 5, 1.0f}
        };

        final float[][] colors = {
                {0.92f, 0.16f, 0.22f}, // 0 ruby crimson
                {0.98f, 0.78f, 0.24f}, // 1 warm gold
                {0.20f, 0.56f, 0.96f}, // 2 royal blue
                {0.18f, 0.80f, 0.48f}, // 3 emerald
                {0.88f, 0.26f, 0.62f}, // 4 magenta rose
                {0.88f, 0.94f, 1.00f}, // 5 silver pearl
                {0.96f, 0.48f, 0.18f}  // 6 copper amber
        };

        float[] scratch = new float[32 * 6 * 9];
        int vi = 0;

        for (float[] it : items) {
            float cx = it[0];
            float cy = it[1];
            float rad = it[2];
            int pal = (int) it[3];
            float seed = it[4];
            float[] c = colors[pal % colors.length];
            float hw = treeConeHalfWidthAt(cy);
            float arch = clampF(1.0f - (cx / hw) * (cx / hw), 0.0f, 1.0f);
            float depth = 0.35f + 0.14f * arch;

            // Quad spanning [-1.2 .. 1.2] in X, [-1.2 .. 1.35] in Y so hanger cap fits
            float qL = cx - rad * 1.2f;
            float qR = cx + rad * 1.2f;
            float qB = cy - rad * 1.2f;
            float qT = cy + rad * 1.35f;

            vi = pushOrnVert(scratch, vi, qL, qB, depth, -1.2f, -1.2f, seed, c[0], c[1], c[2]);
            vi = pushOrnVert(scratch, vi, qR, qB, depth,  1.2f, -1.2f, seed, c[0], c[1], c[2]);
            vi = pushOrnVert(scratch, vi, qR, qT, depth,  1.2f,  1.35f, seed, c[0], c[1], c[2]);

            vi = pushOrnVert(scratch, vi, qL, qB, depth, -1.2f, -1.2f, seed, c[0], c[1], c[2]);
            vi = pushOrnVert(scratch, vi, qR, qT, depth,  1.2f,  1.35f, seed, c[0], c[1], c[2]);
            vi = pushOrnVert(scratch, vi, qL, qT, depth, -1.2f,  1.35f, seed, c[0], c[1], c[2]);
        }

        ornamentVerts = vi / 9;
        ornamentBuf.clear();
        ornamentBuf.put(scratch, 0, vi);
        ornamentBuf.position(0);
    }

    private static int pushOrnVert(float[] buf, int idx, float x, float y, float depth,
                                   float u, float v, float seed, float r, float g, float b) {
        if (idx + 9 > buf.length) return idx;
        buf[idx++] = x;
        buf[idx++] = y;
        buf[idx++] = depth;
        buf[idx++] = u;
        buf[idx++] = v;
        buf[idx++] = seed;
        buf[idx++] = r;
        buf[idx++] = g;
        buf[idx++] = b;
        return idx;
    }

    private void buildStarMesh() {
        final float cx = 0.0f;
        final float cy = 0.635f;
        final float half = 0.155f;
        float[] v = {
                cx - half, cy - half, -1.0f, -1.0f,
                cx + half, cy - half,  1.0f, -1.0f,
                cx + half, cy + half,  1.0f,  1.0f,

                cx - half, cy - half, -1.0f, -1.0f,
                cx + half, cy + half,  1.0f,  1.0f,
                cx - half, cy + half, -1.0f,  1.0f
        };
        starBuf.clear();
        starBuf.put(v);
        starBuf.position(0);
    }

    public void onSurfaceCreated() {
        progClearing = createProgram(VS_CLEARING, FS_CLEARING);
        if (progClearing != 0) {
            aClearPos = GLES20.glGetAttribLocation(progClearing, "aPos");
            uClearScale = GLES20.glGetUniformLocation(progClearing, "uScale");
            uClearOffset = GLES20.glGetUniformLocation(progClearing, "uOffset");
            uClearCam = GLES20.glGetUniformLocation(progClearing, "uCam");
            uClearTime = GLES20.glGetUniformLocation(progClearing, "uTime");
            uClearTheme = GLES20.glGetUniformLocation(progClearing, "uTheme");
        } else {
            aClearPos = uClearScale = uClearOffset = uClearCam = uClearTime = uClearTheme = -1;
        }

        progTreeFlat = createProgram(VS_TREE_FLAT, FS_TREE_FLAT);
        if (progTreeFlat != 0) {
            aFlatPosDepth = GLES20.glGetAttribLocation(progTreeFlat, "aPosDepth");
            aFlatColor = GLES20.glGetAttribLocation(progTreeFlat, "aColor");
            uFlatScale = GLES20.glGetUniformLocation(progTreeFlat, "uScale");
            uFlatOffset = GLES20.glGetUniformLocation(progTreeFlat, "uOffset");
            uFlatCam = GLES20.glGetUniformLocation(progTreeFlat, "uCam");
        } else {
            aFlatPosDepth = aFlatColor = uFlatScale = uFlatOffset = uFlatCam = -1;
        }

        progTree = createProgram(VS_TREE, FS_TREE);
        if (progTree != 0) {
            aTreePosDepthShade = GLES20.glGetAttribLocation(progTree, "aPosDepthShade");
            aTreeFrondData = GLES20.glGetAttribLocation(progTree, "aFrondData");
            uTreeScale = GLES20.glGetUniformLocation(progTree, "uScale");
            uTreeOffset = GLES20.glGetUniformLocation(progTree, "uOffset");
            uTreeCam = GLES20.glGetUniformLocation(progTree, "uCam");
            uTreeTime = GLES20.glGetUniformLocation(progTree, "uTime");
            uTreeTheme = GLES20.glGetUniformLocation(progTree, "uTheme");
            uTreeSparkles = GLES20.glGetUniformLocation(progTree, "uSparkles");
        } else {
            aTreePosDepthShade = aTreeFrondData = -1;
            uTreeScale = uTreeOffset = uTreeCam = uTreeTime = uTreeTheme = uTreeSparkles = -1;
        }

        progTinsel = createProgram(VS_TINSEL, FS_TINSEL);
        if (progTinsel != 0) {
            aTinselPosDepth = GLES20.glGetAttribLocation(progTinsel, "aPosDepth");
            aTinselUvNorm = GLES20.glGetAttribLocation(progTinsel, "aUvNorm");
            uTinselScale = GLES20.glGetUniformLocation(progTinsel, "uScale");
            uTinselOffset = GLES20.glGetUniformLocation(progTinsel, "uOffset");
            uTinselCam = GLES20.glGetUniformLocation(progTinsel, "uCam");
            uTinselTime = GLES20.glGetUniformLocation(progTinsel, "uTime");
            uTinselTheme = GLES20.glGetUniformLocation(progTinsel, "uTheme");
        } else {
            aTinselPosDepth = aTinselUvNorm = -1;
            uTinselScale = uTinselOffset = uTinselCam = uTinselTime = uTinselTheme = -1;
        }

        progTreeBulb = createProgram(VS_TREE_BULB, FS_TREE_BULB);
        if (progTreeBulb != 0) {
            aBulbPosDepth = GLES20.glGetAttribLocation(progTreeBulb, "aPosDepth");
            aBulbColor = GLES20.glGetAttribLocation(progTreeBulb, "aColor");
            uBulbScale = GLES20.glGetUniformLocation(progTreeBulb, "uScale");
            uBulbOffset = GLES20.glGetUniformLocation(progTreeBulb, "uOffset");
            uBulbCam = GLES20.glGetUniformLocation(progTreeBulb, "uCam");
            uBulbPointSize = GLES20.glGetUniformLocation(progTreeBulb, "uPointSize");
        } else {
            aBulbPosDepth = aBulbColor = uBulbScale = uBulbOffset = uBulbCam = uBulbPointSize = -1;
        }

        progOrnament = createProgram(VS_ORNAMENT, FS_ORNAMENT);
        if (progOrnament != 0) {
            aOrnPosDepth = GLES20.glGetAttribLocation(progOrnament, "aPosDepth");
            aOrnUvSeed = GLES20.glGetAttribLocation(progOrnament, "aUvSeed");
            aOrnColor = GLES20.glGetAttribLocation(progOrnament, "aColor");
            uOrnScale = GLES20.glGetUniformLocation(progOrnament, "uScale");
            uOrnOffset = GLES20.glGetUniformLocation(progOrnament, "uOffset");
            uOrnCam = GLES20.glGetUniformLocation(progOrnament, "uCam");
            uOrnTime = GLES20.glGetUniformLocation(progOrnament, "uTime");
        } else {
            aOrnPosDepth = aOrnUvSeed = aOrnColor = uOrnScale = uOrnOffset = uOrnCam = uOrnTime = -1;
        }

        progStar = createProgram(VS_STAR, FS_STAR);
        if (progStar != 0) {
            aStarPosUv = GLES20.glGetAttribLocation(progStar, "aPosUv");
            uStarScale = GLES20.glGetUniformLocation(progStar, "uScale");
            uStarOffset = GLES20.glGetUniformLocation(progStar, "uOffset");
            uStarCam = GLES20.glGetUniformLocation(progStar, "uCam");
            uStarTime = GLES20.glGetUniformLocation(progStar, "uTime");
            uStarDepth = GLES20.glGetUniformLocation(progStar, "uDepth");
        } else {
            aStarPosUv = uStarScale = uStarOffset = uStarCam = uStarTime = uStarDepth = -1;
        }

        progBunny = createProgram(VS_BUNNY, FS_BUNNY);
        if (progBunny != 0) {
            aBunnyPosUv = GLES20.glGetAttribLocation(progBunny, "aPosUv");
            aBunnyInfo = GLES20.glGetAttribLocation(progBunny, "aInfo");
            uBunnyScale = GLES20.glGetUniformLocation(progBunny, "uScale");
            uBunnyOffset = GLES20.glGetUniformLocation(progBunny, "uOffset");
            uBunnyCam = GLES20.glGetUniformLocation(progBunny, "uCam");
            uBunnyTime = GLES20.glGetUniformLocation(progBunny, "uTime");
            uBunnyTheme = GLES20.glGetUniformLocation(progBunny, "uTheme");
        } else {
            aBunnyPosUv = aBunnyInfo = uBunnyScale = uBunnyOffset = uBunnyCam = uBunnyTime = uBunnyTheme = -1;
        }
    }

    public void renderClearing(float time, int theme, float camX, float camY, float aspect) {
        updateProjection(aspect);
        if (progClearing == 0 || aClearPos < 0) return;

        GLES20.glUseProgram(progClearing);
        GLES20.glEnableVertexAttribArray(aClearPos);
        clearQuadBuf.position(0);
        GLES20.glVertexAttribPointer(aClearPos, 2, GLES20.GL_FLOAT, false, 8, clearQuadBuf);
        GLES20.glUniform2f(uClearScale, scaleX, scaleY);
        GLES20.glUniform2f(uClearOffset, 0.0f, BASE_OFFSET_Y);
        GLES20.glUniform2f(uClearCam, camX, camY);
        GLES20.glUniform1f(uClearTime, time);
        GLES20.glUniform1f(uClearTheme, (float) theme);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aClearPos);
    }

    public void renderTreeForeground(float time, int theme, float camX, float camY,
                                     float aspect, float dpiScale, float maxPointSize,
                                     boolean enableSparkles) {
        updateProjection(aspect);

        // 1. Trunk + 6 Gift Boxes (first trunk sits behind lower tree branches, gifts drawn below/in front cleanly)
        // Wait: trunk (first 36 verts) sits behind tree, while gifts sit in front of bottom skirt.
        if (progTreeFlat != 0 && aFlatPosDepth >= 0 && aFlatColor >= 0 && trunkGiftTriVerts >= 36) {
            GLES20.glUseProgram(progTreeFlat);
            GLES20.glUniform2f(uFlatScale, scaleX, scaleY);
            GLES20.glUniform2f(uFlatOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uFlatCam, camX, camY);
            GLES20.glEnableVertexAttribArray(aFlatPosDepth);
            GLES20.glEnableVertexAttribArray(aFlatColor);
            trunkGiftTriBuf.position(0);
            GLES20.glVertexAttribPointer(aFlatPosDepth, 3, GLES20.GL_FLOAT, false, 28, trunkGiftTriBuf);
            trunkGiftTriBuf.position(3);
            GLES20.glVertexAttribPointer(aFlatColor, 4, GLES20.GL_FLOAT, false, 28, trunkGiftTriBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36);
            GLES20.glDisableVertexAttribArray(aFlatPosDepth);
            GLES20.glDisableVertexAttribArray(aFlatColor);
        }

        // 2. 8-Tier Volumetric Pine Tree with color shimmer & dusted snow
        if (progTree != 0 && aTreePosDepthShade >= 0 && aTreeFrondData >= 0 && treeVerts > 0) {
            GLES20.glUseProgram(progTree);
            GLES20.glUniform2f(uTreeScale, scaleX, scaleY);
            GLES20.glUniform2f(uTreeOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uTreeCam, camX, camY);
            GLES20.glUniform1f(uTreeTime, time);
            GLES20.glUniform1f(uTreeTheme, (float) theme);
            GLES20.glUniform1f(uTreeSparkles, enableSparkles ? 1.0f : 0.0f);

            GLES20.glEnableVertexAttribArray(aTreePosDepthShade);
            GLES20.glEnableVertexAttribArray(aTreeFrondData);
            treeBuf.position(0);
            GLES20.glVertexAttribPointer(aTreePosDepthShade, 4, GLES20.GL_FLOAT, false, 28, treeBuf);
            treeBuf.position(4);
            GLES20.glVertexAttribPointer(aTreeFrondData, 3, GLES20.GL_FLOAT, false, 28, treeBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, treeVerts);
            GLES20.glDisableVertexAttribArray(aTreePosDepthShade);
            GLES20.glDisableVertexAttribArray(aTreeFrondData);
        }

        // 3. Delicate Fluffy Tinsel Ribbons
        if (progTinsel != 0 && aTinselPosDepth >= 0 && aTinselUvNorm >= 0 && tinselVerts > 0) {
            GLES20.glUseProgram(progTinsel);
            GLES20.glUniform2f(uTinselScale, scaleX, scaleY);
            GLES20.glUniform2f(uTinselOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uTinselCam, camX, camY);
            GLES20.glUniform1f(uTinselTime, time);
            GLES20.glUniform1f(uTinselTheme, (float) theme);

            GLES20.glEnableVertexAttribArray(aTinselPosDepth);
            GLES20.glEnableVertexAttribArray(aTinselUvNorm);
            tinselBuf.position(0);
            GLES20.glVertexAttribPointer(aTinselPosDepth, 3, GLES20.GL_FLOAT, false, 24, tinselBuf);
            tinselBuf.position(3);
            GLES20.glVertexAttribPointer(aTinselUvNorm, 3, GLES20.GL_FLOAT, false, 24, tinselBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, tinselVerts);
            GLES20.glDisableVertexAttribArray(aTinselPosDepth);
            GLES20.glDisableVertexAttribArray(aTinselUvNorm);
        }

        // 4. Spiral Tree Garland Wire + 54 Animated Shimmering Bulbs
        if (progTreeFlat != 0 && aFlatPosDepth >= 0 && aFlatColor >= 0 && garlandWireVerts > 0) {
            GLES20.glUseProgram(progTreeFlat);
            GLES20.glUniform2f(uFlatScale, scaleX, scaleY);
            GLES20.glUniform2f(uFlatOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uFlatCam, camX, camY);
            GLES20.glEnableVertexAttribArray(aFlatPosDepth);
            GLES20.glEnableVertexAttribArray(aFlatColor);
            garlandWireBuf.position(0);
            GLES20.glVertexAttribPointer(aFlatPosDepth, 3, GLES20.GL_FLOAT, false, 28, garlandWireBuf);
            garlandWireBuf.position(3);
            GLES20.glVertexAttribPointer(aFlatColor, 4, GLES20.GL_FLOAT, false, 28, garlandWireBuf);
            GLES20.glLineWidth(Math.max(1.5f, dpiScale * 1.0f));
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, garlandWireVerts);
            GLES20.glDisableVertexAttribArray(aFlatPosDepth);
            GLES20.glDisableVertexAttribArray(aFlatColor);
        }

        if (progTreeBulb != 0 && aBulbPosDepth >= 0 && aBulbColor >= 0 && bulbSpecCount > 0) {
            int bi = 0;
            for (int i = 0; i < bulbSpecCount; i++) {
                BulbSpec s = bulbSpecs[i];
                float hueWave = time * 1.4f + s.phase;
                float r = 0.55f + 0.45f * (float) Math.sin(hueWave);
                float g = 0.55f + 0.45f * (float) Math.sin(hueWave + 2.094f);
                float b = 0.55f + 0.45f * (float) Math.sin(hueWave + 4.188f);
                if (theme == 2) { // Warm golden holiday twist
                    r = Math.min(1.0f, r * 0.5f + 0.52f);
                    g = g * 0.5f + 0.35f;
                    b = b * 0.35f + 0.12f;
                }
                float twinkle = 0.62f + 0.38f * (float) Math.sin(time * 3.1f + s.phase * 1.7f);
                treeBulbScratch[bi++] = s.x;
                treeBulbScratch[bi++] = s.y;
                treeBulbScratch[bi++] = s.depth;
                treeBulbScratch[bi++] = r;
                treeBulbScratch[bi++] = g;
                treeBulbScratch[bi++] = b;
                treeBulbScratch[bi++] = twinkle;
            }
            treeBulbBuf.clear();
            treeBulbBuf.put(treeBulbScratch, 0, bi);
            treeBulbBuf.position(0);

            GLES20.glUseProgram(progTreeBulb);
            GLES20.glUniform2f(uBulbScale, scaleX, scaleY);
            GLES20.glUniform2f(uBulbOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uBulbCam, camX, camY);
            GLES20.glUniform1f(uBulbPointSize, Math.min(maxPointSize, 13.0f * dpiScale * Math.min(1.0f, scaleY)));
            GLES20.glEnableVertexAttribArray(aBulbPosDepth);
            GLES20.glEnableVertexAttribArray(aBulbColor);
            treeBulbBuf.position(0);
            GLES20.glVertexAttribPointer(aBulbPosDepth, 3, GLES20.GL_FLOAT, false, 28, treeBulbBuf);
            treeBulbBuf.position(3);
            GLES20.glVertexAttribPointer(aBulbColor, 4, GLES20.GL_FLOAT, false, 28, treeBulbBuf);
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, bulbSpecCount);
            GLES20.glDisableVertexAttribArray(aBulbPosDepth);
            GLES20.glDisableVertexAttribArray(aBulbColor);
        }

        // 5. 28 3D Glossy Baubles (1 draw call)
        if (progOrnament != 0 && aOrnPosDepth >= 0 && aOrnUvSeed >= 0 && aOrnColor >= 0 && ornamentVerts > 0) {
            GLES20.glUseProgram(progOrnament);
            GLES20.glUniform2f(uOrnScale, scaleX, scaleY);
            GLES20.glUniform2f(uOrnOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uOrnCam, camX, camY);
            GLES20.glUniform1f(uOrnTime, time);

            GLES20.glEnableVertexAttribArray(aOrnPosDepth);
            GLES20.glEnableVertexAttribArray(aOrnUvSeed);
            GLES20.glEnableVertexAttribArray(aOrnColor);
            ornamentBuf.position(0);
            GLES20.glVertexAttribPointer(aOrnPosDepth, 3, GLES20.GL_FLOAT, false, 36, ornamentBuf);
            ornamentBuf.position(3);
            GLES20.glVertexAttribPointer(aOrnUvSeed, 3, GLES20.GL_FLOAT, false, 36, ornamentBuf);
            ornamentBuf.position(6);
            GLES20.glVertexAttribPointer(aOrnColor, 3, GLES20.GL_FLOAT, false, 36, ornamentBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, ornamentVerts);
            GLES20.glDisableVertexAttribArray(aOrnPosDepth);
            GLES20.glDisableVertexAttribArray(aOrnUvSeed);
            GLES20.glDisableVertexAttribArray(aOrnColor);
        }

        // 6. Beveled 3D Glowing Golden Star Topper
        if (progStar != 0 && aStarPosUv >= 0) {
            GLES20.glUseProgram(progStar);
            GLES20.glUniform2f(uStarScale, scaleX, scaleY);
            GLES20.glUniform2f(uStarOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uStarCam, camX, camY);
            GLES20.glUniform1f(uStarTime, time);
            GLES20.glUniform1f(uStarDepth, 0.42f);

            GLES20.glEnableVertexAttribArray(aStarPosUv);
            starBuf.position(0);
            GLES20.glVertexAttribPointer(aStarPosUv, 4, GLES20.GL_FLOAT, false, 16, starBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
            GLES20.glDisableVertexAttribArray(aStarPosUv);
        }

        // 7. 3D Gift Boxes around Tree Base (drawn in front of bottom skirt)
        if (progTreeFlat != 0 && aFlatPosDepth >= 0 && aFlatColor >= 0 && trunkGiftTriVerts > 36) {
            GLES20.glUseProgram(progTreeFlat);
            GLES20.glUniform2f(uFlatScale, scaleX, scaleY);
            GLES20.glUniform2f(uFlatOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uFlatCam, camX, camY);
            GLES20.glEnableVertexAttribArray(aFlatPosDepth);
            GLES20.glEnableVertexAttribArray(aFlatColor);
            trunkGiftTriBuf.position(0);
            GLES20.glVertexAttribPointer(aFlatPosDepth, 3, GLES20.GL_FLOAT, false, 28, trunkGiftTriBuf);
            trunkGiftTriBuf.position(3);
            GLES20.glVertexAttribPointer(aFlatColor, 4, GLES20.GL_FLOAT, false, 28, trunkGiftTriBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 36, trunkGiftTriVerts - 36);
            GLES20.glDisableVertexAttribArray(aFlatPosDepth);
            GLES20.glDisableVertexAttribArray(aFlatColor);
        }

        // 8. Two Cute Animated White Bunnies
        if (progBunny != 0 && aBunnyPosUv >= 0 && aBunnyInfo >= 0) {
            float hopCycle = time % 7.2f;
            float hopRight = (hopCycle < 0.48f)
                    ? (float) Math.sin((hopCycle / 0.48f) * Math.PI) * 0.032f
                    : 0.0f;

            int bi = 0;
            // Left bunny facing right (+1.0)
            bi = pushBunnyQuad(bunnyScratch, bi, -0.34f, -0.73f, 0.115f, 0.54f, 1.0f, 0.0f);
            // Right bunny slightly smaller facing left (-1.0) with periodic little hop
            bi = pushBunnyQuad(bunnyScratch, bi, 0.34f, -0.75f + hopRight, 0.098f, 0.54f, -1.0f, 1.7f);

            bunnyBuf.clear();
            bunnyBuf.put(bunnyScratch, 0, bi);
            bunnyBuf.position(0);

            GLES20.glUseProgram(progBunny);
            GLES20.glUniform2f(uBunnyScale, scaleX, scaleY);
            GLES20.glUniform2f(uBunnyOffset, 0.0f, BASE_OFFSET_Y);
            GLES20.glUniform2f(uBunnyCam, camX, camY);
            GLES20.glUniform1f(uBunnyTime, time);
            GLES20.glUniform1f(uBunnyTheme, (float) theme);

            GLES20.glEnableVertexAttribArray(aBunnyPosUv);
            GLES20.glEnableVertexAttribArray(aBunnyInfo);
            bunnyBuf.position(0);
            GLES20.glVertexAttribPointer(aBunnyPosUv, 4, GLES20.GL_FLOAT, false, 28, bunnyBuf);
            bunnyBuf.position(4);
            GLES20.glVertexAttribPointer(aBunnyInfo, 3, GLES20.GL_FLOAT, false, 28, bunnyBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 12);
            GLES20.glDisableVertexAttribArray(aBunnyPosUv);
            GLES20.glDisableVertexAttribArray(aBunnyInfo);
        }
    }

    private static int pushBunnyQuad(float[] buf, int idx, float cx, float cy, float half,
                                     float depth, float dir, float phase) {
        idx = pushBunnyVert(buf, idx, cx - half, cy - half, -1.0f, -1.0f, depth, dir, phase);
        idx = pushBunnyVert(buf, idx, cx + half, cy - half,  1.0f, -1.0f, depth, dir, phase);
        idx = pushBunnyVert(buf, idx, cx + half, cy + half,  1.0f,  1.0f, depth, dir, phase);

        idx = pushBunnyVert(buf, idx, cx - half, cy - half, -1.0f, -1.0f, depth, dir, phase);
        idx = pushBunnyVert(buf, idx, cx + half, cy + half,  1.0f,  1.0f, depth, dir, phase);
        idx = pushBunnyVert(buf, idx, cx - half, cy + half, -1.0f,  1.0f, depth, dir, phase);
        return idx;
    }

    private static int pushBunnyVert(float[] buf, int idx, float x, float y, float u, float v,
                                     float depth, float dir, float phase) {
        if (idx + 7 > buf.length) return idx;
        buf[idx++] = x;
        buf[idx++] = y;
        buf[idx++] = u;
        buf[idx++] = v;
        buf[idx++] = depth;
        buf[idx++] = dir;
        buf[idx++] = phase;
        return idx;
    }

    private static float clampF(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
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

    private static final String VS_CLEARING =
            "attribute vec2 aPos;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "varying vec2 vWorld;\n" +
            "void main() {\n" +
            "  vec2 shifted = (aPos - uOffset) / max(uScale, vec2(0.01));\n" +
            "  vWorld = shifted + vec2(uCam.x * 0.25, uCam.y * 0.11);\n" +
            "  gl_Position = vec4(aPos, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_CLEARING =
            "precision mediump float;\n" +
            "varying vec2 vWorld;\n" +
            "uniform float uTime;\n" +
            "uniform float uTheme;\n" +
            "void main() {\n" +
            "  float hillY = -0.58 + 0.055 * cos(vWorld.x * 2.1) - 0.020 * sin(vWorld.x * 4.5);\n" +
            "  if (vWorld.y > hillY + 0.012) discard;\n" +
            "  float edge = smoothstep(hillY + 0.010, hillY - 0.008, vWorld.y);\n" +
            "  float depthGrad = clamp((hillY - vWorld.y) / 0.55, 0.0, 1.0);\n" +
            "  vec3 snowTop, snowBot;\n" +
            "  if (uTheme > 0.5 && uTheme < 1.5) {\n" +
            "    snowTop = vec3(0.42, 0.68, 0.72);\n" +
            "    snowBot = vec3(0.08, 0.20, 0.28);\n" +
            "  } else if (uTheme >= 1.5) {\n" +
            "    snowTop = vec3(0.72, 0.68, 0.72);\n" +
            "    snowBot = vec3(0.18, 0.15, 0.24);\n" +
            "  } else {\n" +
            "    snowTop = vec3(0.56, 0.68, 0.86);\n" +
            "    snowBot = vec3(0.10, 0.17, 0.34);\n" +
            "  }\n" +
            "  vec3 col = mix(snowTop, snowBot, pow(max(depthGrad, 0.0001), 0.75));\n" +
            "  float rim = exp(-abs(vWorld.y - hillY) * 85.0);\n" +
            "  col += vec3(0.18, 0.22, 0.28) * rim;\n" +
            // Tree & gift contact shadow on snow
            "  vec2 shD = vec2(vWorld.x / 0.48, (vWorld.y + 0.70) / 0.12);\n" +
            "  float shadow = exp(-dot(shD, shD) * 1.65);\n" +
            "  col *= (1.0 - shadow * 0.45);\n" +
            // Warm multicolor tree-light reflection pool on snow
            "  vec2 glowD = vec2(vWorld.x / 0.56, (vWorld.y + 0.70) / 0.17);\n" +
            "  float glowMask = exp(-dot(glowD, glowD) * 1.4);\n" +
            "  vec3 glowHue = vec3(\n" +
            "    0.55 + 0.45 * sin(uTime * 1.2 + vWorld.x * 3.0),\n" +
            "    0.52 + 0.40 * sin(uTime * 1.2 + vWorld.x * 3.0 + 2.1),\n" +
            "    0.45 + 0.45 * sin(uTime * 1.2 + vWorld.x * 3.0 + 4.2));\n" +
            "  col += glowHue * glowMask * 0.20;\n" +
            "  gl_FragColor = vec4(col, edge * 0.96);\n" +
            "}\n";

    private static final String VS_TREE_FLAT =
            "attribute vec3 aPosDepth;\n" +
            "attribute vec4 aColor;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  vColor = aColor;\n" +
            "  vec2 shifted = aPosDepth.xy - vec2(uCam.x * aPosDepth.z, uCam.y * aPosDepth.z * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_TREE_FLAT =
            "precision mediump float;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  gl_FragColor = vColor;\n" +
            "}\n";

    private static final String VS_TREE =
            "attribute vec4 aPosDepthShade;\n" +
            "attribute vec3 aFrondData;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "varying vec2 vWorld;\n" +
            "varying float vShadeBias;\n" +
            "varying vec2 vFrondUv;\n" +
            "varying float vConeNx;\n" +
            "void main() {\n" +
            "  float depth = aPosDepthShade.z;\n" +
            "  vWorld = aPosDepthShade.xy;\n" +
            "  vShadeBias = aPosDepthShade.w;\n" +
            "  vFrondUv = aFrondData.xy;\n" +
            "  vConeNx = aFrondData.z;\n" +
            "  vec2 shifted = aPosDepthShade.xy - vec2(uCam.x * depth, uCam.y * depth * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_TREE =
            "precision mediump float;\n" +
            "varying vec2 vWorld;\n" +
            "varying float vShadeBias;\n" +
            "varying vec2 vFrondUv;\n" +
            "varying float vConeNx;\n" +
            "uniform vec2 uCam;\n" +
            "uniform float uTime;\n" +
            "uniform float uTheme;\n" +
            "uniform float uSparkles;\n" +
            "void main() {\n" +
            "  float nx = clamp(vConeNx, -0.95, 0.95);\n" +
            "  float nz = sqrt(max(0.05, 1.0 - nx * nx));\n" +
            "  vec3 normal = normalize(vec3(nx, 0.24, nz));\n" +
            "  vec3 lightDir = normalize(vec3(-0.42, 0.55, 0.72));\n" +
            "  float diff = max(0.0, dot(normal, lightDir));\n" +
            "  float rim = pow(max(1.0 - nz, 0.0001), 2.0) * 0.32;\n" +
            // Angled multi-octave evergreen pine needle texture
            "  float n1 = sin((abs(vFrondUv.x) * 28.0 - vFrondUv.y * 18.0) * 1.45 + sin(vWorld.x * 42.0));\n" +
            "  float n2 = cos(abs(vFrondUv.x) * 48.0 + vFrondUv.y * 32.0 + vWorld.y * 20.0);\n" +
            "  float needleTex = 0.78 + 0.14 * n1 + 0.08 * n2;\n" +
            "  vec3 darkPine = (uTheme > 0.5 && uTheme < 1.5) ? vec3(0.02, 0.14, 0.12) : vec3(0.03, 0.15, 0.08);\n" +
            "  vec3 richPine = (uTheme > 0.5 && uTheme < 1.5) ? vec3(0.09, 0.42, 0.34) : vec3(0.11, 0.44, 0.21);\n" +
            "  float lit = clamp((0.28 + 0.72 * diff) * vShadeBias * needleTex, 0.0, 1.2);\n" +
            "  vec3 col = mix(darkPine, richPine, lit);\n" +
            "  col += vec3(0.10, 0.22, 0.30) * rim * vShadeBias;\n" +
            // Color-shimmering light play across the pine tree
            "  float wave = uTime * 1.15 + vWorld.y * 6.5 - vWorld.x * 5.0 + uCam.x * 2.5;\n" +
            "  vec3 shimmerCol = vec3(\n" +
            "    0.55 + 0.45 * sin(wave),\n" +
            "    0.55 + 0.45 * sin(wave + 2.094),\n" +
            "    0.55 + 0.45 * sin(wave + 4.188));\n" +
            "  float shimMask = smoothstep(0.35, 0.95, 0.5 + 0.5 * sin(vWorld.y * 12.0 + uTime * 1.6 + vWorld.x * 9.0));\n" +
            "  col += shimmerCol * (0.09 + 0.14 * shimMask) * vShadeBias * (0.45 + 0.55 * diff);\n" +
            // Light organic snow dusting on scalloped branch tips (leaves green needles clear)
            "  float snowNoise = 0.5 + 0.5 * sin(vWorld.x * 32.0 + vWorld.y * 18.0 + n1 * 0.9);\n" +
            "  float tipBand = smoothstep(0.68, 0.92, vFrondUv.y + (snowNoise - 0.5) * 0.14);\n" +
            "  float frondMask = smoothstep(1.0, 0.35, abs(vFrondUv.x));\n" +
            "  float snowAmt = tipBand * (0.55 + 0.45 * frondMask) * smoothstep(0.28, 0.65, vShadeBias) * smoothstep(0.20, 0.78, diff + 0.22);\n" +
            "  vec3 snowCol = mix(vec3(0.82, 0.90, 0.98), vec3(0.98, 0.99, 1.0), diff);\n" +
            "  col = mix(col, snowCol, clamp(snowAmt * 0.76, 0.0, 0.82));\n" +
            "  if (uSparkles > 0.5 && snowAmt > 0.35) {\n" +
            "    float sp = sin(vWorld.x * 90.0 + uTime * 3.8) * cos(vWorld.y * 85.0 - uTime * 2.9);\n" +
            "    if (sp > 0.93) col += vec3(0.35);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(col, 1.0);\n" +
            "}\n";

    private static final String VS_TINSEL =
            "attribute vec3 aPosDepth;\n" +
            "attribute vec3 aUvNorm;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "varying float vAcross;\n" +
            "varying float vAlong;\n" +
            "varying float vNx;\n" +
            "void main() {\n" +
            "  vAcross = aUvNorm.x;\n" +
            "  vAlong = aUvNorm.y;\n" +
            "  vNx = aUvNorm.z;\n" +
            "  vec2 shifted = aPosDepth.xy - vec2(uCam.x * aPosDepth.z, uCam.y * aPosDepth.z * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_TINSEL =
            "precision mediump float;\n" +
            "varying float vAcross;\n" +
            "varying float vAlong;\n" +
            "varying float vNx;\n" +
            "uniform vec2 uCam;\n" +
            "uniform float uTime;\n" +
            "uniform float uTheme;\n" +
            "void main() {\n" +
            "  float bristle = sin(vAlong * 95.0 + sin(vAcross * 7.5) * 2.2);\n" +
            "  float fur = smoothstep(1.0, 0.18, abs(vAcross) + 0.30 * abs(bristle));\n" +
            "  if (fur < 0.04) discard;\n" +
            "  float shimmer = 0.5 + 0.5 * sin(vAlong * 36.0 + uTime * 2.8 + uCam.x * 4.0 + bristle);\n" +
            "  vec3 baseCol = (uTheme >= 1.5)\n" +
            "    ? mix(vec3(0.86, 0.72, 0.42), vec3(1.0, 0.95, 0.74), shimmer)\n" +
            "    : mix(vec3(0.76, 0.88, 0.96), vec3(0.98, 0.99, 1.0), shimmer);\n" +
            "  vec3 irid = vec3(\n" +
            "    0.5 + 0.5 * sin(uTime * 1.8 + vAlong * 10.0),\n" +
            "    0.5 + 0.5 * sin(uTime * 1.8 + vAlong * 10.0 + 2.1),\n" +
            "    0.5 + 0.5 * sin(uTime * 1.8 + vAlong * 10.0 + 4.2));\n" +
            "  vec3 col = mix(baseCol, irid, 0.22 * shimmer) * (0.72 + 0.28 * (1.0 - abs(vNx) * 0.5));\n" +
            "  gl_FragColor = vec4(col, fur * 0.84);\n" +
            "}\n";

    private static final String VS_TREE_BULB =
            "attribute vec3 aPosDepth;\n" +
            "attribute vec4 aColor;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "uniform float uPointSize;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  vColor = aColor;\n" +
            "  vec2 shifted = aPosDepth.xy - vec2(uCam.x * aPosDepth.z, uCam.y * aPosDepth.z * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "  gl_PointSize = uPointSize;\n" +
            "}\n";

    private static final String FS_TREE_BULB =
            "precision mediump float;\n" +
            "varying vec4 vColor;\n" +
            "void main() {\n" +
            "  vec2 p = gl_PointCoord - vec2(0.5);\n" +
            "  float r = length(p) * 2.0;\n" +
            "  if (r > 1.0) discard;\n" +
            "  float halo = smoothstep(1.0, 0.14, r) * 0.58;\n" +
            "  float core = smoothstep(0.48, 0.10, r);\n" +
            "  vec3 col = mix(vColor.rgb, vec3(1.0), core * 0.52);\n" +
            "  float a = clamp(halo + core, 0.0, 1.0) * vColor.a;\n" +
            "  gl_FragColor = vec4(col, a);\n" +
            "}\n";

    private static final String VS_ORNAMENT =
            "attribute vec3 aPosDepth;\n" +
            "attribute vec3 aUvSeed;\n" +
            "attribute vec3 aColor;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "varying vec3 vUvSeed;\n" +
            "varying vec3 vColor;\n" +
            "void main() {\n" +
            "  vUvSeed = aUvSeed;\n" +
            "  vColor = aColor;\n" +
            "  vec2 shifted = aPosDepth.xy - vec2(uCam.x * aPosDepth.z, uCam.y * aPosDepth.z * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_ORNAMENT =
            "precision mediump float;\n" +
            "varying vec3 vUvSeed;\n" +
            "varying vec3 vColor;\n" +
            "uniform vec2 uCam;\n" +
            "uniform float uTime;\n" +
            "void main() {\n" +
            "  vec2 uv = vUvSeed.xy;\n" +
            // Metallic gold hanger cap at top
            "  if (abs(uv.x) < 0.26 && uv.y >= 0.88 && uv.y <= 1.18) {\n" +
            "    float capShade = 0.65 + 0.35 * (1.0 - abs(uv.x) / 0.26);\n" +
            "    gl_FragColor = vec4(vec3(0.95, 0.78, 0.32) * capShade, 1.0);\n" +
            "    return;\n" +
            "  }\n" +
            "  float r2 = dot(uv, uv);\n" +
            "  if (r2 > 1.36) discard;\n" +
            "  if (r2 > 1.0) {\n" +
            "    float glow = smoothstep(1.18, 0.98, sqrt(r2)) * 0.28;\n" +
            "    if (glow < 0.01) discard;\n" +
            "    gl_FragColor = vec4(0.02, 0.05, 0.03, glow);\n" +
            "    return;\n" +
            "  }\n" +
            "  float nz = sqrt(max(0.01, 1.0 - r2));\n" +
            "  vec3 n = normalize(vec3(uv.x, uv.y, nz));\n" +
            "  vec3 lightDir = normalize(vec3(-0.45 + uCam.x * 0.35, 0.55, 0.75));\n" +
            "  float diff = max(0.0, dot(n, lightDir));\n" +
            "  vec3 base = vColor * (0.28 + 0.76 * diff);\n" +
            // Optional shimmering filigree stripe on alternating ornaments
            "  if (vUvSeed.z > 1.5 && abs(uv.y) < 0.20) {\n" +
            "    float zig = 0.5 + 0.5 * sin(uv.x * 16.0 + uTime * 2.2);\n" +
            "    base = mix(base, vec3(1.0, 0.92, 0.58), zig * 0.65);\n" +
            "  }\n" +
            // Glossy glass highlight + Fresnel rim
            "  vec3 halfV = normalize(lightDir + vec3(0.0, 0.0, 1.0));\n" +
            "  float spec = pow(max(dot(n, halfV), 0.0001), 28.0);\n" +
            "  float fresnel = pow(max(1.0 - nz, 0.0001), 2.4);\n" +
            "  vec3 col = base + vec3(1.0) * spec * 0.85 + mix(vColor, vec3(0.85, 0.95, 1.0), 0.5) * fresnel * 0.42;\n" +
            "  float edge = smoothstep(1.0, 0.93, sqrt(max(r2, 0.0001)));\n" +
            "  gl_FragColor = vec4(col, edge);\n" +
            "}\n";

    private static final String VS_STAR =
            "attribute vec4 aPosUv;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "uniform float uDepth;\n" +
            "varying vec2 vUv;\n" +
            "void main() {\n" +
            "  vUv = aPosUv.zw;\n" +
            "  vec2 shifted = aPosUv.xy - vec2(uCam.x * uDepth, uCam.y * uDepth * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_STAR =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "uniform float uTime;\n" +
            "void main() {\n" +
            "  float pulse = 0.85 + 0.15 * sin(uTime * 2.8);\n" +
            // Rotate coords lightly or keep vertical apex at top (angle 0 along +Y)
            "  float r = length(vUv);\n" +
            "  if (r > 1.0) discard;\n" +
            "  if (r < 0.01) {\n" +
            "    gl_FragColor = vec4(1.0, 0.96, 0.62, 1.0);\n" +
            "    return;\n" +
            "  }\n" +
            "  float ang = atan(vUv.x, vUv.y + 0.0001);\n" +
            "  float sector = 1.256637;\n" + // 2*PI/5
            "  float aMod = mod(ang + 3.1415926 + sector * 0.5, sector) - sector * 0.5;\n" +
            "  float absA = abs(aMod);\n" +
            // Star boundary connecting outer apex (0.58 at a=0) to inner valley (0.24 at a=PI/5=0.6283185)
            "  float rStar = (0.58 * 0.24 * 0.587785) / (0.24 * sin(0.6283185 - absA) + 0.58 * sin(absA));\n" +
            "  float inside = smoothstep(rStar + 0.025, rStar - 0.015, r);\n" +
            // 3D beveled facet shading across ridge of each arm
            "  float facet = (aMod >= 0.0) ? 1.0 : 0.70;\n" +
            "  vec3 starCol = mix(vec3(0.96, 0.64, 0.14), vec3(1.0, 0.96, 0.58), facet * (1.0 - r * 0.45));\n" +
            // Warm golden halo + rotating diffraction spikes
            "  float halo = exp(-r * 3.8) * 0.72 * pulse;\n" +
            "  float ray1 = exp(-abs(sin(ang * 2.0 + uTime * 0.35)) * 18.0) * exp(-r * 2.6) * 0.45 * pulse;\n" +
            "  vec3 col = mix(vec3(1.0, 0.86, 0.35), starCol, inside);\n" +
            "  float alpha = clamp(max(inside, halo + ray1), 0.0, 1.0);\n" +
            "  if (alpha < 0.01) discard;\n" +
            "  gl_FragColor = vec4(col, alpha);\n" +
            "}\n";

    private static final String VS_BUNNY =
            "attribute vec4 aPosUv;\n" +
            "attribute vec3 aInfo;\n" +
            "uniform vec2 uScale;\n" +
            "uniform vec2 uOffset;\n" +
            "uniform vec2 uCam;\n" +
            "varying vec2 vUv;\n" +
            "varying float vDir;\n" +
            "varying float vPhase;\n" +
            "void main() {\n" +
            "  vUv = aPosUv.zw;\n" +
            "  float depth = aInfo.x;\n" +
            "  vDir = aInfo.y;\n" +
            "  vPhase = aInfo.z;\n" +
            "  vec2 shifted = aPosUv.xy - vec2(uCam.x * depth, uCam.y * depth * 0.45);\n" +
            "  gl_Position = vec4(shifted * uScale + uOffset, 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_BUNNY =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "varying float vDir;\n" +
            "varying float vPhase;\n" +
            "uniform float uTime;\n" +
            "uniform float uTheme;\n" +
            "float sdEllipse(vec2 p, vec2 c, vec2 r, float ang) {\n" +
            "  vec2 d = p - c;\n" +
            "  float cs = cos(ang); float sn = sin(ang);\n" +
            "  vec2 q = vec2(d.x * cs + d.y * sn, -d.x * sn + d.y * cs) / r;\n" +
            "  return length(q) - 1.0;\n" +
            "}\n" +
            "void main() {\n" +
            "  vec2 p = vec2(vUv.x * vDir, vUv.y);\n" +
            "  float earWiggle = sin(uTime * 3.4 + vPhase * 2.5) * 0.06;\n" +
            // SDF parts
            "  float dTail = sdEllipse(p, vec2(-0.46, -0.34), vec2(0.14, 0.14), 0.0);\n" +
            "  float dBody = sdEllipse(p, vec2(-0.10, -0.28), vec2(0.32, 0.34), -0.18);\n" +
            "  float dPaw  = sdEllipse(p, vec2(0.20, -0.54), vec2(0.14, 0.09), 0.0);\n" +
            "  float dHead = sdEllipse(p, vec2(0.18, 0.08), vec2(0.24, 0.22), 0.05);\n" +
            "  float dEarL = sdEllipse(p, vec2(-0.02, 0.48), vec2(0.085, 0.26), 0.24 + earWiggle);\n" +
            "  float dEarR = sdEllipse(p, vec2(0.14, 0.50), vec2(0.085, 0.27), -0.05 - earWiggle * 0.5);\n" +
            "  float dBunny = min(min(dTail, dBody), min(min(dPaw, dHead), min(dEarL, dEarR)));\n" +
            // Contact shadow below bunny
            "  vec2 sh = vec2((p.x + 0.02) / 0.44, (p.y + 0.64) / 0.09);\n" +
            "  float shadowAlpha = exp(-dot(sh, sh) * 2.2) * 0.42;\n" +
            "  float bodyAlpha = smoothstep(0.04, -0.03, dBunny);\n" +
            "  if (bodyAlpha < 0.01 && shadowAlpha < 0.01) discard;\n" +
            // Snowy cream-white fur with soft cool underside shadow
            "  vec3 topFur = (uTheme >= 1.5) ? vec3(1.0, 0.98, 0.94) : vec3(0.97, 0.98, 1.0);\n" +
            "  vec3 botFur = vec3(0.70, 0.80, 0.92);\n" +
            "  float furGrad = clamp((p.y + 0.58) / 1.15, 0.0, 1.0);\n" +
            "  vec3 col = mix(botFur, topFur, furGrad);\n" +
            // Pale pink inner ears
            "  float dInL = sdEllipse(p, vec2(-0.02, 0.48), vec2(0.042, 0.17), 0.24 + earWiggle);\n" +
            "  float dInR = sdEllipse(p, vec2(0.14, 0.50), vec2(0.042, 0.17), -0.05 - earWiggle * 0.5);\n" +
            "  float inEar = smoothstep(0.04, -0.04, min(dInL, dInR));\n" +
            "  col = mix(col, vec3(0.96, 0.72, 0.78), inEar * 0.85);\n" +
            // Soft rosy cheek blush
            "  float cheek = smoothstep(0.14, 0.0, length(p - vec2(0.24, 0.02)));\n" +
            "  col = mix(col, vec3(0.98, 0.74, 0.78), cheek * 0.35);\n" +
            // Cute pink nose
            "  float nose = smoothstep(0.042, 0.015, length(p - vec2(0.41, 0.04)));\n" +
            "  col = mix(col, vec3(0.96, 0.54, 0.64), nose);\n" +
            // Glossy dark eye + tiny catchlight
            "  float eye = smoothstep(0.048, 0.022, length(p - vec2(0.25, 0.14)));\n" +
            "  col = mix(col, vec3(0.08, 0.09, 0.14), eye);\n" +
            "  float glint = smoothstep(0.018, 0.004, length(p - vec2(0.24, 0.155)));\n" +
            "  col = mix(col, vec3(1.0), glint);\n" +
            // Composite bunny over ground shadow
            "  vec3 finalCol = mix(vec3(0.04, 0.08, 0.18), col, bodyAlpha);\n" +
            "  float finalAlpha = max(bodyAlpha, shadowAlpha);\n" +
            "  gl_FragColor = vec4(finalCol, finalAlpha);\n" +
            "}\n";
}
