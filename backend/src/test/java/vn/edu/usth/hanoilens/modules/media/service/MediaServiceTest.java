package vn.edu.usth.hanoilens.modules.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.media.PhotoUploaded;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CompleteUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CreateUploadRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.UploadSessionResponse;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.UploadSession;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.UploadSessionRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.VisitRef;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

@ExtendWith(MockitoExtension.class)
class MediaServiceTest {

    private static final String SHA256_BASE64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Mock
    private VisitApi visitApi;

    @Mock
    private DestinationApi destinationApi;

    @Mock
    private UploadSessionRepository uploadSessions;

    @Mock
    private PhotoRepository photos;

    @Mock
    private S3StorageAdapter storageAdapter;

    @Mock
    private ApplicationEventPublisher events;

    private S3Properties properties;
    private MediaProperties mediaProperties;
    private MediaService mediaService;

    private final UUID userId = UUID.randomUUID();
    private final UUID visitId = UUID.randomUUID();
    private final UUID destinationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        properties = new S3Properties();
        properties.setBucket("hanoilens-media");
        properties.setPresignedExpiryMinutes(10);
        mediaProperties = new MediaProperties();
        mediaService = new MediaService(
                visitApi,
                destinationApi,
                uploadSessions,
                photos,
                storageAdapter,
                properties,
                mediaProperties,
                new PhotoLocationPolicy(),
                events);
    }

    @Test
    @DisplayName("TM-3.1/TM-3.2: Create upload generates server key and presigned PUT URL")
    void createUpload_success() {
        VisitRef visit = new VisitRef(visitId, userId, destinationId, "ACTIVE", "DESTINATION");
        when(visitApi.findOwnedVisit(userId, visitId)).thenReturn(Optional.of(visit));
        when(storageAdapter.generatePresignedPutUrl(any(), eq("image/jpeg"), eq(SHA256_BASE64), any(Duration.class)))
                .thenReturn("http://10.0.2.2:9000/presigned-put-url");

        CreateUploadRequest request = new CreateUploadRequest(
                visitId,
                "my_hanoi_photo.jpg",
                "image/jpeg",
                1024L * 1024L,
                SHA256_BASE64,
                Instant.now(),
                LocationPrecision.DESTINATION
        );

        UploadSessionResponse response = mediaService.createUpload(userId, request);

        assertThat(response).isNotNull();
        assertThat(response.uploadId()).isNotNull();
        assertThat(response.uploadUrl()).isEqualTo("http://10.0.2.2:9000/presigned-put-url");
        assertThat(response.method()).isEqualTo("PUT");
        assertThat(response.requiredHeaders()).containsEntry("Content-Type", "image/jpeg");
        assertThat(response.requiredHeaders()).containsEntry("x-amz-checksum-sha256", SHA256_BASE64);

        ArgumentCaptor<UploadSession> sessionCaptor = ArgumentCaptor.forClass(UploadSession.class);
        verify(uploadSessions).save(sessionCaptor.capture());
        UploadSession saved = sessionCaptor.getValue();

        assertThat(saved.getUserId()).isEqualTo(userId);
        assertThat(saved.getVisitId()).isEqualTo(visitId);
        // Server generated key should NOT equal client filename (Path traversal defense TM-3.2)
        assertThat(saved.getObjectKey()).doesNotContain("my_hanoi_photo.jpg");
        assertThat(saved.getObjectKey()).startsWith("photos/" + userId + "/");
        assertThat(saved.getStatus()).isEqualTo(UploadSession.STATUS_PENDING);
    }

    @Test
    @DisplayName("TM-3.1: Create upload rejects foreign/non-owned visit with 404 (BOLA)")
    void createUpload_bolaRejected_whenVisitNotOwned() {
        when(visitApi.findOwnedVisit(userId, visitId)).thenReturn(Optional.empty());

        CreateUploadRequest request = new CreateUploadRequest(
                visitId,
                "photo.jpg",
                "image/jpeg",
                1024L,
                SHA256_BASE64,
                Instant.now(),
                LocationPrecision.DESTINATION
        );

        assertThatThrownBy(() -> mediaService.createUpload(userId, request))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(404);
                });

        verify(uploadSessions, never()).save(any());
    }

    @Test
    @DisplayName("Create upload rejects closed visit with 409 conflict")
    void createUpload_closedVisitRejected() {
        VisitRef visit = new VisitRef(visitId, userId, destinationId, "ENDED", "DESTINATION");
        when(visitApi.findOwnedVisit(userId, visitId)).thenReturn(Optional.of(visit));

        CreateUploadRequest request = new CreateUploadRequest(
                visitId,
                "photo.jpg",
                "image/jpeg",
                1024L,
                SHA256_BASE64,
                Instant.now(),
                LocationPrecision.DESTINATION
        );

        assertThatThrownBy(() -> mediaService.createUpload(userId, request))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(409);
                    assertThat(ae.code()).isEqualTo("VISIT_ALREADY_CLOSED");
                });
    }

    @Test
    @DisplayName("Create upload rejects future capturedAt beyond tolerance with 400")
    void createUpload_futureCapturedAtRejected() {
        VisitRef visit = new VisitRef(visitId, userId, destinationId, "ACTIVE", "DESTINATION");
        when(visitApi.findOwnedVisit(userId, visitId)).thenReturn(Optional.of(visit));

        CreateUploadRequest request = new CreateUploadRequest(
                visitId,
                "photo.jpg",
                "image/jpeg",
                1024L,
                SHA256_BASE64,
                Instant.now().plus(Duration.ofHours(1)),
                LocationPrecision.DESTINATION
        );

        assertThatThrownBy(() -> mediaService.createUpload(userId, request))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("INVALID_CAPTURED_AT");
                });
    }

    @Test
    @DisplayName("Create upload rejects a SHA-256 value that is not a Base64-encoded 32-byte digest")
    void createUpload_rejectsMalformedSha256() {
        when(visitApi.findOwnedVisit(userId, visitId))
                .thenReturn(Optional.of(new VisitRef(visitId, userId, destinationId, "ACTIVE", "DESTINATION")));
        CreateUploadRequest request = new CreateUploadRequest(
                visitId, "photo.jpg", "image/jpeg", 1024L, "not-a-sha256", Instant.now(),
                LocationPrecision.DESTINATION);

        assertThatThrownBy(() -> mediaService.createUpload(userId, request))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("INVALID_SHA256");
                });
        verify(uploadSessions, never()).save(any());
    }

    @Test
    @DisplayName("Complete upload transitions session to COMPLETED and creates Photo with PROCESSING status")
    void completeUpload_success() {
        UUID uploadId = UUID.randomUUID();
        String objectKey = "photos/" + userId + "/2026/11/uuid.jpg";
        UploadSession session = new UploadSession(
                uploadId, userId, visitId, objectKey, "test.jpg", "image/jpeg",
                1024L, SHA256_BASE64, Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(storageAdapter.headObject(objectKey)).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength(1024L).contentType("image/jpeg").checksumSHA256(SHA256_BASE64).build()));
        when(storageAdapter.getStorageUri(objectKey)).thenReturn("s3://hanoilens-media/" + objectKey);
        when(visitApi.findOwnedVisit(userId, visitId)).thenReturn(Optional.of(new VisitRef(visitId, userId, destinationId, "ACTIVE", "DESTINATION")));

        PhotoResponse response = mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null));

        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("PROCESSING");
        assertThat(response.visitId()).isEqualTo(visitId);
        assertThat(response.destinationId()).isEqualTo(destinationId);

        assertThat(session.isCompleted()).isTrue();
        assertThat(session.getPhotoId()).isNotNull();

        verify(photos).save(any(Photo.class));
        verify(events).publishEvent(any(PhotoUploaded.class));
    }

    @Test
    @DisplayName("Complete upload is idempotent: repeated completion returns original photo without duplicate work")
    void completeUpload_idempotent() {
        UUID uploadId = UUID.randomUUID();
        UUID photoId = UUID.randomUUID();
        UploadSession session = new UploadSession(
                uploadId, userId, visitId, "key", "test.jpg", "image/jpeg",
                1024L, SHA256_BASE64, Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );
        session.complete(photoId, Instant.now());

        Photo existingPhoto = new Photo(
                photoId, userId, visitId, destinationId, null,
                "s3://hanoilens-media/key", Instant.now(), "DESTINATION", "PROCESSING"
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(photos.findByIdAndUserId(photoId, userId)).thenReturn(Optional.of(existingPhoto));

        PhotoResponse response = mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null));

        assertThat(response.photoId()).isEqualTo(photoId);
        verify(photos, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("TM-3.1: Complete upload rejects foreign session with 404 (BOLA)")
    void completeUpload_bolaRejected_whenUploadSessionNotOwned() {
        UUID uploadId = UUID.randomUUID();
        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(404);
                });
    }

    @Test
    @DisplayName("Complete upload rejects when S3 binary does not exist")
    void completeUpload_rejectsWhenBinaryNotFound() {
        UUID uploadId = UUID.randomUUID();
        String objectKey = "photos/" + userId + "/missing.jpg";
        UploadSession session = new UploadSession(
                uploadId, userId, visitId, objectKey, "test.jpg", "image/jpeg",
                1024L, SHA256_BASE64, Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(storageAdapter.headObject(objectKey)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("OBJECT_NOT_FOUND");
                });
    }

    @Test
    @DisplayName("Complete upload rejects object whose stored checksum does not match the session")
    void completeUpload_rejectsMetadataMismatch() {
        UUID uploadId = UUID.randomUUID();
        String objectKey = "photos/" + userId + "/mismatch.jpg";
        UploadSession session = new UploadSession(
                uploadId, userId, visitId, objectKey, "test.jpg", "image/jpeg",
                1024L, SHA256_BASE64, Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );
        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(storageAdapter.headObject(objectKey)).thenReturn(Optional.of(HeadObjectResponse.builder()
                .contentLength(1024L)
                .contentType("image/jpeg")
                .checksumSHA256("BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=")
                .build()));

        assertThatThrownBy(() -> mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("UPLOAD_METADATA_MISMATCH");
                });

        verify(photos, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("TM-4.1: Get photo returns photo when owned by caller")
    void getPhoto_success() {
        UUID photoId = UUID.randomUUID();
        Photo photo = new Photo(
                photoId, userId, visitId, destinationId, null,
                "s3://hanoilens-media/key.jpg", Instant.now(), "DESTINATION", "PROCESSING"
        );
        when(photos.findByIdAndUserId(photoId, userId)).thenReturn(Optional.of(photo));

        PhotoResponse response = mediaService.getPhoto(userId, photoId);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(photoId);
        assertThat(response.status()).isEqualTo("PROCESSING");
    }

    @Test
    @DisplayName("SECURITY §5: Get READY photo signs derived asset URLs and never returns raw s3:// object keys")
    void getPhoto_readyPhotoReturnsPresignedGetUrlsNeverRawS3Uri() {
        UUID photoId = UUID.randomUUID();
        String thumbUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/thumb.jpg";
        String previewUri = "s3://hanoilens-media/photos/" + userId + "/derived/" + photoId + "/preview.jpg";
        Photo photo = new Photo(
                photoId, userId, visitId, destinationId, null,
                "s3://hanoilens-media/key.jpg", Instant.now(), "DESTINATION", Photo.STATUS_PROCESSING
        );
        photo.markReady(thumbUri, previewUri, Instant.now());

        when(photos.findByIdAndUserId(photoId, userId)).thenReturn(Optional.of(photo));
        when(storageAdapter.toPresignedGetUrl(eq(thumbUri), any(Duration.class)))
                .thenReturn("https://storage.example/signed-thumb?X-Amz-Signature=111");
        when(storageAdapter.toPresignedGetUrl(eq(previewUri), any(Duration.class)))
                .thenReturn("https://storage.example/signed-preview?X-Amz-Signature=222");

        PhotoResponse response = mediaService.getPhoto(userId, photoId);

        assertThat(response.status()).isEqualTo("READY");
        assertThat(response.thumbnailAssetUrl()).startsWith("https://").doesNotContain("s3://");
        assertThat(response.previewAssetUrl()).startsWith("https://").doesNotContain("s3://");
    }

    @Test
    @DisplayName("TM-4.1: Get photo rejects foreign photo with 404 (BOLA)")
    void getPhoto_bolaRejected_whenNotOwned() {
        UUID photoId = UUID.randomUUID();
        when(photos.findByIdAndUserId(photoId, userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.getPhoto(userId, photoId))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(404));
    }

    @Test
    @DisplayName("Complete upload rejects expired session with 400 UPLOAD_EXPIRED and saves expired status")
    void completeUpload_rejectsWhenSessionExpired() {
        UUID uploadId = UUID.randomUUID();
        String objectKey = "photos/" + userId + "/expired.jpg";
        UploadSession session = new UploadSession(
                uploadId, userId, visitId, objectKey, "test.jpg", "image/jpeg",
                1024L, SHA256_BASE64, Instant.now().minus(Duration.ofMinutes(20)), "DESTINATION",
                Instant.now().minus(Duration.ofMinutes(5)), Instant.now().minus(Duration.ofMinutes(20))
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("UPLOAD_EXPIRED");
                });

        assertThat(session.isExpired()).isTrue();
        verify(uploadSessions).save(session);
        verify(photos, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("Complete upload verifies exact object key; fails with 400 if wrong key was uploaded")
    void completeUpload_failsWhenUploadedToWrongKey() {
        UUID uploadId = UUID.randomUUID();
        String sessionObjectKey = "photos/" + userId + "/2026/11/correct-uuid.jpg";
        String wrongObjectKey = "photos/" + userId + "/2026/11/wrong-uuid.jpg";

        UploadSession session = new UploadSession(
                uploadId, userId, visitId, sessionObjectKey, "test.jpg", "image/jpeg",
                1024L, SHA256_BASE64, Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(storageAdapter.headObject(sessionObjectKey)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("OBJECT_NOT_FOUND");
                });

        verify(photos, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("TM-3.1: Foreign user cannot complete session even if object exists in storage (404 BOLA)")
    void completeUpload_foreignUserCannotCompleteEvenIfObjectExists() {
        UUID uploadId = UUID.randomUUID();
        UUID attackerId = UUID.randomUUID();

        when(uploadSessions.findByIdAndUserId(uploadId, attackerId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.completeUpload(attackerId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(404);
                });

        verify(photos, never()).save(any());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("S3Properties clamps presigned expiry duration strictly between 5 and 10 minutes")
    void s3Properties_clampsExpiryMinutesBetween5And10() {
        S3Properties props = new S3Properties();

        props.setPresignedExpiryMinutes(2);
        assertThat(props.getPresignedExpiryMinutes()).isEqualTo(5);
        assertThat(props.getPresignedExpiryDuration()).isEqualTo(Duration.ofMinutes(5));

        props.setPresignedExpiryMinutes(15);
        assertThat(props.getPresignedExpiryMinutes()).isEqualTo(10);
        assertThat(props.getPresignedExpiryDuration()).isEqualTo(Duration.ofMinutes(10));

        props.setPresignedExpiryMinutes(7);
        assertThat(props.getPresignedExpiryMinutes()).isEqualTo(7);
        assertThat(props.getPresignedExpiryDuration()).isEqualTo(Duration.ofMinutes(7));
    }

    @Test
    @DisplayName("T23: Create upload rejects sizeBytes exceeding configured MediaProperties.maxFileBytes with TOO_LARGE")
    void createUpload_rejectsSizeExceedingConfiguredMaxFileBytes() {
        mediaProperties.setMaxFileBytes(512L);
        when(visitApi.findOwnedVisit(userId, visitId))
                .thenReturn(Optional.of(new VisitRef(visitId, userId, destinationId, "ACTIVE", "DESTINATION")));

        CreateUploadRequest request = new CreateUploadRequest(
                visitId, "large.jpg", "image/jpeg", 1024L, SHA256_BASE64, Instant.now(),
                LocationPrecision.DESTINATION);

        assertThatThrownBy(() -> mediaService.createUpload(userId, request))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(e -> assertThat(((ImageValidationException) e).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_TOO_LARGE));

        verify(uploadSessions, never()).save(any());
        verify(storageAdapter, never()).generatePresignedPutUrl(any(), any(), any(), any());
    }

    @Test
    @DisplayName("T47: Create upload rejects locationPrecision finer than the parent visit with 422 PRECISION_ESCALATION")
    void createUpload_rejectsPrecisionEscalationBeyondVisitPrecision() {
        when(visitApi.findOwnedVisit(userId, visitId))
                .thenReturn(Optional.of(new VisitRef(visitId, userId, destinationId, "ACTIVE", "DISTRICT")));

        CreateUploadRequest request = new CreateUploadRequest(
                visitId, "exact.jpg", "image/jpeg", 1024L, SHA256_BASE64, Instant.now(),
                LocationPrecision.EXACT);

        assertThatThrownBy(() -> mediaService.createUpload(userId, request))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(422);
                    assertThat(ae.code()).isEqualTo("PRECISION_ESCALATION");
                });

        verify(uploadSessions, never()).save(any());
        verify(storageAdapter, never()).generatePresignedPutUrl(any(), any(), any(), any());
    }

    @Test
    @DisplayName("T47: Create upload allows downgrading locationPrecision below the parent visit precision")
    void createUpload_allowsPrecisionDowngradeRelativeToVisit() {
        when(visitApi.findOwnedVisit(userId, visitId))
                .thenReturn(Optional.of(new VisitRef(visitId, userId, destinationId, "ACTIVE", "EXACT")));
        when(storageAdapter.generatePresignedPutUrl(any(), eq("image/jpeg"), eq(SHA256_BASE64), any(Duration.class)))
                .thenReturn("https://minio.local/presigned-put");

        CreateUploadRequest request = new CreateUploadRequest(
                visitId, "coarser.jpg", "image/jpeg", 1024L, SHA256_BASE64, Instant.now(),
                LocationPrecision.DISTRICT);

        UploadSessionResponse response = mediaService.createUpload(userId, request);

        assertThat(response.uploadUrl()).isEqualTo("https://minio.local/presigned-put");
        ArgumentCaptor<UploadSession> captor = ArgumentCaptor.forClass(UploadSession.class);
        verify(uploadSessions).save(captor.capture());
        assertThat(captor.getValue().getLocationPrecision()).isEqualTo("DISTRICT");
    }
}
