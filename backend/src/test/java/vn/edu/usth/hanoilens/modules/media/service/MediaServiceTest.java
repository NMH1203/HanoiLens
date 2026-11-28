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
import vn.edu.usth.hanoilens.modules.media.PhotoUploaded;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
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

    @Mock
    private VisitApi visitApi;

    @Mock
    private UploadSessionRepository uploadSessions;

    @Mock
    private PhotoRepository photos;

    @Mock
    private S3StorageAdapter storageAdapter;

    @Mock
    private ApplicationEventPublisher events;

    private S3Properties properties;
    private MediaService mediaService;

    private final UUID userId = UUID.randomUUID();
    private final UUID visitId = UUID.randomUUID();
    private final UUID destinationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        properties = new S3Properties();
        properties.setBucket("hanoilens-media");
        properties.setPresignedExpiryMinutes(10);
        mediaService = new MediaService(visitApi, uploadSessions, photos, storageAdapter, properties, events);
    }

    @Test
    @DisplayName("TM-3.1/TM-3.2: Create upload generates server key and presigned PUT URL")
    void createUpload_success() {
        VisitRef visit = new VisitRef(visitId, userId, destinationId, "ACTIVE", "DESTINATION");
        when(visitApi.findOwnedVisit(userId, visitId)).thenReturn(Optional.of(visit));
        when(storageAdapter.generatePresignedPutUrl(any(), eq("image/jpeg"), eq("sha256Base64"), any(Duration.class)))
                .thenReturn("http://10.0.2.2:9000/presigned-put-url");

        CreateUploadRequest request = new CreateUploadRequest(
                visitId,
                "my_hanoi_photo.jpg",
                "image/jpeg",
                1024L * 1024L,
                "sha256Base64",
                Instant.now(),
                LocationPrecision.DESTINATION
        );

        UploadSessionResponse response = mediaService.createUpload(userId, request);

        assertThat(response).isNotNull();
        assertThat(response.uploadId()).isNotNull();
        assertThat(response.uploadUrl()).isEqualTo("http://10.0.2.2:9000/presigned-put-url");
        assertThat(response.method()).isEqualTo("PUT");
        assertThat(response.requiredHeaders()).containsEntry("Content-Type", "image/jpeg");
        assertThat(response.requiredHeaders()).containsEntry("x-amz-checksum-sha256", "sha256Base64");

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
                "sha256Base64",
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
                "sha256Base64",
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
                "sha256Base64",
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
    @DisplayName("Complete upload transitions session to COMPLETED and creates Photo with PROCESSING status")
    void completeUpload_success() {
        UUID uploadId = UUID.randomUUID();
        String objectKey = "photos/" + userId + "/2026/11/uuid.jpg";
        UploadSession session = new UploadSession(
                uploadId, userId, visitId, objectKey, "test.jpg", "image/jpeg",
                1024L, "sha256", Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(storageAdapter.doesObjectExist(objectKey)).thenReturn(true);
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
                1024L, "sha256", Instant.now(), "DESTINATION",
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
                1024L, "sha256", Instant.now(), "DESTINATION",
                Instant.now().plus(Duration.ofMinutes(10)), Instant.now()
        );

        when(uploadSessions.findByIdAndUserId(uploadId, userId)).thenReturn(Optional.of(session));
        when(storageAdapter.doesObjectExist(objectKey)).thenReturn(false);

        assertThatThrownBy(() -> mediaService.completeUpload(userId, uploadId, new CompleteUploadRequest(null)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    ApiException ae = (ApiException) e;
                    assertThat(ae.status().value()).isEqualTo(400);
                    assertThat(ae.code()).isEqualTo("OBJECT_NOT_FOUND");
                });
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
    @DisplayName("TM-4.1: Get photo rejects foreign photo with 404 (BOLA)")
    void getPhoto_bolaRejected_whenNotOwned() {
        UUID photoId = UUID.randomUUID();
        when(photos.findByIdAndUserId(photoId, userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> mediaService.getPhoto(userId, photoId))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(404));
    }
}
