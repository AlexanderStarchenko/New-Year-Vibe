package com.alexanderstarchenko.newyearvibe;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class ConfigStore {
    public static final String PREFS_NAME = "newyearvibe_prefs";
    public static final String KEY_CONFIG_JSON = "config_json";
    public static final String KEY_SNAPSHOT_JSON = "snapshot_json";
    public static final String KEY_RESET_SNOW_NONCE = "reset_snow_nonce";
    public static final String BACKUP_FILENAME = "NewYearVibe-settings-backup.json";

    private ConfigStore() {
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static AppConfig load(Context ctx) {
        String json = prefs(ctx).getString(KEY_CONFIG_JSON, null);
        return AppConfig.fromJsonString(json);
    }

    public static void save(Context ctx, AppConfig cfg) {
        if (cfg == null) return;
        prefs(ctx).edit().putString(KEY_CONFIG_JSON, cfg.toJsonString()).apply();
    }

    public static void triggerResetSnow(Context ctx) {
        SharedPreferences p = prefs(ctx);
        long next = p.getLong(KEY_RESET_SNOW_NONCE, 0L) + 1L;
        p.edit().putLong(KEY_RESET_SNOW_NONCE, next).apply();
    }

    public static void saveSnapshot(Context ctx, AppConfig cfg) {
        if (cfg == null) return;
        prefs(ctx).edit().putString(KEY_SNAPSHOT_JSON, cfg.toJsonString()).apply();
    }

    public static boolean hasSnapshot(Context ctx) {
        String s = prefs(ctx).getString(KEY_SNAPSHOT_JSON, null);
        return s != null && !s.trim().isEmpty();
    }

    public static AppConfig restoreSnapshot(Context ctx) {
        String s = prefs(ctx).getString(KEY_SNAPSHOT_JSON, null);
        if (s == null || s.trim().isEmpty()) return null;
        AppConfig restored = AppConfig.fromJsonString(s);
        save(ctx, restored);
        return restored;
    }

    public static AppConfig resetToDefaults(Context ctx) {
        AppConfig def = new AppConfig();
        save(ctx, def);
        return def;
    }

    public static boolean exportSettingsToDownloads(Context ctx, AppConfig cfg) {
        if (cfg == null) return false;
        byte[] bytes = cfg.toJsonString().getBytes(StandardCharsets.UTF_8);

        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                Uri existing = findDownloadUri(cr, BACKUP_FILENAME);
                if (existing != null) {
                    try {
                        cr.delete(existing, null, null);
                    } catch (Throwable ignored) {
                    }
                }
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, BACKUP_FILENAME);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NewYearVibe");
                Uri item = cr.insert(collection, cv);
                if (item != null) {
                    try (OutputStream out = cr.openOutputStream(item, "w")) {
                        if (out != null) {
                            out.write(bytes);
                            out.flush();
                            return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        try {
            File dir = new File(ctx.getExternalFilesDir("backups"), "");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, BACKUP_FILENAME);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(bytes);
                fos.flush();
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static AppConfig importSettingsFromDownloads(Context ctx) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                Uri uri = findDownloadUri(cr, BACKUP_FILENAME);
                if (uri != null) {
                    try (InputStream in = cr.openInputStream(uri)) {
                        String json = readUtf8(in);
                        if (json != null && !json.trim().isEmpty()) {
                            AppConfig cfg = AppConfig.fromJsonString(json);
                            save(ctx, cfg);
                            return cfg;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        try {
            File f = new File(ctx.getExternalFilesDir("backups"), BACKUP_FILENAME);
            if (f.exists()) {
                try (FileInputStream fis = new FileInputStream(f)) {
                    String json = readUtf8(fis);
                    if (json != null && !json.trim().isEmpty()) {
                        AppConfig cfg = AppConfig.fromJsonString(json);
                        save(ctx, cfg);
                        return cfg;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Uri findDownloadUri(ContentResolver cr, String displayName) {
        if (Build.VERSION.SDK_INT < 29) return null;
        String[] proj = {MediaStore.Downloads._ID};
        String sel = MediaStore.Downloads.DISPLAY_NAME + "=?";
        try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel,
                new String[]{displayName}, MediaStore.Downloads.DATE_MODIFIED + " DESC")) {
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(0);
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String readUtf8(InputStream in) {
        if (in == null) return null;
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }
}
