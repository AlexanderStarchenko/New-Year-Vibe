import com.alexanderstarchenko.newyearvibe.AppConfig;
import com.alexanderstarchenko.newyearvibe.ShakeDetector;
import com.alexanderstarchenko.newyearvibe.SnowSim3D;
import com.alexanderstarchenko.newyearvibe.UpdateLogic;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class TestAndroidCore {
    private static void check(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }

    private static boolean approx(float a, float b, float eps) {
        return Math.abs(a - b) <= eps;
    }

    private static void testAppConfigDefaultsPresetsAndJson() {
        AppConfig def = new AppConfig();
        check(def.scene == AppConfig.SCENE_FOREST, "default scene == SCENE_FOREST");
        check(!def.showTreeBody, "default showTreeBody == false");
        check(def.enableShakeBells, "default enableShakeBells == true");
        check(approx(def.frostIntensity, 0.75f, 1e-4f), "default frostIntensity == 0.75");
        check(def.targetFps == 45, "default targetFps == 45");
        check(def.enable3dTilt, "default enable3dTilt == true");
        check(def.theme == 0, "default theme == 0");

        // Verify doubleTapBottomResets is completely removed from AppConfig
        for (Field f : AppConfig.class.getDeclaredFields()) {
            check(!"doubleTapBottomResets".equals(f.getName()),
                    "doubleTapBottomResets field must be removed from AppConfig");
        }

        AppConfig mod = new AppConfig();
        mod.scene = AppConfig.SCENE_TREE;
        mod.showTreeBody = true;
        mod.intensity = 0.92f;
        mod.windStrength = -0.45f;
        mod.flakeSize = 1.65f;
        mod.maxBottomPileFrac = 0.045f;
        mod.enable3dTilt = false;
        mod.depth3dStrength = 1.30f;
        mod.touchInteraction = false;
        mod.theme = 2;
        mod.enableFrostCorners = false;
        mod.frostIntensity = 0.88f;
        mod.enableGarlands = false;
        mod.enableMountains = false;
        mod.enableSantaSleigh = false;
        mod.enableWindGusts = false;
        mod.enableSparkles = false;
        mod.targetFps = 30;
        mod.autoBatterySaver = false;
        mod.enableFireplaceSound = true;
        mod.enableShakeBells = false;
        mod.soundVolume = 77;

        String json = mod.toJsonString();
        check(!json.contains("doubleTapBottomResets"), "toJsonString must not emit doubleTapBottomResets");
        AppConfig parsed = AppConfig.fromJsonString(json);
        check(parsed.scene == mod.scene, "scene round-trip");
        check(parsed.showTreeBody == mod.showTreeBody, "showTreeBody round-trip");
        check(mod.copy().showTreeBody == mod.showTreeBody, "showTreeBody copy()");
        check(approx(parsed.intensity, mod.intensity, 1e-3f), "intensity round-trip");
        check(approx(parsed.windStrength, mod.windStrength, 1e-3f), "windStrength round-trip");
        check(approx(parsed.flakeSize, mod.flakeSize, 1e-3f), "flakeSize round-trip");
        check(approx(parsed.maxBottomPileFrac, mod.maxBottomPileFrac, 1e-3f), "maxBottomPileFrac round-trip");
        check(parsed.enable3dTilt == mod.enable3dTilt, "enable3dTilt round-trip");
        check(approx(parsed.depth3dStrength, mod.depth3dStrength, 1e-3f), "depth3dStrength round-trip");
        check(parsed.touchInteraction == mod.touchInteraction, "touchInteraction round-trip");
        check(parsed.theme == mod.theme, "theme round-trip");
        check(parsed.enableFrostCorners == mod.enableFrostCorners, "enableFrostCorners round-trip");
        check(approx(parsed.frostIntensity, mod.frostIntensity, 1e-3f), "frostIntensity round-trip");
        check(parsed.enableGarlands == mod.enableGarlands, "enableGarlands round-trip");
        check(parsed.enableMountains == mod.enableMountains, "enableMountains round-trip");
        check(parsed.enableSantaSleigh == mod.enableSantaSleigh, "enableSantaSleigh round-trip");
        check(parsed.enableWindGusts == mod.enableWindGusts, "enableWindGusts round-trip");
        check(parsed.enableSparkles == mod.enableSparkles, "enableSparkles round-trip");
        check(parsed.targetFps == mod.targetFps, "targetFps round-trip");
        check(parsed.autoBatterySaver == mod.autoBatterySaver, "autoBatterySaver round-trip");
        check(parsed.enableFireplaceSound == mod.enableFireplaceSound, "enableFireplaceSound round-trip");
        check(parsed.enableShakeBells == mod.enableShakeBells, "enableShakeBells round-trip");
        check(parsed.soundVolume == mod.soundVolume, "soundVolume round-trip");

        // Clamping scene bounds & backwards compatibility
        AppConfig clamped = new AppConfig();
        clamped.scene = 99;
        clamped.clamp();
        check(clamped.scene == AppConfig.SCENE_TREE, "scene clamps upper bound to SCENE_TREE");
        clamped.scene = -5;
        clamped.clamp();
        check(clamped.scene == AppConfig.SCENE_FOREST, "scene clamps lower bound to SCENE_FOREST");

        AppConfig legacy = AppConfig.fromJsonString("{\"doubleTapBottomResets\": true, \"intensity\": 0.50, \"maxBottomPileFrac\": 0.22}");
        check(legacy.scene == AppConfig.SCENE_FOREST, "legacy JSON defaults scene to SCENE_FOREST");
        check(legacy.enableShakeBells, "legacy JSON defaults enableShakeBells to true");
        check(approx(legacy.intensity, 0.50f, 1e-3f), "legacy JSON with removed key still parses");
        check(approx(legacy.maxBottomPileFrac, 0.05f, 1e-4f), "legacy tall snowdrift clamps to thin <= 5% layer");

        float prev = -1.0f;
        for (int p = 0; p <= 3; p++) {
            AppConfig c = new AppConfig();
            c.applyPreset(p);
            check(c.intensity > prev, "preset intensity monotonically increases");
            prev = c.intensity;
        }
    }

    private static void testSnowSim3DPhysicsParallaxIdleAndTouch() {
        SnowSim3D sim = new SnowSim3D();
        AppConfig cfg = new AppConfig();
        cfg.intensity = 1.0f;
        cfg.maxBottomPileFrac = 0.05f;
        cfg.enableSantaSleigh = false;
        cfg.enableWindGusts = false;

        // Raised baseline clears Android nav bar without giant drifts
        check(SnowSim3D.PILE_BASE_FRAC >= 0.05f && SnowSim3D.PILE_BASE_FRAC <= 0.06f,
                "PILE_BASE_FRAC sits neatly above nav bar");

        // Verify 3D depth bounds and sparkle range [0..1]
        int sparkling = 0;
        int nonSparkling = 0;
        for (int i = 0; i < SnowSim3D.MAX_FLAKES; i++) {
            if (sim.isFlakeActive(i)) {
                float z = sim.getFlakeZ(i);
                check(z >= 0.37f && z <= 3.01f, "3D depth z within [0.38..3.0]");
                float sp = sim.getFlakeSparkle(i);
                check(sp >= 0.0f && sp <= 1.0f, "sparkle within [0..1]");
                if (sp > 0.72f) sparkling++;
                else nonSparkling++;
            }
        }
        check(sparkling > 0 && nonSparkling > 0, "sparkle splits flakes properly");

        // Parallax camera responds to phone tilt and launcher offset
        sim.step(0.05f, cfg, false, 0.8f, -0.4f, 0.9f);
        float camX1 = sim.getCamX();
        check(camX1 > 0.01f, "3D parallax camX shifts positively for positive tilt/offset");

        sim.step(0.5f, cfg, false, -0.8f, 0.4f, 0.1f);
        check(sim.getCamX() < camX1, "3D parallax camX moves smoothly toward negative tilt/offset");

        // Accumulate thin bottom layer for ~25s while active
        for (int i = 0; i < 600; i++) {
            if (i % 40 == 0) sim.notifyActivity();
            sim.step(1.0f / 24.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        }

        float volActive = sim.getTotalPileVolume();
        check(volActive > 0.5f, "bottom snow layer accumulates while active");
        for (int b = 0; b < SnowSim3D.PILE_BINS; b++) {
            check(sim.getPileHeight(b) <= 0.0501f, "bottom snow layer strictly capped at <= 5% screen height");
        }

        // Immediate clamping when maxBottomPileFrac decreases
        cfg.maxBottomPileFrac = 0.02f;
        sim.step(1.0f / 30.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        for (int b = 0; b < SnowSim3D.PILE_BINS; b++) {
            check(sim.getPileHeight(b) <= 0.0201f, "layer immediately clamped when maxBottomPileFrac decreases");
        }
        cfg.maxBottomPileFrac = 0.05f;

        // Idle timeout (>45s) stops snow accumulation
        for (int i = 0; i < 1000 && !sim.isIdleThrottled(); i++) {
            sim.step(1.0f / 20.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        }
        check(sim.isIdleThrottled(), "idle protection activates after 45s");
        float volAtIdleStart = sim.getTotalPileVolume();
        for (int i = 0; i < 600; i++) {
            sim.step(1.0f / 20.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        }
        float volAfterIdle = sim.getTotalPileVolume();
        check(volAfterIdle <= volAtIdleStart + 0.01f, "snow does not over-accumulate during idle");

        // Touch sweep & clear interaction in the raised snow layer zone (above nav bar)
        sim.notifyActivity();
        for (int i = 0; i < 120; i++) {
            sim.step(1.0f / 20.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        }
        float raisedTouchY = 1.0f - SnowSim3D.PILE_BASE_FRAC - 0.02f;
        float centerBefore = sim.getPileHeight(SnowSim3D.PILE_BINS / 2);
        sim.onTouch(0.5f, raisedTouchY, 0.8f, 0.0f, true, cfg);
        float centerAfterClear = sim.getPileHeight(SnowSim3D.PILE_BINS / 2);
        check(centerAfterClear < centerBefore, "touch clear in raised thin snow zone reduces height");

        sim.onTouch(0.25f, raisedTouchY, 1.2f, 0.0f, false, cfg);
        for (int b = 0; b < SnowSim3D.PILE_BINS; b++) {
            float h = sim.getPileHeight(b);
            check(!Float.isNaN(h) && h >= 0.0f && h <= cfg.maxBottomPileFrac + 1e-4f,
                    "layer remains valid after touch sweep");
        }

        // Dynamic flakeSize scaling in fillVertexBuffer(outData, cfg)
        float[] vertsSmall = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];
        float[] vertsLarge = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];
        cfg.flakeSize = 0.6f;
        int packedSmall = sim.fillVertexBuffer(vertsSmall, cfg);
        cfg.flakeSize = 1.8f;
        int packedLarge = sim.fillVertexBuffer(vertsLarge, cfg);
        check(packedSmall == sim.getActiveFlakeCount() && packedSmall > 40, "vertex packing count matches active flakes");
        check(packedLarge == packedSmall, "vertex count invariant under flakeSize change");
        for (int i = 0; i < packedSmall; i++) {
            float rSmall = vertsSmall[i * SnowSim3D.FLOATS_PER_FLAKE + 3];
            float rLarge = vertsLarge[i * SnowSim3D.FLOATS_PER_FLAKE + 3];
            check(rSmall > 0.0f && approx(rLarge / rSmall, 3.0f, 1e-3f),
                    "flakeSize dynamically scales packed vertex radius");
        }
        cfg.flakeSize = 1.0f;

        // Power save mode reduces active flake count
        int normalFlakes = sim.getActiveFlakeCount();
        for (int i = 0; i < 400; i++) {
            sim.step(1.0f / 20.0f, cfg, true, 0.0f, 0.0f, 0.5f);
        }
        check(sim.getActiveFlakeCount() < normalFlakes, "power save mode reduces flake count");

        // Reset snow initializes a smoothed thin snow layer (non-empty when maxBottomPileFrac > 0)
        sim.resetSnow(cfg);
        float starterVol = sim.getTotalPileVolume();
        check(starterVol > 0.05f && starterVol <= SnowSim3D.PILE_BINS * cfg.maxBottomPileFrac,
                "resetSnow seeds smoothed thin snow layer within cap");
    }

    private static void testTiltSnowRolling() {
        SnowSim3D sim = new SnowSim3D();
        AppConfig cfg = new AppConfig();
        cfg.intensity = 0.50f;
        cfg.maxBottomPileFrac = 0.04f;
        cfg.enable3dTilt = true;
        cfg.enableWindGusts = false;
        cfg.windStrength = 0.0f;
        cfg.enableSantaSleigh = false;

        sim.resetSnow(cfg);

        // Tilt right (tiltX > 0.5f): snow layer mass shifts downhill to the right
        for (int i = 0; i < 150; i++) {
            sim.step(1.0f / 30.0f, cfg, false, 0.85f, 0.0f, 0.5f);
        }
        float leftRightTilt = halfSum(sim, true);
        float rightRightTilt = halfSum(sim, false);
        check(rightRightTilt > leftRightTilt, "right tilt (tiltX > 0.5f) shifts snow mass to right");
        checkPileBounds(sim, cfg.maxBottomPileFrac);

        // Tilt left (tiltX < -0.5f): snow layer mass shifts downhill to the left
        for (int i = 0; i < 300; i++) {
            sim.step(1.0f / 30.0f, cfg, false, -0.85f, 0.0f, 0.5f);
        }
        float leftLeftTilt = halfSum(sim, true);
        float rightLeftTilt = halfSum(sim, false);
        check(leftLeftTilt > rightLeftTilt, "left tilt (tiltX < -0.5f) shifts snow mass to left");
        checkPileBounds(sim, cfg.maxBottomPileFrac);
    }

    private static float halfSum(SnowSim3D sim, boolean leftHalf) {
        int start = leftHalf ? 0 : SnowSim3D.PILE_BINS / 2;
        int end = leftHalf ? SnowSim3D.PILE_BINS / 2 : SnowSim3D.PILE_BINS;
        float sum = 0.0f;
        for (int b = start; b < end; b++) {
            sum += sim.getPileHeight(b);
        }
        return sum;
    }

    private static void checkPileBounds(SnowSim3D sim, float maxCap) {
        for (int b = 0; b < SnowSim3D.PILE_BINS; b++) {
            float h = sim.getPileHeight(b);
            check(!Float.isNaN(h) && !Float.isInfinite(h), "pile height finite");
            check(h >= 0.0f && h <= maxCap + 1e-5f, "pile height within [0, maxBottomPileFrac]");
        }
    }

    private static void testUpdateLogicManifestConfigStoreAndVersionAlignment() throws Exception {
        String sample = "{\n"
                + "  \"latest\": {\n"
                + "    \"versionCode\": 2,\n"
                + "    \"versionName\": \"1.2.0\",\n"
                + "    \"date\": \"2026-12-10\",\n"
                + "    \"apkUrl\": \"https://example.com/NewYearVibe-1.2.0.apk\",\n"
                + "    \"sha256\": \"abc123\",\n"
                + "    \"changelog\": \"New features\"\n"
                + "  },\n"
                + "  \"versions\": [\n"
                + "    {\"versionCode\": 2, \"versionName\": \"1.2.0\", \"date\": \"2026-12-10\", \"apkUrl\": \"https://example.com/v2.apk\", \"sha256\": \"abc123\", \"changelog\": \"v2\"},\n"
                + "    {\"versionCode\": 1, \"versionName\": \"1.1.0\", \"date\": \"2026-12-04\", \"apkUrl\": \"https://example.com/v1.apk\", \"sha256\": \"def456\", \"changelog\": \"v1\"}\n"
                + "  ]\n"
                + "}\n";
        UpdateLogic.ManifestInfo info = UpdateLogic.parseManifest(sample);
        check(info.latest != null && info.latest.versionCode == 2, "latest versionCode == 2");
        check("1.2.0".equals(info.latest.versionName), "latest versionName == 1.2.0");
        check(info.versions.size() == 2, "versions list size == 2");
        check(UpdateLogic.isNewer(2, 1), "isNewer(2, 1)");
        check(!UpdateLogic.isNewer(1, 1), "!isNewer(1, 1)");
        check(UpdateLogic.isOlder(1, 2), "isOlder(1, 2)");

        byte[] payload = "NewYearVibe".getBytes(StandardCharsets.UTF_8);
        String hex = UpdateLogic.sha256Hex(payload);
        check(hex.length() == 64, "sha256 hex length == 64");
        check(UpdateLogic.verifySha256(hex, hex.toUpperCase()), "sha256 case-insensitive verify");
        check(!UpdateLogic.verifySha256(hex, "0000"), "sha256 mismatch rejected");
        check(!UpdateLogic.verifySha256(hex, ""), "empty expected sha256 rejected");
        check(!UpdateLogic.verifySha256(hex, null), "null expected sha256 rejected");

        String spoof = "{\n"
                + "  \"latest\": {\n"
                + "    \"versionCode\": 3,\n"
                + "    \"versionName\": \"1.3.0\",\n"
                + "    \"date\": \"2026-12-20\",\n"
                + "    \"changelog\": \"Test \\\"sha256\\\": \\\"evil\\\", \\\"versionCode\\\": 999\",\n"
                + "    \"apkUrl\": \"https://example.com/v3.apk\",\n"
                + "    \"sha256\": \"goodsha3\"\n"
                + "  },\n"
                + "  \"versions\": []\n"
                + "}\n";
        UpdateLogic.ManifestInfo spoofInfo = UpdateLogic.parseManifest(spoof);
        check(spoofInfo.latest != null && spoofInfo.latest.versionCode == 3, "spoofed changelog ignored for versionCode");
        check("goodsha3".equals(spoofInfo.latest.sha256), "spoofed changelog ignored for sha256");

        if (Files.exists(Paths.get("android/version.json"))) {
            String realManifest = new String(Files.readAllBytes(Paths.get("android/version.json")), StandardCharsets.UTF_8);
            UpdateLogic.ManifestInfo realInfo = UpdateLogic.parseManifest(realManifest);
            check(realInfo.latest != null && realInfo.latest.versionCode == 5, "real android/version.json latest versionCode == 5");
            check("1.1.2".equals(realInfo.latest.versionName), "real android/version.json latest versionName == 1.1.2");
            check(realInfo.versions.size() >= 3, "real android/version.json lists v1.1.2, v1.1.1 and v1.1.0");
            check(realInfo.latest.sha256 != null && realInfo.latest.sha256.length() == 64,
                    "real android/version.json latest sha256 is 64 chars");

            if (Files.exists(Paths.get("android/AndroidManifest.xml"))) {
                String am = new String(Files.readAllBytes(Paths.get("android/AndroidManifest.xml")), StandardCharsets.UTF_8);
                check(am.contains("android:versionCode=\"" + realInfo.latest.versionCode + "\""),
                        "AndroidManifest versionCode matches version.json");
                check(am.contains("android:versionName=\"" + realInfo.latest.versionName + "\""),
                        "AndroidManifest versionName matches version.json");
            }
        }

        if (Files.exists(Paths.get("android/src/com/alexanderstarchenko/newyearvibe/ConfigStore.java"))) {
            String cs = new String(Files.readAllBytes(
                    Paths.get("android/src/com/alexanderstarchenko/newyearvibe/ConfigStore.java")), StandardCharsets.UTF_8);
            check(cs.contains("PREFS_NAME = \"newyearvibe_prefs\""), "ConfigStore PREFS_NAME present");
            check(cs.contains("KEY_CONFIG_JSON = \"config_json\""), "ConfigStore KEY_CONFIG_JSON present");
            check(cs.contains("KEY_RESET_SNOW_NONCE = \"reset_snow_nonce\""), "ConfigStore KEY_RESET_SNOW_NONCE present");
            check(cs.contains("BACKUP_FILENAME = \"NewYearVibe-settings-backup.json\""), "ConfigStore BACKUP_FILENAME present");
            check(!cs.contains("doubleTapBottomResets"), "ConfigStore must not reference doubleTapBottomResets");
            check(!cs.contains("KEY_SNAPSHOT_JSON"), "ConfigStore must not reference removed KEY_SNAPSHOT_JSON");
        }
    }

    private static void testZeroBottomPileLetsFlakesPassBottom() {
        SnowSim3D sim = new SnowSim3D();
        AppConfig cfg = new AppConfig();
        cfg.intensity = 0.70f;
        cfg.maxBottomPileFrac = 0.0f;
        cfg.enableWindGusts = false;
        cfg.windStrength = 0.0f;
        cfg.enable3dTilt = false;
        cfg.enableSantaSleigh = false;
        sim.resetSnow(cfg);

        float[] verts = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];
        boolean sawFlakeBelowScreen = false;
        for (int i = 0; i < 240; i++) {
            sim.step(1.0f / 30.0f, cfg, false, 0.0f, 0.0f, 0.5f);
            int n = sim.fillVertexBuffer(verts, cfg);
            for (int k = 0; k < n; k++) {
                float ndcY = verts[k * SnowSim3D.FLOATS_PER_FLAKE + 1];
                if (ndcY < -1.00f) {
                    sawFlakeBelowScreen = true;
                }
            }
        }
        check(sim.getTotalPileVolume() == 0.0f, "zero maxBottomPileFrac keeps pile empty");
        check(sawFlakeBelowScreen, "zero maxBottomPileFrac lets flakes pass below -1.0 NDC");
    }

    private static void testSplitDepthPacking() {
        SnowSim3D sim = new SnowSim3D();
        AppConfig cfg = new AppConfig();
        cfg.intensity = 0.75f;
        sim.resetSnow(cfg);
        for (int i = 0; i < 20; i++) {
            sim.step(1.0f / 30.0f, cfg, false, 0.1f, 0.0f, 0.5f);
        }
        float[] allVerts = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];
        float[] backVerts = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];
        float[] frontVerts = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];

        int all = sim.fillVertexBuffer(allVerts, cfg);
        int back = sim.fillVertexBufferRange(backVerts, cfg, 1.15f, 10.0f);
        int front = sim.fillVertexBufferRange(frontVerts, cfg, 0.0f, 1.15f);
        check(all > 40 && back > 0 && front > 0 && (back + front == all),
                "split snow range sums exactly to total packed vertices");

        float splitInvZ = 1.0f / 1.15f;
        for (int i = 0; i < back; i++) {
            float invZ = backVerts[i * SnowSim3D.FLOATS_PER_FLAKE + 2];
            check(invZ <= splitInvZ + 1e-4f, "back snow invZ <= 1/1.15");
        }
        for (int i = 0; i < front; i++) {
            float invZ = frontVerts[i * SnowSim3D.FLOATS_PER_FLAKE + 2];
            check(invZ >= splitInvZ - 1e-4f, "front snow invZ >= 1/1.15");
        }
    }

    private static void testShakeDetector() {
        ShakeDetector sd = new ShakeDetector();
        // 1. Static gravity & gentle tilt never trigger
        for (int i = 0; i < 25; i++) {
            check(sd.onRawAccelerometer(0.2f, 9.81f, 0.1f, 100L + i * 20L) == 0.0f,
                    "static gravity never triggers shake");
        }
        check(sd.onLinearAccel(1.5f, 1.0f, 0.5f, 800L) == 0.0f,
                "gentle tilt/motion never triggers shake");

        // 2. Back-and-forth / up-and-down reversal triggers bells cleanly
        sd.reset();
        check(sd.onLinearAccel(0.0f, 8.5f, 0.0f, 1000L) == 0.0f, "first swing primes detector");
        float ring1 = sd.onLinearAccel(0.0f, -8.5f, 0.0f, 1140L);
        check(ring1 > 0.45f && ring1 <= 1.0f, "opposing downward swing triggers shake bell");

        // 3. Cooldown prevents duplicate rapid triggers within 280ms
        check(sd.onLinearAccel(0.0f, 9.0f, 0.0f, 1250L) == 0.0f, "cooldown suppresses hit < 280ms");

        // 4. Subsequent opposing swing after cooldown retriggers
        float ring2 = sd.onLinearAccel(0.0f, -9.2f, 0.0f, 1520L);
        check(ring2 > 0.45f && ring2 <= 1.0f, "shake retriggers after cooldown");

        // 5. Raw accelerometer fallback warms up and triggers on shake
        sd.reset();
        for (int i = 0; i < 6; i++) {
            check(sd.onRawAccelerometer(0.0f, 9.81f, 0.0f, 2000L + i * 20L) == 0.0f,
                    "raw warmup ignores static gravity");
        }
        check(sd.onRawAccelerometer(9.5f, 9.81f, 0.0f, 2140L) == 0.0f, "raw first swing primes");
        float rawRing = sd.onRawAccelerometer(-10.5f, 9.81f, 0.0f, 2280L);
        check(rawRing > 0.45f, "raw opposing swing triggers shake bell");
    }

    public static void main(String[] args) throws Exception {
        testAppConfigDefaultsPresetsAndJson();
        testSnowSim3DPhysicsParallaxIdleAndTouch();
        testTiltSnowRolling();
        testZeroBottomPileLetsFlakesPassBottom();
        testSplitDepthPacking();
        testShakeDetector();
        testUpdateLogicManifestConfigStoreAndVersionAlignment();
        System.out.println("All NewYearVibe Android core tests passed!");
    }
}
