import com.alexanderstarchenko.newyearvibe.AppConfig;
import com.alexanderstarchenko.newyearvibe.SnowSim3D;
import com.alexanderstarchenko.newyearvibe.UpdateLogic;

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
        check(approx(def.frostIntensity, 0.75f, 1e-4f), "default frostIntensity == 0.75");
        check(def.targetFps == 45, "default targetFps == 45");
        check(def.enable3dTilt, "default enable3dTilt == true");
        check(def.theme == 0, "default theme == 0");

        AppConfig mod = new AppConfig();
        mod.intensity = 0.92f;
        mod.windStrength = -0.45f;
        mod.flakeSize = 1.65f;
        mod.maxBottomPileFrac = 0.19f;
        mod.enable3dTilt = false;
        mod.depth3dStrength = 1.30f;
        mod.touchInteraction = false;
        mod.doubleTapBottomResets = false;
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
        mod.enableSleighBells = true;
        mod.soundVolume = 77;

        String json = mod.toJsonString();
        AppConfig parsed = AppConfig.fromJsonString(json);
        check(approx(parsed.intensity, mod.intensity, 1e-3f), "intensity round-trip");
        check(approx(parsed.windStrength, mod.windStrength, 1e-3f), "windStrength round-trip");
        check(approx(parsed.flakeSize, mod.flakeSize, 1e-3f), "flakeSize round-trip");
        check(approx(parsed.maxBottomPileFrac, mod.maxBottomPileFrac, 1e-3f), "maxBottomPileFrac round-trip");
        check(parsed.enable3dTilt == mod.enable3dTilt, "enable3dTilt round-trip");
        check(approx(parsed.depth3dStrength, mod.depth3dStrength, 1e-3f), "depth3dStrength round-trip");
        check(parsed.touchInteraction == mod.touchInteraction, "touchInteraction round-trip");
        check(parsed.doubleTapBottomResets == mod.doubleTapBottomResets, "doubleTapBottomResets round-trip");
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
        check(parsed.enableSleighBells == mod.enableSleighBells, "enableSleighBells round-trip");
        check(parsed.soundVolume == mod.soundVolume, "soundVolume round-trip");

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
        cfg.maxBottomPileFrac = 0.22f;
        cfg.enableSantaSleigh = false;
        cfg.enableWindGusts = false;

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

        // Accumulate bottom pile for ~25s while active
        for (int i = 0; i < 600; i++) {
            if (i % 40 == 0) sim.notifyActivity();
            sim.step(1.0f / 24.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        }

        float volActive = sim.getTotalPileVolume();
        check(volActive > 0.5f, "bottom snow drift accumulates while active");
        for (int b = 0; b < SnowSim3D.PILE_BINS; b++) {
            check(sim.getPileHeight(b) <= 0.2201f, "bottom drift strictly capped at <= 22% screen height");
        }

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

        // Touch sweep & clear interaction
        sim.notifyActivity();
        for (int i = 0; i < 100; i++) {
            sim.step(1.0f / 20.0f, cfg, false, 0.0f, 0.0f, 0.5f);
        }
        float centerBefore = sim.getPileHeight(SnowSim3D.PILE_BINS / 2);
        sim.onTouch(0.5f, 0.96f, 0.8f, 0.0f, true, cfg);
        float centerAfterClear = sim.getPileHeight(SnowSim3D.PILE_BINS / 2);
        check(centerAfterClear < centerBefore, "touch clear reduces snow height");

        // Vertex packing produces valid buffer entries
        float[] verts = new float[SnowSim3D.MAX_FLAKES * SnowSim3D.FLOATS_PER_FLAKE];
        int packed = sim.fillVertexBuffer(verts);
        check(packed == sim.getActiveFlakeCount() && packed > 40, "vertex packing count matches active flakes");

        // Power save mode reduces active flake count
        int normalFlakes = sim.getActiveFlakeCount();
        for (int i = 0; i < 400; i++) {
            sim.step(1.0f / 20.0f, cfg, true, 0.0f, 0.0f, 0.5f);
        }
        check(sim.getActiveFlakeCount() < normalFlakes, "power save mode reduces flake count");

        // Reset snow clears bottom pile completely
        sim.resetSnow(cfg);
        check(approx(sim.getTotalPileVolume(), 0.0f, 1e-5f), "resetSnow clears bottom pile");
    }

    private static void testUpdateLogicManifestAndSha256() throws Exception {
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

        if (Files.exists(Paths.get("android/version.json"))) {
            String realManifest = new String(Files.readAllBytes(Paths.get("android/version.json")), StandardCharsets.UTF_8);
            UpdateLogic.ManifestInfo realInfo = UpdateLogic.parseManifest(realManifest);
            check(realInfo.latest != null && realInfo.latest.versionCode >= 1, "real android/version.json valid");
            check(!realInfo.versions.isEmpty(), "real android/version.json has versions");
        }
    }

    public static void main(String[] args) throws Exception {
        testAppConfigDefaultsPresetsAndJson();
        testSnowSim3DPhysicsParallaxIdleAndTouch();
        testUpdateLogicManifestAndSha256();
        System.out.println("All NewYearVibe Android core tests passed!");
    }
}
