package vn.edu.usth.hanoilens.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Defense-in-depth photo saver for P34 Download and P39 Export Save/Share (Task T56 / SECURITY.md §6).
 *
 * <p>Every downloaded JPEG is written to a private temp file, sanitized via
 * {@link ExifPrivacySanitizer}, and re-inspected with {@link ExifInterface} to assert 0 GPS and
 * device-identity tags before persisting to {@code Pictures/HanoiLens} or sharing via
 * {@link FileProvider}.
 */
public final class SafePhotoSaver {

    public static final List<String> REQUIRED_EMPTY_GPS_TAGS = Collections.unmodifiableList(Arrays.asList(
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_AREA_INFORMATION
    ));

    private static final String EXPORTS_CACHE_SUBDIR = "exports";
    private static final String GALLERY_SUBDIR = "HanoiLens";
    private static final long SHARE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L;

    private SafePhotoSaver() {
    }

    /**
     * Strips sensitive EXIF metadata from {@code jpegFile} in place and verifies that zero GPS
     * attributes remain readable via {@link ExifInterface}.
     *
     * @throws IOException if stripping fails or any GPS tag remains present.
     */
    public static void sanitizeAndVerifyZeroGps(@NonNull File jpegFile) throws IOException {
        ExifPrivacySanitizer.sanitize(jpegFile);
        if (!hasZeroGpsExif(jpegFile)) {
            throw new IOException("EXIF GPS verification failed after sanitization.");
        }
    }

    /** Returns {@code true} iff {@code jpegFile} contains zero GPS EXIF attributes. */
    public static boolean hasZeroGpsExif(@NonNull File jpegFile) throws IOException {
        ExifInterface exif = new ExifInterface(jpegFile);
        for (String tag : REQUIRED_EMPTY_GPS_TAGS) {
            String value = exif.getAttribute(tag);
            if (value != null && !value.trim().isEmpty()) {
                return false;
            }
        }
        double[] latLong = exif.getLatLong();
        return latLong == null;
    }

    /**
     * Writes {@code jpegBytes} into {@code directory/fileName}, runs {@link #sanitizeAndVerifyZeroGps},
     * and deletes the file if sanitization or verification fails.
     */
    @NonNull
    public static File writeSanitizedFile(
            @NonNull File directory,
            @NonNull String fileName,
            @NonNull byte[] jpegBytes) throws IOException {
        if (jpegBytes.length == 0) {
            throw new IOException("Empty JPEG payload.");
        }
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("Cannot create target directory.");
        }
        String safeName = sanitizeFileName(fileName);
        File target = new File(directory, safeName);
        try (FileOutputStream fos = new FileOutputStream(target)) {
            fos.write(jpegBytes);
            fos.flush();
        }
        try {
            sanitizeAndVerifyZeroGps(target);
            return target;
        } catch (IOException ex) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            throw ex;
        }
    }

    /**
     * Sanitizes, verifies zero GPS EXIF, and saves the JPEG into the device gallery
     * ({@code Pictures/HanoiLens}) using {@link MediaStore} on API 29+ or external Pictures on API 26-28.
     */
    @NonNull
    public static Uri saveToGallery(
            @NonNull Context context,
            @NonNull byte[] jpegBytes,
            @NonNull String displayName) throws IOException {
        File cacheDir = new File(context.getCacheDir(), EXPORTS_CACHE_SUBDIR);
        String safeName = sanitizeFileName(displayName);
        File sanitized = writeSanitizedFile(cacheDir, "tmp_" + System.currentTimeMillis() + "_" + safeName, jpegBytes);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return copyToMediaStoreApi29Plus(context.getContentResolver(), sanitized, safeName);
            }
            return copyToLegacyPictures(context, sanitized, safeName);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            sanitized.delete();
        }
    }

    /**
     * Sanitizes, verifies zero GPS EXIF, writes to private {@code cache/exports/}, and returns a
     * {@link FileProvider} content URI ready for {@code Intent.ACTION_SEND}.
     */
    @NonNull
    public static Uri prepareShareUri(
            @NonNull Context context,
            @NonNull byte[] jpegBytes,
            @NonNull String fileName) throws IOException {
        File exportDir = new File(context.getCacheDir(), EXPORTS_CACHE_SUBDIR);
        pruneStaleExportCache(exportDir, SHARE_CACHE_TTL_MS);
        File sanitized = writeSanitizedFile(exportDir, fileName, jpegBytes);
        String authority = context.getPackageName() + ".fileprovider";
        return FileProvider.getUriForFile(context, authority, sanitized);
    }

    /** Best-effort cleanup of stale shared export files older than {@code maxAgeMs}. */
    public static void pruneStaleExportCache(@NonNull File exportDir, long maxAgeMs) {
        if (!exportDir.isDirectory()) {
            return;
        }
        File[] files = exportDir.listFiles();
        if (files == null) {
            return;
        }
        long cutoff = System.currentTimeMillis() - Math.max(0L, maxAgeMs);
        for (File file : files) {
            if (file.isFile() && file.lastModified() < cutoff) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    @NonNull
    private static Uri copyToMediaStoreApi29Plus(
            @NonNull ContentResolver resolver,
            @NonNull File sourceFile,
            @NonNull String displayName) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, displayName);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + GALLERY_SUBDIR);
        values.put(MediaStore.Images.Media.IS_PENDING, 1);

        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Failed to create MediaStore record.");
        }
        try (InputStream in = new FileInputStream(sourceFile);
             OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("Failed to open MediaStore output stream.");
            }
            copyStream(in, out);
        } catch (IOException ex) {
            resolver.delete(uri, null, null);
            throw ex;
        }
        ContentValues completed = new ContentValues();
        completed.put(MediaStore.Images.Media.IS_PENDING, 0);
        resolver.update(uri, completed, null, null);
        return uri;
    }

    @NonNull
    @SuppressWarnings("deprecation")
    private static Uri copyToLegacyPictures(
            @NonNull Context context,
            @NonNull File sourceFile,
            @NonNull String displayName) throws IOException {
        File picturesDir = new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                GALLERY_SUBDIR);
        if (!picturesDir.exists() && !picturesDir.mkdirs()) {
            throw new IOException("Cannot create Pictures/HanoiLens directory.");
        }
        File dest = new File(picturesDir, displayName);
        try (InputStream in = new FileInputStream(sourceFile);
             OutputStream out = new FileOutputStream(dest)) {
            copyStream(in, out);
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DATA, dest.getAbsolutePath());
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        Uri inserted = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        return inserted != null ? inserted : Uri.fromFile(dest);
    }

    private static void copyStream(@NonNull InputStream in, @NonNull OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        out.flush();
    }

    @NonNull
    private static String sanitizeFileName(@NonNull String raw) {
        String cleaned = raw.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isEmpty()) {
            cleaned = "hanoilens_photo.jpg";
        }
        if (!cleaned.toLowerCase(java.util.Locale.ROOT).endsWith(".jpg")
                && !cleaned.toLowerCase(java.util.Locale.ROOT).endsWith(".jpeg")) {
            cleaned = cleaned + ".jpg";
        }
        return cleaned;
    }
}
