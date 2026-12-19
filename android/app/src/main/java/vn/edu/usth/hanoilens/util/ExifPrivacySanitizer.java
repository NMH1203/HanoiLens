package vn.edu.usth.hanoilens.util;

import androidx.annotation.NonNull;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Strips privacy-sensitive EXIF metadata (GPS coordinates, timestamps, device identifiers, and
 * XMP packets) from captured JPEG images on the client BEFORE computing the upload SHA-256 hash
 * and sending the file to object storage (SECURITY.md §5 &amp; §6 / Task T25).
 *
 * <p>{@link ExifInterface#TAG_ORIENTATION} is intentionally preserved so the backend T24 pipeline
 * and image viewers can rotate pixels upright cleanly.
 */
public final class ExifPrivacySanitizer {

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
     * Removes all sensitive GPS/device EXIF attributes from {@code photoFile} in place while
     * preserving {@link ExifInterface#TAG_ORIENTATION}. Must run BEFORE hashing/enqueuing the file.
     */
    public static void sanitize(@NonNull File photoFile) throws IOException {
        if (!photoFile.exists() || !photoFile.isFile()) {
            throw new IOException("Photo file does not exist.");
        }
        ExifInterface exif = new ExifInterface(photoFile);
        // TAG_ORIENTATION is intentionally excluded from SENSITIVE_TAGS so it is preserved as-is.
        for (String tag : SENSITIVE_TAGS) {
            exif.setAttribute(tag, null);
        }
        exif.saveAttributes();
    }
}
