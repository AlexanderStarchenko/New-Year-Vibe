package com.alexanderstarchenko.newyearvibe;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

public final class ApkFileProvider extends ContentProvider {
    public static final String AUTHORITY = "com.alexanderstarchenko.newyearvibe.apkprovider";

    public static Uri getUriForFile(Context ctx, File file) {
        String folder = "updates";
        File backupsDir = ctx.getExternalFilesDir("backups");
        if (backupsDir != null && file.getAbsolutePath().startsWith(backupsDir.getAbsolutePath())) {
            folder = "backups";
        }
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(folder)
                .appendPath(file.getName())
                .build();
    }

    private File resolveAllowedFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) throw new FileNotFoundException("Invalid URI");
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2) throw new FileNotFoundException("Invalid path");

        String rootName = segs.get(0);
        String fileName = segs.get(1);
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")
                || !fileName.endsWith(".apk")) {
            throw new FileNotFoundException("Disallowed filename");
        }

        File rootDir;
        if ("updates".equals(rootName)) {
            rootDir = new File(ctx.getCacheDir(), "updates");
        } else if ("backups".equals(rootName)) {
            rootDir = ctx.getExternalFilesDir("backups");
        } else {
            throw new FileNotFoundException("Unknown root");
        }
        if (rootDir == null) throw new FileNotFoundException("Missing root dir");

        try {
            File target = new File(rootDir, fileName);
            String rootCanon = rootDir.getCanonicalPath();
            String targetCanon = target.getCanonicalPath();
            if (!targetCanon.startsWith(rootCanon + File.separator) || !target.isFile()) {
                throw new FileNotFoundException("File not found");
            }
            return target;
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f;
        try {
            f = resolveAllowedFile(uri);
        } catch (FileNotFoundException e) {
            return null;
        }

        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("Read-only provider");
        }
        File f = resolveAllowedFile(uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only");
    }
}
