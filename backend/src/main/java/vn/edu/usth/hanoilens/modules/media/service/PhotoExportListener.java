package vn.edu.usth.hanoilens.modules.media.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaAsyncConfig;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.service.JourneyStampRenderer.RenderSpec;

/**
 * Asynchronously renders watermarked photo exports after {@link PhotoExportRequested} commits
 * (or via {@link PhotoExportRecoveryService}), stores the EXIF-stripped JPEG under a claim-scoped
 * {@code photos/{userId}/exports/{exportId}-{claimToken}.jpg} key without touching the immutable original,
 * and transitions {@code photo_exports.status} to {@code READY}/{@code FAILED} (Task T40).
 */
@Component
@ConditionalOnProperty(
        name = "hanoilens.media.async-processing-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class PhotoExportListener {

    public static final String CODE_SOURCE_NOT_FOUND = "OBJECT_NOT_FOUND";
    public static final String CODE_EXPORT_RENDER_FAILED = "EXPORT_RENDER_FAILED";

    private static final Logger log = LoggerFactory.getLogger(PhotoExportListener.class);

    private final PhotoExportStateService stateService;
    private final S3StorageAdapter storageAdapter;
    private final MediaProperties mediaProperties;
    private final JourneyStampRenderer renderer;

    public PhotoExportListener(
            PhotoExportStateService stateService,
            S3StorageAdapter storageAdapter,
            MediaProperties mediaProperties,
            JourneyStampRenderer renderer) {
        this.stateService = stateService;
        this.storageAdapter = storageAdapter;
        this.mediaProperties = mediaProperties;
        this.renderer = renderer;
    }

    @Async(MediaAsyncConfig.MEDIA_TASK_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPhotoExportRequested(PhotoExportRequested event) {
        if (event == null || event.exportId() == null) {
            return;
        }
        processExport(
                event.exportId(),
                event.userId(),
                event.sourceAssetUrl(),
                new RenderSpec(
                        event.stampStyle(),
                        event.fields(),
                        event.locationDisplay(),
                        event.capturedAt(),
                        event.weatherText(),
                        event.quality()));
    }

    @Async(MediaAsyncConfig.MEDIA_TASK_EXECUTOR)
    public void processExportAsync(
            UUID exportId,
            UUID userId,
            String sourceAssetUrl,
            String stampStyle,
            List<String> fields,
            String locationDisplay,
            Instant capturedAt,
            String weatherText,
            int quality) {
        processExport(
                exportId,
                userId,
                sourceAssetUrl,
                new RenderSpec(stampStyle, fields, locationDisplay, capturedAt, weatherText, quality));
    }

    void processExport(UUID exportId, UUID userId, String sourceAssetUrl, RenderSpec spec) {
        if (exportId == null) {
            return;
        }
        UUID token = UUID.randomUUID();
        if (!stateService.markProcessingIfPending(exportId, token)) {
            return;
        }

        String exportKey = buildExportKey(userId, exportId, token);
        boolean uploaded = false;
        try {
            String sourceKey = storageAdapter.extractObjectKey(sourceAssetUrl).orElse(null);
            if (sourceKey == null || sourceKey.isBlank()) {
                stateService.markFailed(exportId, token, CODE_SOURCE_NOT_FOUND);
                log.warn("Photo export failed (invalid source URI): exportId={} errorCode={}",
                        exportId, CODE_SOURCE_NOT_FOUND);
                return;
            }

            Optional<byte[]> sourceBytes = storageAdapter.getObjectBytes(
                    sourceKey, mediaProperties.getMaxFileBytes());
            if (sourceBytes.isEmpty()) {
                stateService.markFailed(exportId, token, CODE_SOURCE_NOT_FOUND);
                log.warn("Photo export failed (source missing): exportId={} errorCode={}",
                        exportId, CODE_SOURCE_NOT_FOUND);
                return;
            }

            byte[] renderedJpeg = renderer.render(sourceBytes.get(), spec);

            if (!stateService.isClaimedBy(exportId, token)) {
                return;
            }

            storageAdapter.putObjectBytes(exportKey, renderedJpeg, JourneyStampRenderer.OUTPUT_CONTENT_TYPE);
            uploaded = true;

            boolean transitioned = stateService.markReady(
                    exportId,
                    token,
                    storageAdapter.getStorageUri(exportKey),
                    Instant.now());
            if (!transitioned) {
                bestEffortDelete(exportId, exportKey);
                log.info("Photo export deleted or reclaimed before READY; cleaned up export asset: exportId={}",
                        exportId);
            }
        } catch (ImageValidationException ex) {
            if (uploaded) {
                bestEffortDelete(exportId, exportKey);
            }
            stateService.markFailed(exportId, token, ex.getErrorCode());
            log.warn("Photo export rejected by validation: exportId={} errorCode={}",
                    exportId, ex.getErrorCode());
        } catch (RuntimeException ex) {
            if (uploaded) {
                bestEffortDelete(exportId, exportKey);
            }
            stateService.markFailed(exportId, token, CODE_EXPORT_RENDER_FAILED);
            log.error("Async photo export failed: exportId={} errorCode={} exception={}",
                    exportId, CODE_EXPORT_RENDER_FAILED, ex.getClass().getSimpleName());
        }
    }

    private void bestEffortDelete(UUID exportId, String key) {
        try {
            storageAdapter.deleteObject(key);
        } catch (RuntimeException cleanupEx) {
            log.warn("Best-effort cleanup of exported asset failed: exportId={} exception={}",
                    exportId, cleanupEx.getClass().getSimpleName());
        }
    }

    static String buildExportKey(UUID userId, UUID exportId, UUID claimToken) {
        return String.format("photos/%s/exports/%s-%s.jpg", userId, exportId, claimToken);
    }
}
