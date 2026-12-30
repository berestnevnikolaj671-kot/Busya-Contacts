package org.busya.contacts.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class VcfShareProvider extends ContentProvider {
    public static final String AUTHORITY = "org.busya.contacts.share";
    private static final long STALE_CACHE_MS = 30L * 60L * 1000L;

    public static void clearSharedCache(Context ctx) {
        if (ctx == null) return;
        File dir = new File(ctx.getCacheDir(), "shared_vcf");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                try {
                    f.delete();
                } catch (Exception ignored) {}
            }
        }
    }

    private static void pruneStaleCache(File dir) {
        long now = System.currentTimeMillis();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (now - f.lastModified() > STALE_CACHE_MS) {
                    try {
                        f.delete();
                    } catch (Exception ignored) {}
                }
            }
        }
    }

    private static String sanitizeBaseName(String fileName, String extWithDot, String fallbackBase) {
        String raw = fileName != null ? fileName : (fallbackBase + extWithDot);
        if (raw.toLowerCase(Locale.ROOT).endsWith(extWithDot)) {
            raw = raw.substring(0, raw.length() - extWithDot.length());
        }
        String safeBase = raw.replaceAll("[^\\p{L}\\p{N}._ -]", "_")
                .replace("..", "_")
                .trim();
        if (safeBase.isEmpty() || safeBase.replace("_", "").trim().isEmpty()) {
            safeBase = fallbackBase;
        }
        return safeBase + extWithDot;
    }

    public static Uri writeSharedVcf(Context ctx, String fileName, String vcfContent) throws Exception {
        File dir = new File(ctx.getCacheDir(), "shared_vcf");
        if (!dir.exists()) dir.mkdirs();
        pruneStaleCache(dir);

        String safeName = sanitizeBaseName(fileName, ".vcf", "contact");
        File out = new File(dir, safeName);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(vcfContent.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        }

        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(safeName)
                .build();
    }

    public static Uri writeSharedPng(Context ctx, String fileName, Bitmap bitmap) throws Exception {
        File dir = new File(ctx.getCacheDir(), "shared_vcf");
        if (!dir.exists()) dir.mkdirs();
        pruneStaleCache(dir);

        String safeName = sanitizeBaseName(fileName, ".png", "business_card");
        File out = new File(dir, safeName);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
        }

        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(safeName)
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("..") || name.contains("/")) name = "contact.vcf";
        File f = new File(new File(getContext().getCacheDir(), "shared_vcf"), name);
        String[] cols = projection != null ? projection : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor mc = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = name;
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.exists() ? f.length() : 0L;
        }
        mc.addRow(row);
        return mc;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri != null ? uri.getLastPathSegment() : null;
        if (name != null) {
            String low = name.toLowerCase(Locale.ROOT);
            if (low.endsWith(".png")) return "image/png";
            if (low.endsWith(".csv")) return "text/csv";
        }
        return "text/x-vcard";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("..") || name.contains("/")) throw new FileNotFoundException();
        File f = new File(new File(getContext().getCacheDir(), "shared_vcf"), name);
        if (!f.exists()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
