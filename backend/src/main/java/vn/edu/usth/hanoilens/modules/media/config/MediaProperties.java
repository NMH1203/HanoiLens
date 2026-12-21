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
    public static final int DEFAULT_THUMBNAIL_MAX_EDGE = 400;
    public static final int DEFAULT_PREVIEW_MAX_EDGE = 1_280;
    public static final float DEFAULT_JPEG_QUALITY = 0.85f;
    public static final String DEFAULT_PUBLIC_ASSET_BASE_URL = "https://cdn.hanoilens.vn/media";

    private long maxFileBytes = DEFAULT_MAX_FILE_BYTES;
    private int maxWidth = DEFAULT_MAX_WIDTH;
    private int maxHeight = DEFAULT_MAX_HEIGHT;
    private long maxPixels = DEFAULT_MAX_PIXELS;
    private int thumbnailMaxEdge = DEFAULT_THUMBNAIL_MAX_EDGE;
    private int previewMaxEdge = DEFAULT_PREVIEW_MAX_EDGE;
    private float jpegQuality = DEFAULT_JPEG_QUALITY;
    private boolean asyncProcessingEnabled = true;
    private String publicAssetBaseUrl = DEFAULT_PUBLIC_ASSET_BASE_URL;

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

    public int getThumbnailMaxEdge() {
        return thumbnailMaxEdge;
    }

    public void setThumbnailMaxEdge(int thumbnailMaxEdge) {
        if (thumbnailMaxEdge <= 0) {
            throw new IllegalArgumentException("thumbnailMaxEdge must be positive.");
        }
        this.thumbnailMaxEdge = thumbnailMaxEdge;
    }

    public int getPreviewMaxEdge() {
        return previewMaxEdge;
    }

    public void setPreviewMaxEdge(int previewMaxEdge) {
        if (previewMaxEdge <= 0) {
            throw new IllegalArgumentException("previewMaxEdge must be positive.");
        }
        this.previewMaxEdge = previewMaxEdge;
    }

    public float getJpegQuality() {
        return jpegQuality;
    }

    public void setJpegQuality(float jpegQuality) {
        if (jpegQuality <= 0.0f || jpegQuality > 1.0f) {
            throw new IllegalArgumentException("jpegQuality must be in (0.0, 1.0].");
        }
        this.jpegQuality = jpegQuality;
    }

    public boolean isAsyncProcessingEnabled() {
        return asyncProcessingEnabled;
    }

    public void setAsyncProcessingEnabled(boolean asyncProcessingEnabled) {
        this.asyncProcessingEnabled = asyncProcessingEnabled;
    }

    public String getPublicAssetBaseUrl() {
        return publicAssetBaseUrl;
    }

    public void setPublicAssetBaseUrl(String publicAssetBaseUrl) {
        if (publicAssetBaseUrl == null || publicAssetBaseUrl.isBlank()) {
            this.publicAssetBaseUrl = DEFAULT_PUBLIC_ASSET_BASE_URL;
        } else {
            String trimmed = publicAssetBaseUrl.trim();
            this.publicAssetBaseUrl = trimmed.endsWith("/")
                    ? trimmed.substring(0, trimmed.length() - 1)
                    : trimmed;
        }
    }
}
