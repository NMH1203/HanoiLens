package vn.edu.usth.hanoilens.modules.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import vn.edu.usth.hanoilens.modules.media.PhotoUploaded;
import vn.edu.usth.hanoilens.modules.media.PhotoValidated;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.controller.MediaExceptionHandler;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.shared.ErrorResponse;

@ExtendWith(MockitoExtension.class)
class PhotoUploadValidationListenerTest {

    @Mock
    private PhotoRepository photos;

    @Mock
    private S3StorageAdapter storageAdapter;

    @Mock
    private ApplicationEventPublisher events;

    private MediaProperties mediaProperties;
    private PhotoUploadValidationListener listener;

    private UUID photoId;
    private UUID uploadSessionId;
    private UUID userId;
    private UUID visitId;
    private UUID destinationId;
    private String objectKey;

    @BeforeEach
    void setUp() {
        mediaProperties = new MediaProperties();
        ImageValidationService validationService = new ImageValidationService(mediaProperties);
        listener = new PhotoUploadValidationListener(
                photos, storageAdapter, mediaProperties, validationService, events);

        photoId = UUID.randomUUID();
        uploadSessionId = UUID.randomUUID();
        userId = UUID.randomUUID();
        visitId = UUID.randomUUID();
        destinationId = UUID.randomUUID();
        objectKey = "photos/" + userId + "/2026/12/" + UUID.randomUUID() + ".jpg";
    }

    @Test
    @DisplayName("Valid JPEG passes bounded read + validator, stays PROCESSING, and emits PhotoValidated downstream")
    void onPhotoUploaded_validJpeg_emitsPhotoValidated() throws IOException {
        byte[] jpeg = createSampleImageBytes("jpeg", 90, 60);
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", jpeg.length);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.of(jpeg));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_PROCESSING);
        assertThat(photo.getProcessingErrorCode()).isNull();
        verify(photos, never()).save(any());
        verify(storageAdapter, never()).deleteObject(any());

        ArgumentCaptor<PhotoValidated> captor = ArgumentCaptor.forClass(PhotoValidated.class);
        verify(events).publishEvent(captor.capture());
        PhotoValidated published = captor.getValue();
        assertThat(published.photoId()).isEqualTo(photoId);
        assertThat(published.objectKey()).isEqualTo(objectKey);
        assertThat(published.detectedContentType()).isEqualTo("image/jpeg");
        assertThat(published.width()).isEqualTo(90);
        assertThat(published.height()).isEqualTo(60);
    }

    @Test
    @DisplayName("Disguised shell script marks photo FAILED (UNSUPPORTED_MEDIA_TYPE) and blocks downstream processing")
    void onPhotoUploaded_disguisedScript_marksFailed() {
        byte[] script = "#!/bin/sh\nrm -rf /\n".getBytes(StandardCharsets.UTF_8);
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", script.length);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.of(script));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE);
        verify(photos).save(photo);
        verify(storageAdapter).deleteObject(objectKey);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("MIME mismatch (PNG bytes declared as image/jpeg) marks photo FAILED (UNSUPPORTED_MEDIA_TYPE)")
    void onPhotoUploaded_mimeMismatch_marksFailed() throws IOException {
        byte[] png = createSampleImageBytes("png", 40, 40);
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", png.length);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.of(png));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE);
        verify(photos).save(photo);
        verify(storageAdapter).deleteObject(objectKey);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Truncated JPEG marks photo FAILED (INVALID_IMAGE) and blocks downstream processing")
    void onPhotoUploaded_truncatedJpeg_marksFailed() throws IOException {
        byte[] validJpeg = createSampleImageBytes("jpeg", 100, 80);
        byte[] truncated = Arrays.copyOf(validJpeg, validJpeg.length / 2);
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", truncated.length);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.of(truncated));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(ImageValidationException.CODE_INVALID_IMAGE);
        verify(photos).save(photo);
        verify(storageAdapter).deleteObject(objectKey);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("PNG decompression bomb (20000x20000) marks photo FAILED (IMAGE_DIMENSIONS_EXCEEDED) without OOM")
    void onPhotoUploaded_decompressionBomb_marksFailed() {
        byte[] bomb = buildMinimalPngHeader(20_000, 20_000);
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/png", bomb.length);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.of(bomb));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(ImageValidationException.CODE_IMAGE_DIMENSIONS_EXCEEDED);
        verify(photos).save(photo);
        verify(storageAdapter).deleteObject(objectKey);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Bounded S3 read TOO_LARGE rejection marks photo FAILED (TOO_LARGE) and does not throw")
    void onPhotoUploaded_oversizedObject_marksFailed() {
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", mediaProperties.getMaxFileBytes() + 1);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenThrow(ImageValidationException.tooLarge("Exceeded limit."));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(ImageValidationException.CODE_TOO_LARGE);
        verify(photos).save(photo);
        verify(storageAdapter).deleteObject(objectKey);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Missing object in storage marks photo FAILED (OBJECT_NOT_FOUND) and skips deleteObject")
    void onPhotoUploaded_missingObject_marksFailed() {
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", 1024);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.empty());

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(PhotoUploadValidationListener.CODE_OBJECT_NOT_FOUND);
        verify(photos).save(photo);
        verify(storageAdapter, never()).deleteObject(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Best-effort S3 delete failure still keeps photo marked FAILED without throwing")
    void onPhotoUploaded_deleteFailureDoesNotPreventMarkingFailed() {
        byte[] script = "#!/bin/sh\nrm -rf /\n".getBytes(StandardCharsets.UTF_8);
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", script.length);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenReturn(Optional.of(script));
        doThrow(new RuntimeException("S3 unavailable")).when(storageAdapter).deleteObject(objectKey);

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE);
        verify(photos).save(photo);
        verify(storageAdapter).deleteObject(objectKey);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Storage read I/O error marks photo FAILED (STORAGE_READ_FAILED) instead of swallowing or throwing 500")
    void onPhotoUploaded_storageReadError_marksFailed() {
        Photo photo = processingPhoto();
        PhotoUploaded event = photoUploaded("image/jpeg", 1024);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));
        when(storageAdapter.getObjectBytes(objectKey, mediaProperties.getMaxFileBytes()))
                .thenThrow(new UncheckedIOException(new IOException("connection reset")));

        listener.onPhotoUploaded(event);

        assertThat(photo.getProcessingStatus()).isEqualTo(Photo.STATUS_FAILED);
        assertThat(photo.getProcessingErrorCode()).isEqualTo(PhotoUploadValidationListener.CODE_STORAGE_READ_FAILED);
        verify(photos).save(photo);
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Already FAILED photo is skipped idempotently without re-reading S3 or emitting events")
    void onPhotoUploaded_alreadyFailed_skipsProcessing() {
        Photo photo = processingPhoto();
        photo.markFailed(ImageValidationException.CODE_INVALID_IMAGE);
        PhotoUploaded event = photoUploaded("image/jpeg", 1024);

        when(photos.findById(photoId)).thenReturn(Optional.of(photo));

        listener.onPhotoUploaded(event);

        verify(storageAdapter, never()).getObjectBytes(any(), any(Long.class));
        verify(photos, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("MediaExceptionHandler maps ImageValidationException codes to 413/415/422, never 500 INTERNAL_ERROR")
    void mediaExceptionHandler_mapsEveryValidationErrorCodeConsistently() {
        MediaExceptionHandler handler = new MediaExceptionHandler();

        ResponseEntity<ErrorResponse> tooLarge = handler.handleImageValidation(
                ImageValidationException.tooLarge("raw internal detail"));
        assertThat(tooLarge.getStatusCode().value()).isEqualTo(413);
        assertThat(tooLarge.getBody().error().code()).isEqualTo("TOO_LARGE");

        ResponseEntity<ErrorResponse> unsupported = handler.handleImageValidation(
                ImageValidationException.unsupportedMediaType("raw internal detail"));
        assertThat(unsupported.getStatusCode().value()).isEqualTo(415);
        assertThat(unsupported.getBody().error().code()).isEqualTo("UNSUPPORTED_MEDIA_TYPE");

        ResponseEntity<ErrorResponse> dimensions = handler.handleImageValidation(
                ImageValidationException.dimensionsExceeded("raw internal detail"));
        assertThat(dimensions.getStatusCode().value()).isEqualTo(422);
        assertThat(dimensions.getBody().error().code()).isEqualTo("IMAGE_DIMENSIONS_EXCEEDED");

        ResponseEntity<ErrorResponse> invalid = handler.handleImageValidation(
                ImageValidationException.invalidImage("raw internal detail"));
        assertThat(invalid.getStatusCode().value()).isEqualTo(422);
        assertThat(invalid.getBody().error().code()).isEqualTo("INVALID_IMAGE");
    }

    private Photo processingPhoto() {
        return new Photo(
                photoId,
                userId,
                visitId,
                destinationId,
                null,
                "s3://hanoilens-media/" + objectKey,
                Instant.now(),
                "DESTINATION",
                Photo.STATUS_PROCESSING
        );
    }

    private PhotoUploaded photoUploaded(String contentType, long sizeBytes) {
        return new PhotoUploaded(
                photoId,
                uploadSessionId,
                userId,
                visitId,
                destinationId,
                objectKey,
                contentType,
                sizeBytes,
                Instant.now(),
                "DESTINATION"
        );
    }

    private static byte[] createSampleImageBytes(String format, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(40, 120, 200));
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).isTrue();
        return out.toByteArray();
    }

    private static byte[] buildMinimalPngHeader(int width, int height) {
        byte[] signature = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] chunkType = {'I', 'H', 'D', 'R'};
        ByteBuffer ihdrData = ByteBuffer.allocate(13);
        ihdrData.putInt(width);
        ihdrData.putInt(height);
        ihdrData.put((byte) 8);
        ihdrData.put((byte) 2);
        ihdrData.put((byte) 0);
        ihdrData.put((byte) 0);
        ihdrData.put((byte) 0);
        byte[] dataBytes = ihdrData.array();

        CRC32 crc = new CRC32();
        crc.update(chunkType);
        crc.update(dataBytes);

        ByteBuffer png = ByteBuffer.allocate(signature.length + 4 + 4 + dataBytes.length + 4);
        png.put(signature);
        png.putInt(dataBytes.length);
        png.put(chunkType);
        png.put(dataBytes);
        png.putInt((int) crc.getValue());
        return png.array();
    }
}
