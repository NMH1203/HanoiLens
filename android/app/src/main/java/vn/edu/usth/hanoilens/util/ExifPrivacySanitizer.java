package vn.edu.usth.hanoilens.util;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import androidx.annotation.NonNull;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Strips privacy-sensitive EXIF metadata (GPS coordinates, timestamps, device identifiers, XMP
 * packets, and vendor trailing blocks such as Samsung SEF) from captured JPEG images on the client
 * BEFORE computing the upload SHA-256 hash and sending the file to object storage
 * (SECURITY.md §5 &amp; §6 / Task T25).
 *
 * <p>{@link ExifInterface#TAG_ORIENTATION} is intentionally preserved so the backend T24 pipeline
 * and image viewers can rotate pixels upright cleanly.
 */
public final class ExifPrivacySanitizer {

    private static final int MAX_REENCODE_EDGE = 4096;
    private static final int JPEG_REENCODE_QUALITY = 92;

    public static final List<String> SENSITIVE_TAGS = Collections.unmodifiableList(Arrays.asList(
            // GPS & location tags
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_DEST_LATITUDE,
            ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
            ExifInterface.TAG_GPS_DEST_LONGITUDE,
            ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_SPEED_REF,
            // Device identity & user comment tags
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_BODY_SERIAL_NUMBER,
            ExifInterface.TAG_CAMERA_OWNER_NAME,
            ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_LENS_SERIAL_NUMBER,
            ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_IMAGE_UNIQUE_ID,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_XMP
    ));

    private ExifPrivacySanitizer() {
    }

    /**
     * Removes all sensitive GPS/device EXIF attributes and vendor trailing metadata from
     * {@code photoFile} in place while preserving {@link ExifInterface#TAG_ORIENTATION}.
     * Must run BEFORE hashing/enqueuing the file.
     */
    public static void sanitize(@NonNull File photoFile) throws IOException {
        if (!photoFile.exists() || !photoFile.isFile()) {
            throw new IOException("Photo file does not exist.");
        }
        ExifInterface originalExif = new ExifInterface(photoFile);
        String orientation = originalExif.getAttribute(ExifInterface.TAG_ORIENTATION);

        // Re-encode via Android Bitmap when available so Samsung SEF / UltraHDR trailers and
        // MakerNotes are completely removed and the output JPEG ends cleanly at EOI (FF D9).
        if (!tryReencodeCleanJpeg(photoFile, orientation)) {
            // JVM unit-test fallback where Android BitmapFactory is stubbed.
            for (String tag : SENSITIVE_TAGS) {
                originalExif.setAttribute(tag, null);
            }
            originalExif.saveAttributes();
        }
        stripTrailingBytesAfterJpegEoi(photoFile);
    }

    private static boolean tryReencodeCleanJpeg(@NonNull File photoFile, String orientation) throws IOException {
        Bitmap decoded = null;
        File tempFile = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(photoFile.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return false;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight);
            decoded = BitmapFactory.decodeFile(photoFile.getAbsolutePath(), opts);
            if (decoded == null) {
                return false;
            }

            tempFile = File.createTempFile("hanoilens_clean_", ".jpg", photoFile.getParentFile());
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                if (!decoded.compress(Bitmap.CompressFormat.JPEG, JPEG_REENCODE_QUALITY, fos)) {
                    return false;
                }
            }
            if (orientation != null && !orientation.isEmpty()) {
                ExifInterface cleanExif = new ExifInterface(tempFile);
                cleanExif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation);
                cleanExif.saveAttributes();
            }

            byte[] cleanBytes = Files.readAllBytes(tempFile.toPath());
            try (FileOutputStream out = new FileOutputStream(photoFile, false)) {
                out.write(cleanBytes);
            }
            return true;
        } catch (IOException ioEx) {
            throw ioEx;
        } catch (Throwable ignored) {
            // Android framework stubs throw RuntimeException in plain JVM unit tests.
            return false;
        } finally {
            if (decoded != null && !decoded.isRecycled()) {
                decoded.recycle();
            }
            if (tempFile != null && tempFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }
    }

    private static int computeSampleSize(int width, int height) {
        int sample = 1;
        while ((width / sample) > MAX_REENCODE_EDGE || (height / sample) > MAX_REENCODE_EDGE) {
            sample *= 2;
        }
        return sample;
    }

    /**
     * Trims any trailing vendor metadata (e.g. Samsung SEF/MotionPhoto trailer) after the primary
     * JPEG EOI marker ({@code FF D9}) so strict backend anti-polyglot validation accepts camera photos.
     */
    static void stripTrailingBytesAfterJpegEoi(@NonNull File photoFile) throws IOException {
        byte[] bytes = Files.readAllBytes(photoFile.toPath());
        int eoiEnd = findPrimaryJpegEoiEnd(bytes);
        if (eoiEnd > 0 && eoiEnd < bytes.length) {
            try (FileOutputStream out = new FileOutputStream(photoFile, false)) {
                out.write(bytes, 0, eoiEnd);
            }
        }
    }

    private static int findPrimaryJpegEoiEnd(byte[] bytes) {
        if (bytes.length < 4 || (bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8) {
            return -1;
        }
        int i = 2;
        while (i + 1 < bytes.length) {
            if ((bytes[i] & 0xFF) != 0xFF) {
                return -1;
            }
            while (i < bytes.length && (bytes[i] & 0xFF) == 0xFF) {
                i++;
            }
            if (i >= bytes.length) {
                return -1;
            }
            int marker = bytes[i++] & 0xFF;
            if (marker == 0xD9) {
                return i;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                continue;
            }
            if (i + 1 >= bytes.length) {
                return -1;
            }
            int segLen = ((bytes[i] & 0xFF) << 8) | (bytes[i + 1] & 0xFF);
            if (segLen < 2 || i + segLen > bytes.length) {
                return -1;
            }
            i += segLen;
            if (marker == 0xDA) {
                // Scan entropy-coded image data until the next non-stuffed, non-RST marker.
                while (i + 1 < bytes.length) {
                    if ((bytes[i] & 0xFF) == 0xFF) {
                        int next = bytes[i + 1] & 0xFF;
                        if (next == 0x00 || (next >= 0xD0 && next <= 0xD7) || next == 0xFF) {
                            i += (next == 0xFF) ? 1 : 2;
                            continue;
                        }
                        if (next == 0xD9) {
                            return i + 2;
                        }
                        // Another marker (e.g. progressive JPEG second SOS/DHT); resume marker loop.
                        break;
                    }
                    i++;
                }
            }
        }
        return -1;
    }
}
