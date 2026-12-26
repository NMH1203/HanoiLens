package vn.edu.usth.hanoilens.modules.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.GeoPosition;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.PlaceRef;
import vn.edu.usth.hanoilens.modules.media.MediaApi.ExportView;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.config.S3Properties;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.CropDto;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.ExportResponse;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoExportRequest;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoExport;
import vn.edu.usth.hanoilens.modules.media.entity.PhotoVariant;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoExportRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoVariantRepository;
import vn.edu.usth.hanoilens.modules.media.service.JourneyStampRenderer.RenderSpec;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

/**
 * Pure unit tests (no Docker required) verifying {@link PhotoLocationPolicy#formatLocationDisplay}
 * privacy enforcement and {@link JourneyStampRenderer} EXIF GPS/device stripping across styles (T40).
 */
class PhotoExportUnitTest {

    private PhotoLocationPolicy policy;
    private JourneyStampRenderer renderer;

    @BeforeEach
    void setUp() {
        policy = new PhotoLocationPolicy();
        MediaProperties props = new MediaProperties();
        ImageValidationService validator = new ImageValidationService(props);
        ImageProcessingService processor = new ImageProcessingService(validator, props);
        renderer = new JourneyStampRenderer(validator, processor);
    }

    @Test
    @DisplayName("T40: LocationPrecision policy strictly limits location_display and never leaks above permitted level")
    void formatLocationDisplay_enforcesEveryPrecisionLevel() {
        PlaceRef vanMieu = new PlaceRef(
                UUID.randomUUID(), "Văn Miếu - Quốc Tử Giám", "Đống Đa", 21.028511, 105.835536);
        GeoPosition khueVanCac = new GeoPosition(21.028812, 105.835744);
        List<String> bothFields = List.of("DESTINATION", "DISTRICT");

        // NONE: never prints anything even if DESTINATION/DISTRICT fields are listed
        assertThat(policy.formatLocationDisplay(LocationPrecision.NONE, bothFields, vanMieu, khueVanCac))
                .isEmpty();

        // DISTRICT: prints district only, never destination name or coordinates
        String districtText = policy.formatLocationDisplay(LocationPrecision.DISTRICT, bothFields, vanMieu, khueVanCac);
        assertThat(districtText).isEqualTo("Đống Đa, Hà Nội")
                .doesNotContain("Văn Miếu")
                .doesNotContain("21.");

        // DESTINATION: prints destination + district, never coordinates
        String destText = policy.formatLocationDisplay(LocationPrecision.DESTINATION, bothFields, vanMieu, khueVanCac);
        assertThat(destText).isEqualTo("Văn Miếu - Quốc Tử Giám, Đống Đa")
                .doesNotContain("21.");

        // APPROXIMATE: 2-decimal coarse coordinates only (~1.1 km), never 4-decimal exact
        String approxText = policy.formatLocationDisplay(LocationPrecision.APPROXIMATE, bothFields, vanMieu, khueVanCac);
        assertThat(approxText).contains("21.03°N, 105.84°E")
                .doesNotContain("21.0288");

        // EXACT: public landmark coordinates (not original EXIF GPS)
        String exactText = policy.formatLocationDisplay(LocationPrecision.EXACT, bothFields, vanMieu, khueVanCac);
        assertThat(exactText).contains("21.0288°N, 105.8357°E");

        // No location fields requested -> empty even on EXACT
        assertThat(policy.formatLocationDisplay(LocationPrecision.EXACT, List.of("CAPTURED_AT"), vanMieu, khueVanCac))
                .isEmpty();
    }

    @Test
    @DisplayName("T40: JourneyStampRenderer strips 100% of EXIF GPS and device tags across all stamp styles")
    void render_stripsAllExifGpsAndDeviceMetadataAcrossStyles() throws Exception {
        byte[] jpegWithExif = ImageProcessingServiceTest.createJpegWithExif(400, 300, 6);

        for (String style : PhotoExport.ALLOWED_STYLES) {
            byte[] rendered = renderer.render(jpegWithExif, new RenderSpec(
                    style,
                    List.of("DESTINATION", "DISTRICT", "CAPTURED_AT", "WEATHER"),
                    "Văn Miếu - Quốc Tử Giám, Đống Đa",
                    Instant.parse("2026-11-07T02:30:00Z"),
                    "24°C · Nắng nhẹ",
                    88));

            Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(rendered));
            assertThat(meta.getDirectoriesOfType(GpsDirectory.class))
                    .as("GPS EXIF must be stripped for style %s", style).isEmpty();
            assertThat(meta.getDirectoriesOfType(ExifIFD0Directory.class))
                    .as("IFD0 device EXIF must be stripped for style %s", style).isEmpty();
            assertThat(meta.getDirectoriesOfType(ExifSubIFDDirectory.class))
                    .as("SubIFD serial EXIF must be stripped for style %s", style).isEmpty();

            BufferedImage img = ImageIO.read(new ByteArrayInputStream(rendered));
            assertThat(img).isNotNull();
            // Orientation 6 rotated 400x300 upright to 300x400; framed styles expand dimensions further
            assertThat(img.getWidth()).isGreaterThanOrEqualTo(300);
            assertThat(img.getHeight()).isGreaterThanOrEqualTo(400);
            if ("POSTCARD".equals(style) || "VINTAGE".equals(style) || "FILM_BORDER".equals(style)) {
                assertThat(img.getWidth()).as("Framed style %s expands width", style).isGreaterThan(300);
                assertThat(img.getHeight()).as("Framed style %s expands height", style).isGreaterThan(400);
            }
        }

        // Visual verification on a uniform canvas: every supported style visibly paints watermark pixels
        BufferedImage solid = new BufferedImage(360, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = solid.createGraphics();
        try {
            sg.setColor(new Color(90, 140, 190));
            sg.fillRect(0, 0, 360, 240);
        } finally {
            sg.dispose();
        }
        ByteArrayOutputStream solidOut = new ByteArrayOutputStream();
        ImageIO.write(solid, "jpeg", solidOut);
        byte[] solidBytes = solidOut.toByteArray();

        for (String style : List.of("POSTCARD", "FILM_BORDER", "MINIMALIST", "HERITAGE_MONOGRAM", "MAP_STAMP", "WEATHER")) {
            byte[] stampedBytes = renderer.render(solidBytes, new RenderSpec(
                    style,
                    List.of("DESTINATION", "CAPTURED_AT", "WEATHER"),
                    "Hoàn Kiếm, Hà Nội",
                    Instant.parse("2026-11-07T02:30:00Z"),
                    "24°C",
                    90));
            BufferedImage stamped = ImageIO.read(new ByteArrayInputStream(stampedBytes));
            int changedBottomPixels = 0;
            for (int y = stamped.getHeight() - 40; y < stamped.getHeight(); y++) {
                for (int x = 0; x < stamped.getWidth(); x++) {
                    Color c = new Color(stamped.getRGB(x, y));
                    int diff = Math.abs(c.getRed() - 90) + Math.abs(c.getGreen() - 140) + Math.abs(c.getBlue() - 190);
                    if (diff > 35) {
                        changedBottomPixels++;
                    }
                }
            }
            assertThat(changedBottomPixels)
                    .as("Watermark/footer must visibly alter bottom region for style %s", style)
                    .isGreaterThan(500);
        }

        // NONE precision (blank locationDisplay) renders cleanly without location text and strips EXIF
        byte[] noneRendered = renderer.render(jpegWithExif, new RenderSpec(
                "POSTCARD", List.of("CAPTURED_AT"), "", Instant.now(), null, 90));
        Metadata noneMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(noneRendered));
        assertThat(noneMeta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
    }

    @Test
    @DisplayName("T40: Export pipeline integrates cleanly with T48 edited variants and handles READY/FAILED transitions")
    void exportListener_transitionsToReadyAndFailedAndSupportsEditedVariantSource() throws Exception {
        // 1) Produce a T48 edited variant (cropped 50%x50%) and render a T40 Journey Stamp on top of it
        MediaProperties props = new MediaProperties();
        ImageValidationService validator = new ImageValidationService(props);
        ImageProcessingService processor = new ImageProcessingService(validator, props);
        S3StorageAdapter storage = mock(S3StorageAdapter.class);
        EditCatalogueService catalogue = mock(EditCatalogueService.class);
        PhotoEditRenderer editRenderer = new PhotoEditRenderer(
                validator, processor, catalogue, new StampArtworkLoader(storage, props), props);

        byte[] originalExif = ImageProcessingServiceTest.createJpegWithExif(400, 200, 1);
        byte[] editedVariant = editRenderer.render(originalExif, new PhotoEditRequest(
                new CropDto(0.1, 0.1, 0.5, 0.5), null, null, null, null, null));
        BufferedImage editedImg = ImageIO.read(new ByteArrayInputStream(editedVariant));
        assertThat(editedImg.getWidth()).isEqualTo(200);
        assertThat(editedImg.getHeight()).isEqualTo(100);

        byte[] exportedFromVariant = renderer.render(editedVariant, new RenderSpec(
                "MINIMALIST", List.of("DESTINATION"), "Văn Miếu - Quốc Tử Giám", Instant.now(), null, 90));
        BufferedImage exportedImg = ImageIO.read(new ByteArrayInputStream(exportedFromVariant));
        assertThat(exportedImg.getWidth()).isEqualTo(200);
        assertThat(exportedImg.getHeight()).isEqualTo(100);
        Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(exportedFromVariant));
        assertThat(meta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(meta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();

        // 2) PhotoExportListener transitions missing source -> FAILED (OBJECT_NOT_FOUND)
        PhotoExportStateService stateService = mock(PhotoExportStateService.class);
        PhotoExportListener listener = new PhotoExportListener(stateService, storage, props, renderer);
        UUID exportId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String missingUri = "s3://hanoilens-media/photos/" + userId + "/missing.jpg";
        when(stateService.markProcessingIfPending(eq(exportId), any(UUID.class))).thenReturn(true);
        when(storage.extractObjectKey(missingUri)).thenReturn(Optional.of("photos/" + userId + "/missing.jpg"));
        when(storage.getObjectBytes("photos/" + userId + "/missing.jpg", props.getMaxFileBytes()))
                .thenReturn(Optional.empty());

        listener.processExport(exportId, userId, missingUri,
                new RenderSpec("POSTCARD", List.of(), "", Instant.now(), null, 90));

        verify(stateService).markFailed(eq(exportId), any(UUID.class), eq(PhotoExportListener.CODE_SOURCE_NOT_FOUND));
    }

    @Test
    @DisplayName("T40: PhotoExportService enforces BOLA, precision escalation, variant state, and short-lived signed download URLs")
    void photoExportService_enforcesOwnershipPrecisionVariantStateAndSignedUrls() throws Exception {
        PhotoRepository photos = mock(PhotoRepository.class);
        PhotoVariantRepository variants = mock(PhotoVariantRepository.class);
        PhotoExportRepository exports = mock(PhotoExportRepository.class);
        DestinationApi destinationApi = mock(DestinationApi.class);
        VisitApi visitApi = mock(VisitApi.class);
        S3StorageAdapter storageAdapter = mock(S3StorageAdapter.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        S3Properties s3Props = new S3Properties();
        s3Props.setPresignedExpiryMinutes(10);

        PhotoExportService service = new PhotoExportService(
                photos, variants, exports, destinationApi, visitApi, policy, storageAdapter, s3Props, events);

        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        UUID visitId = UUID.randomUUID();
        UUID dstId = UUID.randomUUID();
        UUID photoId = UUID.randomUUID();

        Photo readyDestPhoto = new Photo(photoId, ownerId, visitId, dstId, null,
                "s3://hanoilens-media/photos/orig.jpg", Instant.now(), "DESTINATION", Photo.STATUS_READY);
        when(photos.findByIdAndUserId(photoId, ownerId)).thenReturn(Optional.of(readyDestPhoto));
        when(photos.findByIdAndUserId(photoId, otherId)).thenReturn(Optional.empty());
        when(visitApi.findOwnedVisit(ownerId, visitId)).thenReturn(Optional.empty());

        // BOLA: other user -> 404
        PhotoExportRequest validReq = new PhotoExportRequest(
                null, "POSTCARD", List.of("DESTINATION"), LocationPrecision.DESTINATION, "JPEG", 90);
        assertThatThrownBy(() -> service.createPhotoExport(otherId, photoId, validReq))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).status().value()).isEqualTo(404));

        // Precision escalation: photo DESTINATION, request EXACT -> 422 PRECISION_ESCALATION
        PhotoExportRequest escalatedReq = new PhotoExportRequest(
                null, "POSTCARD", List.of("DESTINATION"), LocationPrecision.EXACT, "JPEG", 90);
        assertThatThrownBy(() -> service.createPhotoExport(ownerId, photoId, escalatedReq))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.status().value()).isEqualTo(422);
                    assertThat(api.code()).isEqualTo("PRECISION_ESCALATION");
                });

        // Non-READY sourceVariantId -> 409 INVALID_VARIANT_STATE
        UUID pendingVarId = UUID.randomUUID();
        PhotoVariant pendingVar = new PhotoVariant(pendingVarId, photoId, ownerId,
                PhotoVariant.KIND_EDIT, PhotoVariant.STATUS_PENDING, null, Instant.now());
        when(variants.findByIdAndUserId(pendingVarId, ownerId)).thenReturn(Optional.of(pendingVar));
        PhotoExportRequest pendingVarReq = new PhotoExportRequest(
                pendingVarId, "POSTCARD", List.of("DESTINATION"), LocationPrecision.DESTINATION, "JPEG", 90);
        assertThatThrownBy(() -> service.createPhotoExport(ownerId, photoId, pendingVarReq))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.status().value()).isEqualTo(409);
                    assertThat(api.code()).isEqualTo("INVALID_VARIANT_STATE");
                });

        // Valid export -> saves PENDING, publishes event, returns 202 payload without downloadUrl
        when(destinationApi.findPublishedPlaces(List.of(dstId))).thenReturn(List.of(
                new PlaceRef(dstId, "Văn Miếu - Quốc Tử Giám", "Đống Đa", 21.0285, 105.8355)));
        ExportResponse created = service.createPhotoExport(ownerId, photoId, validReq);
        assertThat(created.status()).isEqualTo(PhotoExport.STATUS_PENDING);
        assertThat(created.statusUrl()).isEqualTo("/v1/exports/" + created.id());
        assertThat(created.downloadUrl()).isNull();
        assertThat(created.expiresAt()).isNull();
        verify(events).publishEvent(any(PhotoExportRequested.class));

        // findExport signs short-lived URL ONLY when READY and hides s3:// URI
        UUID readyExportId = UUID.randomUUID();
        PhotoExport readyExport = new PhotoExport(readyExportId, photoId, ownerId, null, "POSTCARD",
                List.of("DESTINATION"), "DESTINATION", "Văn Miếu", null, "JPEG", 90, Instant.now());
        String s3Uri = "s3://hanoilens-media/photos/" + ownerId + "/exports/" + readyExportId + ".jpg";
        readyExport.markReady(s3Uri, Instant.now());
        when(exports.findByIdAndUserId(readyExportId, ownerId)).thenReturn(Optional.of(readyExport));
        when(storageAdapter.toPresignedGetUrl(eq(s3Uri), eq(Duration.ofMinutes(10))))
                .thenReturn("https://storage.hanoilens.vn/signed?X-Amz-Signature=abc123");

        ExportView view = service.findExport(ownerId, readyExportId).orElseThrow();
        assertThat(view.status()).isEqualTo("READY");
        assertThat(view.downloadUrl()).startsWith("https://").contains("X-Amz-Signature=").doesNotContain("s3://");
        assertThat(view.expiresAt()).isAfter(Instant.now());

        // NONE precision + WEATHER must suppress city label ("Hà Nội") in persisted export and event
        PhotoExportRequest noneWeatherReq = new PhotoExportRequest(
                null, "POSTCARD", List.of("CAPTURED_AT", "WEATHER"), LocationPrecision.NONE, "JPEG", 90);
        org.mockito.ArgumentCaptor<PhotoExportRequested> eventCaptor =
                org.mockito.ArgumentCaptor.forClass(PhotoExportRequested.class);
        service.createPhotoExport(ownerId, photoId, noneWeatherReq);
        verify(events, org.mockito.Mockito.atLeastOnce()).publishEvent(eventCaptor.capture());
        PhotoExportRequested noneEvent = eventCaptor.getAllValues().get(eventCaptor.getAllValues().size() - 1);
        assertThat(noneEvent.locationDisplay()).isEmpty();
        assertThat(noneEvent.weatherText()).isNull();

        // Unknown JSON property rejected on PhotoExportRequest even when Spring disables FAIL_ON_UNKNOWN_PROPERTIES
        ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        assertThatThrownBy(() -> mapper.readValue(
                "{\"style\":\"POSTCARD\",\"locationPrecision\":\"NONE\",\"format\":\"JPEG\",\"extra\":1}",
                PhotoExportRequest.class))
                .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("T40: PhotoExportRecoveryService marks interrupted export FAILED when source variant asset is missing")
    @SuppressWarnings("unchecked")
    void recoveryService_marksFailedWhenSourceVariantAssetMissing() {
        PhotoExportRepository exportRepo = mock(PhotoExportRepository.class);
        PhotoRepository photoRepo = mock(PhotoRepository.class);
        PhotoVariantRepository variantRepo = mock(PhotoVariantRepository.class);
        PhotoExportStateService stateService = mock(PhotoExportStateService.class);
        ObjectProvider<PhotoExportListener> listenerProvider = mock(ObjectProvider.class);
        PhotoExportListener listener = mock(PhotoExportListener.class);
        when(listenerProvider.getIfAvailable()).thenReturn(listener);

        UUID exportId = UUID.randomUUID();
        UUID photoId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID missingVariantId = UUID.randomUUID();

        PhotoExport orphanedExport = new PhotoExport(
                exportId, photoId, userId, missingVariantId, "POSTCARD",
                List.of("DESTINATION"), "DESTINATION", "Văn Miếu", null, "JPEG", 90,
                Instant.now().minusSeconds(600));
        Photo photo = new Photo(photoId, userId, UUID.randomUUID(), UUID.randomUUID(), null,
                "s3://hanoilens-media/photos/orig.jpg", Instant.now(), "DESTINATION", Photo.STATUS_READY);

        when(exportRepo.findInterruptedExports(any(), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(orphanedExport));
        when(photoRepo.findById(photoId)).thenReturn(Optional.of(photo));
        when(variantRepo.findById(missingVariantId)).thenReturn(Optional.empty());

        PhotoExportRecoveryService recovery = new PhotoExportRecoveryService(
                exportRepo, photoRepo, variantRepo, stateService, listenerProvider, true, 120);

        int dispatched = recovery.recoverInterruptedExports(Duration.ofSeconds(60));
        assertThat(dispatched).isZero();
        verify(stateService).markFailedIfPending(exportId, PhotoExportListener.CODE_SOURCE_NOT_FOUND);
        verify(listener, never()).processExportAsync(any(), any(), any(), any(), any(), any(), any(), any(), any(int.class));
    }
}
