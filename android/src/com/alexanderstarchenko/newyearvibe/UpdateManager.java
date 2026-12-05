package com.alexanderstarchenko.newyearvibe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class UpdateManager {
    public static final String VERSION_MANIFEST_URL =
            "https://raw.githubusercontent.com/AlexanderStarchenko/New-Year-Vibe/main/android/version.json";

    public interface ManifestCallback {
        void onSuccess(UpdateLogic.ManifestInfo manifest, int localCode, String localName);
        void onError(String message);
    }

    public interface ProgressCallback {
        void onProgress(int percent, String status);
        void onComplete(String message);
        void onError(String message);
    }

    public static final class LocalBackup {
        public File file;
        public String name;
        public long sizeBytes;
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile File pendingInstallApk;

    private UpdateManager() {
    }

    @SuppressWarnings("deprecation")
    public static int getInstalledVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 5;
        }
    }

    public static String getInstalledVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.1.2";
        } catch (PackageManager.NameNotFoundException e) {
            return "1.1.2";
        }
    }

    public static void checkForUpdates(Context ctx, ManifestCallback cb) {
        final Context appCtx = ctx.getApplicationContext();
        final int localCode = getInstalledVersionCode(appCtx);
        final String localName = getInstalledVersionName(appCtx);

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = URI.create(VERSION_MANIFEST_URL + "?t=" + System.currentTimeMillis()).toURL();
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(12000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("Cache-Control", "no-cache");

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    postError(cb, "Сервер вернул код " + code);
                    return;
                }

                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                try (InputStream in = conn.getInputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                    }
                }
                String json = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                UpdateLogic.ManifestInfo info = UpdateLogic.parseManifest(json);
                MAIN.post(() -> cb.onSuccess(info, localCode, localName));
            } catch (Throwable t) {
                postError(cb, "Не удалось проверить обновления: " + t.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "NYVUpdateCheck").start();
    }

    private static void postError(ManifestCallback cb, String msg) {
        MAIN.post(() -> cb.onError(msg));
    }

    public static File backupCurrentApk(Context ctx) {
        BackupOutcome outcome = backupCurrentApkInternal(ctx);
        return outcome.localFile;
    }

    public static boolean backupCurrentApkToStorage(Context ctx) {
        BackupOutcome outcome = backupCurrentApkInternal(ctx);
        return outcome.localFile != null || outcome.exportedDownloads;
    }

    private static final class BackupOutcome {
        File localFile;
        boolean exportedDownloads;
    }

    private static BackupOutcome backupCurrentApkInternal(Context ctx) {
        BackupOutcome outcome = new BackupOutcome();
        String sourcePath = ctx.getApplicationInfo().sourceDir;
        if (sourcePath == null) return outcome;
        File srcFile = new File(sourcePath);
        if (!srcFile.isFile()) return outcome;

        String verName = getInstalledVersionName(ctx);
        int verCode = getInstalledVersionCode(ctx);
        String name = "NewYearVibe-v" + verName + "-c" + verCode + ".apk";

        // 1. Copy to app's internal/external backups dir
        File backupsDir = ctx.getExternalFilesDir("backups");
        File outBackup = null;
        if (backupsDir != null) {
            if (!backupsDir.exists()) backupsDir.mkdirs();
            outBackup = new File(backupsDir, name);
            try {
                copyFile(srcFile, outBackup);
            } catch (IOException ignored) {
                outBackup = null;
            }
        }
        outcome.localFile = outBackup;

        // 2. Also export to Downloads/NewYearVibe so it survives uninstall!
        outcome.exportedDownloads = exportApkToDownloads(ctx, srcFile, "NewYearVibe-v" + verName + "-backup.apk");
        ConfigStore.exportSettingsToDownloads(ctx, ConfigStore.load(ctx));
        return outcome;
    }

    public static List<LocalBackup> listLocalBackups(Context ctx) {
        List<LocalBackup> res = new ArrayList<>();
        File dir = ctx.getExternalFilesDir("backups");
        if (dir == null || !dir.isDirectory()) return res;
        File[] files = dir.listFiles((d, n) -> n.endsWith(".apk"));
        if (files == null) return res;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File f : files) {
            LocalBackup b = new LocalBackup();
            b.file = f;
            b.name = f.getName();
            b.sizeBytes = f.length();
            res.add(b);
        }
        return res;
    }

    public static void downloadAndInstallUpdate(Activity activity, UpdateLogic.ReleaseEntry entry,
                                                ProgressCallback cb) {
        if (entry == null || entry.apkUrl.isEmpty()) {
            cb.onError("Некорректная ссылка на обновление.");
            return;
        }

        new Thread(() -> {
            try {
                MAIN.post(() -> cb.onProgress(5, "Сохранение резервной копии текущей версии..."));
                backupCurrentApk(activity);

                File updatesDir = new File(activity.getCacheDir(), "updates");
                if (!updatesDir.exists()) updatesDir.mkdirs();
                String fileName = "NewYearVibe-v" + entry.versionName + "-c" + entry.versionCode + ".apk";
                File targetApk = new File(updatesDir, fileName);

                String actualSha = downloadFileWithSha256(entry.apkUrl, targetApk, pct ->
                        MAIN.post(() -> cb.onProgress(10 + (int) (pct * 0.85f),
                                "Загрузка обновления (" + pct + "%)...")));

                if (!UpdateLogic.verifySha256(actualSha, entry.sha256)) {
                    targetApk.delete();
                    MAIN.post(() -> cb.onError("Ошибка проверки контрольной суммы SHA-256."));
                    return;
                }

                MAIN.post(() -> {
                    cb.onProgress(100, "Готово к установке");
                    launchApkInstaller(activity, targetApk, cb);
                });
            } catch (Throwable t) {
                MAIN.post(() -> cb.onError("Ошибка загрузки: " + t.getMessage()));
            }
        }, "NYVUpdateDownload").start();
    }

    public static void resumePendingInstallIfAllowed(Activity activity) {
        File pending = pendingInstallApk;
        if (pending == null || !pending.isFile() || activity == null
                || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallApk = null;
            launchApkInstaller(activity, pending, null);
        }
    }

    public static void launchApkInstaller(Activity activity, File apkFile, ProgressCallback cb) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallApk = apkFile;
            new AlertDialog.Builder(activity)
                    .setTitle("Разрешение на установку")
                    .setMessage("Чтобы обновить New Year Vibe поверх текущей версии, разрешите установку из этого источника в настройках Android — сразу после возврата установка продолжится автоматически.")
                    .setPositiveButton("Открыть настройки", (d, w) -> {
                        try {
                            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(intent);
                        } catch (Throwable ignored) {
                        }
                    })
                    .setNegativeButton("Отмена", (d, w) -> pendingInstallApk = null)
                    .show();
            if (cb != null) cb.onComplete("Требуется разрешение на установку из этого источника.");
            return;
        }

        try {
            pendingInstallApk = null;
            Uri contentUri = ApkFileProvider.getUriForFile(activity, apkFile);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(contentUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
            if (cb != null) cb.onComplete("Запущен установщик Android поверх текущей версии.");
        } catch (Throwable t) {
            if (cb != null) cb.onError("Не удалось открыть установщик: " + t.getMessage());
        }
    }

    public static void prepareRollbackFromRemote(Activity activity, UpdateLogic.ReleaseEntry entry,
                                                 ProgressCallback cb) {
        if (entry == null || entry.apkUrl.isEmpty()) {
            cb.onError("Ссылка на выбранную версию недоступна.");
            return;
        }

        new Thread(() -> {
            try {
                MAIN.post(() -> cb.onProgress(5, "Сохранение ваших настроек..."));
                ConfigStore.exportSettingsToDownloads(activity, ConfigStore.load(activity));

                File cacheDir = new File(activity.getCacheDir(), "updates");
                if (!cacheDir.exists()) cacheDir.mkdirs();
                String dlName = "NewYearVibe-v" + entry.versionName + "-rollback.apk";
                File tempApk = new File(cacheDir, dlName);

                String sha = downloadFileWithSha256(entry.apkUrl, tempApk, pct ->
                        MAIN.post(() -> cb.onProgress(10 + (int) (pct * 0.85f),
                                "Загрузка версии v" + entry.versionName + " (" + pct + "%)...")));

                if (!UpdateLogic.verifySha256(sha, entry.sha256)) {
                    tempApk.delete();
                    MAIN.post(() -> cb.onError("Не совпала контрольная сумма SHA-256 для выбранной версии."));
                    return;
                }

                boolean exported = exportApkToDownloads(activity, tempApk, dlName);
                File localFallback = null;
                if (!exported) {
                    File backupsDir = activity.getExternalFilesDir("backups");
                    if (backupsDir != null) {
                        if (!backupsDir.exists()) backupsDir.mkdirs();
                        localFallback = new File(backupsDir, dlName);
                        copyFile(tempApk, localFallback);
                    }
                }
                tempApk.delete();

                final File savedFallback = localFallback;
                MAIN.post(() -> {
                    cb.onProgress(100, "Версия подготовлена");
                    showGuidedRollbackDialog(activity, "v" + entry.versionName, dlName, exported, savedFallback);
                    cb.onComplete(exported
                            ? ("Файл отката сохранён в Загрузки/NewYearVibe/" + dlName)
                            : ("Файл отката сохранён: " + (savedFallback != null ? savedFallback.getAbsolutePath() : dlName)));
                });
            } catch (Throwable t) {
                MAIN.post(() -> cb.onError("Не удалось подготовить откат: " + t.getMessage()));
            }
        }, "NYVRollbackDownload").start();
    }

    public static void prepareRollbackFromLocalBackup(Activity activity, LocalBackup backup, ProgressCallback cb) {
        if (backup == null || backup.file == null || !backup.file.isFile()) {
            cb.onError("Файл резервной копии не найден.");
            return;
        }
        ConfigStore.exportSettingsToDownloads(activity, ConfigStore.load(activity));
        String dlName = backup.name;
        boolean exported = exportApkToDownloads(activity, backup.file, dlName);
        showGuidedRollbackDialog(activity, backup.name, dlName, exported, backup.file);
        cb.onComplete(exported
                ? ("Копия сохранена в Загрузки/NewYearVibe/" + dlName)
                : ("Копия сохранена в " + backup.file.getAbsolutePath()));
    }

    private static void showGuidedRollbackDialog(Activity activity, String label, String fileName,
                                                 boolean inDownloads, File localFile) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        String location = inDownloads
                ? "Загрузки/NewYearVibe/" + fileName
                : (localFile != null ? localFile.getAbsolutePath() : ("папка резервных копий приложения (" + fileName + ")"));

        new AlertDialog.Builder(activity)
                .setTitle("Откат на версию " + label)
                .setMessage(
                        "Система Android запрещает устанавливать более старую версию прямо поверх новой.\n\n" +
                        "1. Ваши текущие настройки сохранены в Загрузки/NewYearVibe/" + ConfigStore.BACKUP_FILENAME + ".\n" +
                        "2. Установочный файл сохранён в:\n" + location + "\n\n" +
                        "Нажмите «Удалить текущую версию», затем установите сохранённый APK из «Загрузок» и в нём нажмите «Восстановить настройки из Загрузок»."
                )
                .setPositiveButton("Удалить текущую версию", (d, w) -> {
                    try {
                        Intent uninstall = new Intent(Intent.ACTION_DELETE,
                                Uri.parse("package:" + activity.getPackageName()));
                        activity.startActivity(uninstall);
                    } catch (Throwable ignored) {
                    }
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private interface PctListener {
        void onPct(int pct);
    }

    private static String downloadFileWithSha256(String urlStr, File dest, PctListener pctListener)
            throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = URI.create(urlStr).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }

            long total = conn.getContentLengthLong();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            long received = 0L;
            int lastPct = -1;

            try (InputStream in = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(dest)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    md.update(buf, 0, n);
                    received += n;
                    if (total > 0) {
                        int pct = (int) Math.min(100L, (received * 100L) / total);
                        if (pct != lastPct) {
                            lastPct = pct;
                            pctListener.onPct(pct);
                        }
                    }
                }
                fos.flush();
            }

            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xFF;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean exportApkToDownloads(Context ctx, File srcFile, String displayName) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentResolver cr = ctx.getContentResolver();
                Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                String[] proj = {MediaStore.Downloads._ID};
                try (Cursor c = cr.query(collection, proj, MediaStore.Downloads.DISPLAY_NAME + "=?",
                        new String[]{displayName}, null)) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            Uri existing = Uri.withAppendedPath(collection, String.valueOf(c.getLong(0)));
                            cr.delete(existing, null, null);
                        }
                    }
                } catch (Throwable ignored) {
                }

                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, displayName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NewYearVibe");
                Uri item = cr.insert(collection, cv);
                if (item != null) {
                    try (InputStream in = new FileInputStream(srcFile);
                         OutputStream out = cr.openOutputStream(item, "w")) {
                        if (out != null) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                out.write(buf, 0, n);
                            }
                            out.flush();
                            return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
    }
}
