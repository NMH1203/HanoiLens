package vn.edu.usth.hanoilens.modules.media.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configurable upload and image decoding limits to defend against oversized uploads
 * and decompression bombs (SECURITY.md TM-3.3, Task T23).
 */
@ConfigurationProperties(prefix = "hanoilens.media")
public class MediaProperties {

    public static final long DEFAULT_MAX_FILE_BYTES = 26_214_400L; // 25 MB (matches V4 ck_upload_sessions_size)
    public static final int DEFAULT_MAX_WIDTH = 10_000;
    public static final int DEFAULT_MAX_HEIGHT = 10_000;
    public static final long DEFAULT_MAX_PIXELS = 40_000_000L; // 40 MP

    private long maxFileBytes = DEFAULT_MAX_FILE_BYTES;
    private int maxWidth = DEFAULT_MAX_WIDTH;
    private int maxHeight = DEFAULT_MAX_HEIGHT;
    private long maxPixels = DEFAULT_MAX_PIXELS;

    public long getMaxFileBytes() {
        return maxFileBytes;
    }

    public void setMaxFileBytes(long maxFileBytes) {
        if (maxFileBytes <= 0 || maxFileBytes > DEFAULT_MAX_FILE_BYTES) {
            throw new IllegalArgumentException(
                    "maxFileBytes must be between 1 and " + DEFAULT_MAX_FILE_BYTES + " bytes.");
        }
        this.maxFileBytes = maxFileBytes;
    }

    public int getMaxWidth() {
        return maxWidth;
    }

    public void setMaxWidth(int maxWidth) {
        if (maxWidth <= 0) {
            throw new IllegalArgumentException("maxWidth must be positive.");
        }
        this.maxWidth = maxWidth;
    }

    public int getMaxHeight() {
        return maxHeight;
    }

    public void setMaxHeight(int maxHeight) {
        if (maxHeight <= 0) {
            throw new IllegalArgumentException("maxHeight must be positive.");
        }
        this.maxHeight = maxHeight;
    }

    public long getMaxPixels() {
        return maxPixels;
    }

    public void setMaxPixels(long maxPixels) {
        if (maxPixels <= 0) {
            throw new IllegalArgumentException("maxPixels must be positive.");
        }
        this.maxPixels = maxPixels;
    }
}
