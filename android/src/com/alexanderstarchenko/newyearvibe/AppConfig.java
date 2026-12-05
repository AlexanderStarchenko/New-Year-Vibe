package com.alexanderstarchenko.newyearvibe;

import java.util.Locale;

public final class AppConfig {
    public static final int SCENE_FOREST = 0;
    public static final int SCENE_TREE = 1;

    public int scene = SCENE_FOREST;
    public boolean showTreeBody = false;
    public float intensity = 0.60f;
    public float windStrength = 0.15f;
    public float flakeSize = 1.0f;
    public float maxBottomPileFrac = 0.03f;

    public boolean enable3dTilt = true;
    public float depth3dStrength = 0.85f;
    public boolean touchInteraction = true;

    public int theme = 0; // 0 = ClassicWinter, 1 = NorthernLights, 2 = GoldenHoliday
    public boolean enableFrostCorners = true;
    public float frostIntensity = 0.75f;
    public boolean enableGarlands = true;
    public boolean enableMountains = true;
    public boolean enableSantaSleigh = true;
    public boolean enableWindGusts = true;
    public boolean enableSparkles = true;

    public int targetFps = 45; // 30, 45, 60
    public boolean autoBatterySaver = true;

    public boolean enableFireplaceSound = false;
    public boolean enableShakeBells = true;
    public int soundVolume = 35;

    public AppConfig() {
    }

    public AppConfig copy() {
        AppConfig c = new AppConfig();
        c.scene = scene;
        c.showTreeBody = showTreeBody;
        c.intensity = intensity;
        c.windStrength = windStrength;
        c.flakeSize = flakeSize;
        c.maxBottomPileFrac = maxBottomPileFrac;
        c.enable3dTilt = enable3dTilt;
        c.depth3dStrength = depth3dStrength;
        c.touchInteraction = touchInteraction;
        c.theme = theme;
        c.enableFrostCorners = enableFrostCorners;
        c.frostIntensity = frostIntensity;
        c.enableGarlands = enableGarlands;
        c.enableMountains = enableMountains;
        c.enableSantaSleigh = enableSantaSleigh;
        c.enableWindGusts = enableWindGusts;
        c.enableSparkles = enableSparkles;
        c.targetFps = targetFps;
        c.autoBatterySaver = autoBatterySaver;
        c.enableFireplaceSound = enableFireplaceSound;
        c.enableShakeBells = enableShakeBells;
        c.soundVolume = soundVolume;
        return c;
    }

    public void clamp() {
        scene = Math.max(SCENE_FOREST, Math.min(SCENE_TREE, scene));
        intensity = clampF(intensity, 0.05f, 1.0f);
        windStrength = clampF(windStrength, -1.0f, 1.0f);
        flakeSize = clampF(flakeSize, 0.5f, 2.0f);
        maxBottomPileFrac = clampF(maxBottomPileFrac, 0.0f, 0.05f);
        depth3dStrength = clampF(depth3dStrength, 0.0f, 1.5f);
        theme = Math.max(0, Math.min(2, theme));
        frostIntensity = clampF(frostIntensity, 0.0f, 1.0f);
        if (targetFps <= 35) targetFps = 30;
        else if (targetFps <= 52) targetFps = 45;
        else targetFps = 60;
        soundVolume = Math.max(0, Math.min(100, soundVolume));
    }

    public void applyPreset(int presetIndex) {
        switch (presetIndex) {
            case 0: // Light
                intensity = 0.25f;
                windStrength = 0.05f;
                flakeSize = 0.85f;
                break;
            case 1: // Cozy
                intensity = 0.60f;
                windStrength = 0.15f;
                flakeSize = 1.0f;
                break;
            case 2: // Heavy
                intensity = 0.82f;
                windStrength = 0.30f;
                flakeSize = 1.15f;
                break;
            case 3: // Blizzard
                intensity = 1.0f;
                windStrength = 0.65f;
                flakeSize = 1.25f;
                break;
            default:
                applyPreset(1);
                break;
        }
        clamp();
    }

    public String toJsonString() {
        clamp();
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\n");
        appendInt(sb, "scene", scene, true);
        appendBool(sb, "showTreeBody", showTreeBody, true);
        appendFloat(sb, "intensity", intensity, true);
        appendFloat(sb, "windStrength", windStrength, true);
        appendFloat(sb, "flakeSize", flakeSize, true);
        appendFloat(sb, "maxBottomPileFrac", maxBottomPileFrac, true);
        appendBool(sb, "enable3dTilt", enable3dTilt, true);
        appendFloat(sb, "depth3dStrength", depth3dStrength, true);
        appendBool(sb, "touchInteraction", touchInteraction, true);
        appendInt(sb, "theme", theme, true);
        appendBool(sb, "enableFrostCorners", enableFrostCorners, true);
        appendFloat(sb, "frostIntensity", frostIntensity, true);
        appendBool(sb, "enableGarlands", enableGarlands, true);
        appendBool(sb, "enableMountains", enableMountains, true);
        appendBool(sb, "enableSantaSleigh", enableSantaSleigh, true);
        appendBool(sb, "enableWindGusts", enableWindGusts, true);
        appendBool(sb, "enableSparkles", enableSparkles, true);
        appendInt(sb, "targetFps", targetFps, true);
        appendBool(sb, "autoBatterySaver", autoBatterySaver, true);
        appendBool(sb, "enableFireplaceSound", enableFireplaceSound, true);
        appendBool(sb, "enableShakeBells", enableShakeBells, true);
        appendInt(sb, "soundVolume", soundVolume, false);
        sb.append("}\n");
        return sb.toString();
    }

    public static AppConfig fromJsonString(String json) {
        AppConfig cfg = new AppConfig();
        if (json == null || json.trim().isEmpty()) {
            return cfg;
        }
        String trimmed = json.trim();
        if (trimmed.startsWith("{")) trimmed = trimmed.substring(1);
        if (trimmed.endsWith("}")) trimmed = trimmed.substring(0, trimmed.length() - 1);

        String[] lines = trimmed.split(",");
        for (String entry : lines) {
            int colon = entry.indexOf(':');
            if (colon <= 0) continue;
            String key = stripQuotes(entry.substring(0, colon).trim());
            String val = stripQuotes(entry.substring(colon + 1).trim());
            if ("scene".equals(key)) cfg.scene = parseInt(val, cfg.scene);
            else if ("showTreeBody".equals(key)) cfg.showTreeBody = parseBool(val, cfg.showTreeBody);
            else if ("intensity".equals(key)) cfg.intensity = parseFloat(val, cfg.intensity);
            else if ("windStrength".equals(key)) cfg.windStrength = parseFloat(val, cfg.windStrength);
            else if ("flakeSize".equals(key)) cfg.flakeSize = parseFloat(val, cfg.flakeSize);
            else if ("maxBottomPileFrac".equals(key)) cfg.maxBottomPileFrac = parseFloat(val, cfg.maxBottomPileFrac);
            else if ("enable3dTilt".equals(key)) cfg.enable3dTilt = parseBool(val, cfg.enable3dTilt);
            else if ("depth3dStrength".equals(key)) cfg.depth3dStrength = parseFloat(val, cfg.depth3dStrength);
            else if ("touchInteraction".equals(key)) cfg.touchInteraction = parseBool(val, cfg.touchInteraction);
            else if ("theme".equals(key)) cfg.theme = parseInt(val, cfg.theme);
            else if ("enableFrostCorners".equals(key)) cfg.enableFrostCorners = parseBool(val, cfg.enableFrostCorners);
            else if ("frostIntensity".equals(key)) cfg.frostIntensity = parseFloat(val, cfg.frostIntensity);
            else if ("enableGarlands".equals(key)) cfg.enableGarlands = parseBool(val, cfg.enableGarlands);
            else if ("enableMountains".equals(key)) cfg.enableMountains = parseBool(val, cfg.enableMountains);
            else if ("enableSantaSleigh".equals(key)) cfg.enableSantaSleigh = parseBool(val, cfg.enableSantaSleigh);
            else if ("enableWindGusts".equals(key)) cfg.enableWindGusts = parseBool(val, cfg.enableWindGusts);
            else if ("enableSparkles".equals(key)) cfg.enableSparkles = parseBool(val, cfg.enableSparkles);
            else if ("targetFps".equals(key)) cfg.targetFps = parseInt(val, cfg.targetFps);
            else if ("autoBatterySaver".equals(key)) cfg.autoBatterySaver = parseBool(val, cfg.autoBatterySaver);
            else if ("enableFireplaceSound".equals(key)) cfg.enableFireplaceSound = parseBool(val, cfg.enableFireplaceSound);
            else if ("enableShakeBells".equals(key)) cfg.enableShakeBells = parseBool(val, cfg.enableShakeBells);
            else if ("soundVolume".equals(key)) cfg.soundVolume = parseInt(val, cfg.soundVolume);
        }
        cfg.clamp();
        return cfg;
    }

    private static void appendFloat(StringBuilder sb, String k, float v, boolean comma) {
        sb.append("  \"").append(k).append("\": ").append(String.format(Locale.US, "%.4f", v));
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void appendBool(StringBuilder sb, String k, boolean v, boolean comma) {
        sb.append("  \"").append(k).append("\": ").append(v ? "true" : "false");
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static void appendInt(StringBuilder sb, String k, int v, boolean comma) {
        sb.append("  \"").append(k).append("\": ").append(v);
        if (comma) sb.append(',');
        sb.append('\n');
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }

    private static float parseFloat(String s, float fb) {
        try {
            return Float.parseFloat(s);
        } catch (NumberFormatException e) {
            return fb;
        }
    }

    private static int parseInt(String s, int fb) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fb;
        }
    }

    private static boolean parseBool(String s, boolean fb) {
        if ("true".equalsIgnoreCase(s) || "1".equals(s)) return true;
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) return false;
        return fb;
    }

    private static float clampF(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
