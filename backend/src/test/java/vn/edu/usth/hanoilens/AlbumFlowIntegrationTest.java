package vn.edu.usth.hanoilens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PRStream;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfObject;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumRecoveryService;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * End-to-end Travel Journal ({@code user-flow-3}) and Journey Album Export integration tests (Task T49):
 * <ul>
 *   <li>Multi-visit {@code JOURNEY} album creation across two heritage destinations + async compose</li>
 *   <li>{@code PATCH /v1/recaps/{id}} + {@code POST /v1/recaps/{id}/regenerate}</li>
 *   <li>{@code PATCH /v1/albums/{id}} (title-only 200 vs layout/photoIds 202 recompose)</li>
 *   <li>{@code JPEG_ZIP} and {@code PDF} album exports via {@code POST /v1/albums/{id}/exports} and
 *       shared {@code GET /v1/exports/{exportId}}, verifying 0% EXIF GPS/device metadata and strict
 *       {@code locationPrecision} redaction</li>
 *   <li>{@code DELETE /v1/albums/{id}} deletes derived album exports while preserving original photos</li>
 *   <li>Cross-module ownership checks (404), outside-visit photos (422), precision escalation (422),
 *       read-only {@code DESTINATION} albums (409), non-READY export (409), and stuck-job recovery</li>
 * </ul>
 */
@AutoConfigureMockMvc
class AlbumFlowIntegrationTest extends IntegrationTestBase {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    AlbumRecoveryService albumRecoveryService;

    @MockBean
    S3StorageAdapter storageAdapter;

    private final Map<String, byte[]> fakeS3 = new ConcurrentHashMap<>();

    @BeforeEach
    void setUpFakeS3() {
        fakeS3.clear();
        when(storageAdapter.getStorageUri(anyString()))
                .thenAnswer(inv -> "s3://hanoilens-media/" + inv.getArgument(0, String.class));
        when(storageAdapter.extractObjectKey(anyString())).thenAnswer(inv -> {
            String uri = inv.getArgument(0, String.class);
            if (uri == null || !uri.startsWith("s3://hanoilens-media/")) {
                return Optional.empty();
            }
            return Optional.of(uri.substring("s3://hanoilens-media/".length()));
        });
        when(storageAdapter.toPresignedGetUrl(anyString(), any(Duration.class))).thenAnswer(inv -> {
            String uri = inv.getArgument(0, String.class);
            if (uri == null || !uri.startsWith("s3://hanoilens-media/")) {
                return null;
            }
            String key = uri.substring("s3://hanoilens-media/".length());
            return "https://storage.hanoilens.test/" + key + "?X-Amz-Signature=signed-t49";
        });
        when(storageAdapter.getObjectBytes(anyString(), anyLong())).thenAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            return Optional.ofNullable(fakeS3.get(key));
        });
        doAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            byte[] data = inv.getArgument(1, byte[].class);
            fakeS3.put(key, data);
            return null;
        }).when(storageAdapter).putObjectBytes(anyString(), any(byte[].class), anyString());
        doAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            fakeS3.remove(key);
            return null;
        }).when(storageAdapter).deleteObject(anyString());
    }

    @Test
    @DisplayName("T49 user-flow-3: 2 visits -> auto recap edit/regenerate -> multi-heritage JOURNEY album -> ZIP/PDF EXIF-free export -> delete keeps originals")
    void userFlow3_endToEndTravelJournal_recapJourneyAlbumZipPdfAndDeletePreservesOriginals() throws Exception {
        UserSession user = registerAndLogin("journal-u3-" + UUID.randomUUID() + "@hanoilens.test");

        UUID vanMieuId = insertDestination("t49-van-mieu", "Văn Miếu - Quốc Tử Giám", "Đống Đa", 21.0285, 105.8355);
        UUID hoanKiemId = insertDestination("t49-hoan-kiem", "Hồ Hoàn Kiếm", "Hoàn Kiếm", 21.0287, 105.8524);

        // Start & end visit 1 (Văn Miếu) with an EXIF-bearing original + derived photo
        UUID visit1Id = startActiveVisit(user.token(), vanMieuId, 21.0285, 105.8355);
        byte[] exifJpeg1 = createJpegWithExif(400, 300, 1);
        Metadata preMeta1 = ImageMetadataReader.readMetadata(new ByteArrayInputStream(exifJpeg1));
        assertThat(preMeta1.getDirectoriesOfType(GpsDirectory.class)).isNotEmpty();
        assertThat(preMeta1.getDirectoriesOfType(ExifIFD0Directory.class)).isNotEmpty();
        assertThat(preMeta1.getDirectoriesOfType(ExifSubIFDDirectory.class)).isNotEmpty();
        UUID photo1Id = insertReadyPhotoWithS3Bytes(
                user.id(), visit1Id, vanMieuId, "DESTINATION",
                Instant.parse("2026-11-07T02:00:00Z"), exifJpeg1);
        String recap1Id = endVisitAndGetRecapId(user.token(), visit1Id);
        pollUntilStatus(user.token(), "/v1/recaps/" + recap1Id, "READY");

        // Verify PATCH /v1/recaps/{id} and POST /v1/recaps/{id}/regenerate still work cleanly
        mvc.perform(patch("/v1/recaps/" + recap1Id)
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Sáng Văn Miếu\",\"note\":\"Bình yên quá\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Sáng Văn Miếu"))
                .andExpect(jsonPath("$.data.note").value("Bình yên quá"));

        mvc.perform(post("/v1/recaps/" + recap1Id + "/regenerate")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "regen-u3-" + UUID.randomUUID()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        pollUntilStatus(user.token(), "/v1/recaps/" + recap1Id, "READY");

        // Start & end visit 2 (Hồ Hoàn Kiếm) with a second photo
        UUID visit2Id = startActiveVisit(user.token(), hoanKiemId, 21.0287, 105.8524);
        byte[] exifJpeg2 = createJpegWithExif(360, 270, 6);
        UUID photo2Id = insertReadyPhotoWithS3Bytes(
                user.id(), visit2Id, hoanKiemId, "EXACT",
                Instant.parse("2026-11-07T04:00:00Z"), exifJpeg2);
        String recap2Id = endVisitAndGetRecapId(user.token(), visit2Id);
        pollUntilStatus(user.token(), "/v1/recaps/" + recap2Id, "READY");

        // GET /v1/albums?kind=DESTINATION returns both auto-recaps
        mvc.perform(get("/v1/albums?kind=DESTINATION")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].kind").value("DESTINATION"));

        // Create a JOURNEY album mixing photos from BOTH visits (pass photo2 before photo1; TIMELINE sorts ASC)
        String createKey = "alb-create-" + UUID.randomUUID();
        String createBody = objectMapper.writeValueAsString(Map.of(
                "title", "Một ngày khám phá Hà Nội",
                "visitIds", List.of(visit1Id.toString(), visit2Id.toString()),
                "photoIds", List.of(photo2Id.toString(), photo1Id.toString()),
                "layout", "TIMELINE",
                "locationPrecision", "DESTINATION"));

        String createdJson = mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", createKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.kind").value("JOURNEY"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String albumId = objectMapper.readTree(createdJson).at("/data/id").asText();
        assertThat(objectMapper.readTree(createdJson).at("/data/statusUrl").asText())
                .isEqualTo("/v1/albums/" + albumId);

        // Idempotent replay returns exact same album ID
        mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", createKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").value(albumId));

        // Poll GET /v1/albums/{albumId} until READY
        JsonNode readyAlbum = pollUntilStatus(user.token(), "/v1/albums/" + albumId, "READY");
        assertThat(readyAlbum.at("/data/photos/0/id").asText()).isEqualTo(photo1Id.toString());
        assertThat(readyAlbum.at("/data/photos/1/id").asText()).isEqualTo(photo2Id.toString());
        assertThat(readyAlbum.at("/data/sections").size()).isEqualTo(2);
        assertThat(readyAlbum.at("/data/sections/0/destination/name").asText()).isEqualTo("Văn Miếu - Quốc Tử Giám");
        assertThat(readyAlbum.at("/data/sections/1/destination/name").asText()).isEqualTo("Hồ Hoàn Kiếm");
        assertThat(readyAlbum.at("/data/sections/0/photos/0/imageUrl").asText())
                .startsWith("https://").doesNotContain("s3://").doesNotContain("orig");

        // PATCH title-only -> 200 OK
        mvc.perform(patch("/v1/albums/" + albumId)
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hành trình di sản Hà Nội\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Hành trình di sản Hà Nội"));

        // PATCH layout -> 202 Accepted (BY_DESTINATION sorts Hồ Hoàn Kiếm before Văn Miếu in Vietnamese)
        mvc.perform(patch("/v1/albums/" + albumId)
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"layout\":\"BY_DESTINATION\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        JsonNode recomposed = pollUntilStatus(user.token(), "/v1/albums/" + albumId, "READY");
        assertThat(recomposed.at("/data/layout").asText()).isEqualTo("BY_DESTINATION");
        assertThat(recomposed.at("/data/sections/0/destination/name").asText()).isEqualTo("Hồ Hoàn Kiếm");
        assertThat(recomposed.at("/data/sections/1/destination/name").asText()).isEqualTo("Văn Miếu - Quốc Tử Giám");

        // PATCH photoIds + POSTCARD layout -> 202 Accepted; preserves exact requested order after recomposition
        mvc.perform(patch("/v1/albums/" + albumId)
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "layout", "POSTCARD",
                                "photoIds", List.of(photo1Id.toString(), photo2Id.toString())))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        JsonNode photoRecomposed = pollUntilStatus(user.token(), "/v1/albums/" + albumId, "READY");
        assertThat(photoRecomposed.at("/data/layout").asText()).isEqualTo("POSTCARD");
        assertThat(photoRecomposed.at("/data/photos/0/id").asText()).isEqualTo(photo1Id.toString());
        assertThat(photoRecomposed.at("/data/photos/1/id").asText()).isEqualTo(photo2Id.toString());
        assertThat(photoRecomposed.at("/data/sections/0/destination/name").asText()).isEqualTo("Văn Miếu - Quốc Tử Giám");
        assertThat(photoRecomposed.at("/data/sections/1/destination/name").asText()).isEqualTo("Hồ Hoàn Kiếm");

        // Export JPEG_ZIP -> 202 -> poll GET /v1/exports/{exportId} -> READY
        String zipResp = mvc.perform(post("/v1/albums/" + albumId + "/exports")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "alb-zip-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"JPEG_ZIP\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String zipExportId = objectMapper.readTree(zipResp).at("/data/id").asText();
        JsonNode readyZip = pollUntilStatus(user.token(), "/v1/exports/" + zipExportId, "READY");
        assertThat(readyZip.at("/data/downloadUrl").asText()).startsWith("https://").doesNotContain("s3://");
        assertThat(readyZip.at("/data/expiresAt").asText()).isNotBlank();

        String zipStorageUri = jdbc.queryForObject(
                "SELECT exported_asset_url FROM album_exports WHERE id = ?", String.class, UUID.fromString(zipExportId));
        String zipKey = zipStorageUri.substring("s3://hanoilens-media/".length());
        byte[] zipBytes = fakeS3.get(zipKey);
        assertThat(zipBytes).isNotEmpty();

        Map<String, byte[]> zipEntries = unzip(zipBytes);
        assertThat(zipEntries.keySet()).containsExactlyInAnyOrder("01_photo.jpg", "02_photo.jpg", "album_info.txt");
        for (String name : List.of("01_photo.jpg", "02_photo.jpg")) {
            Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(zipEntries.get(name)));
            assertThat(meta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
            assertThat(meta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
            assertThat(meta.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
        }
        String albumInfo = new String(zipEntries.get("album_info.txt"), StandardCharsets.UTF_8);
        assertThat(albumInfo).contains("Hành trình di sản Hà Nội")
                .contains("Hồ Hoàn Kiếm")
                .contains("Văn Miếu - Quốc Tử Giám")
                .doesNotContain("21.0285");

        // Export PDF -> 202 -> poll GET /v1/exports/{exportId} -> READY
        String pdfResp = mvc.perform(post("/v1/albums/" + albumId + "/exports")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "alb-pdf-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"PDF\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String pdfExportId = objectMapper.readTree(pdfResp).at("/data/id").asText();
        pollUntilStatus(user.token(), "/v1/exports/" + pdfExportId, "READY");

        String pdfStorageUri = jdbc.queryForObject(
                "SELECT exported_asset_url FROM album_exports WHERE id = ?", String.class, UUID.fromString(pdfExportId));
        String pdfKey = pdfStorageUri.substring("s3://hanoilens-media/".length());
        byte[] pdfBytes = fakeS3.get(pdfKey);
        assertThat(pdfBytes).isNotEmpty();
        try (PdfReader reader = new PdfReader(pdfBytes)) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
            StringBuilder text = new StringBuilder();
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int p = 1; p <= reader.getNumberOfPages(); p++) {
                text.append(extractor.getTextFromPage(p)).append('\n');
            }
            assertThat(text.toString())
                    .contains("Hành trình di sản Hà Nội")
                    .contains("Hồ Hoàn Kiếm")
                    .contains("Văn Miếu - Quốc Tử Giám")
                    .doesNotContain("21.0285")
                    .doesNotContain("105.8355");

            int pdfImagesChecked = 0;
            for (int i = 1; i < reader.getXrefSize(); i++) {
                PdfObject obj = reader.getPdfObject(i);
                if (obj instanceof PRStream stream && PdfName.IMAGE.equals(stream.getAsName(PdfName.SUBTYPE))) {
                    byte[] rawImg = PdfReader.getStreamBytesRaw(stream);
                    Metadata imgMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(rawImg));
                    assertThat(imgMeta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
                    assertThat(imgMeta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
                    assertThat(imgMeta.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
                    pdfImagesChecked++;
                }
            }
            assertThat(pdfImagesChecked).isEqualTo(2);
        }

        // Also export a READY DESTINATION auto-recap album via /v1/albums/{recapId}/exports
        String destExportResp = mvc.perform(post("/v1/albums/" + recap1Id + "/exports")
                        .header("Authorization", "Bearer " + user.token())
                        .header("Idempotency-Key", "dest-alb-exp-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"PDF\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String destExportId = objectMapper.readTree(destExportResp).at("/data/id").asText();
        pollUntilStatus(user.token(), "/v1/exports/" + destExportId, "READY");

        // DELETE JOURNEY album -> 204; derived export S3 objects cleaned up; original photos preserved!
        mvc.perform(delete("/v1/albums/" + albumId)
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/v1/albums/" + albumId).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isNotFound());

        // Wait briefly for async post-commit cleanup listener
        long deadline = System.currentTimeMillis() + 5_000;
        while ((fakeS3.containsKey(zipKey) || fakeS3.containsKey(pdfKey)) && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        assertThat(fakeS3).doesNotContainKey(zipKey).doesNotContainKey(pdfKey);

        // Original photos MUST remain intact in DB and API
        mvc.perform(get("/v1/photos/" + photo1Id).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photo1Id.toString()));
        mvc.perform(get("/v1/photos/" + photo2Id).header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photo2Id.toString()));
    }

    @Test
    @DisplayName("T49: Enforces ownership 404, outside-visit 422, precision escalation 422, DESTINATION 409, non-READY export 409, and NONE export privacy")
    void validationOwnershipPrecisionReadOnlyAndNonePrivacy() throws Exception {
        UserSession owner = registerAndLogin("alb-val-owner-" + UUID.randomUUID() + "@hanoilens.test");
        UserSession other = registerAndLogin("alb-val-other-" + UUID.randomUUID() + "@hanoilens.test");

        UUID dstId = insertDestination("t49-val-dst", "Chùa Trấn Quốc", "Tây Hồ", 21.0479, 105.8368);
        UUID ownerVisit1 = insertEndedVisit(owner.id(), dstId);
        UUID ownerVisit2 = insertEndedVisit(owner.id(), dstId);
        UUID otherVisit = insertEndedVisit(other.id(), dstId);

        byte[] exifJpeg = createJpegWithExif(320, 240, 1);
        UUID districtPhoto = insertReadyPhotoWithS3Bytes(
                owner.id(), ownerVisit1, dstId, "DISTRICT", Instant.now().minusSeconds(60), exifJpeg);
        UUID nonePhoto = insertReadyPhotoWithS3Bytes(
                owner.id(), ownerVisit1, dstId, "NONE", Instant.now().minusSeconds(30), exifJpeg);
        UUID visit2Photo = insertReadyPhotoWithS3Bytes(
                owner.id(), ownerVisit2, dstId, "DESTINATION", Instant.now().minusSeconds(20), exifJpeg);
        UUID processingPhoto = insertProcessingPhoto(owner.id(), ownerVisit1, dstId);
        UUID otherPhoto = insertReadyPhotoWithS3Bytes(
                other.id(), otherVisit, dstId, "DESTINATION", Instant.now().minusSeconds(10), exifJpeg);

        // Foreign photoId -> 404 (BOLA)
        mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-foreign-p-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "BOLA",
                                "visitIds", List.of(ownerVisit1.toString()),
                                "photoIds", List.of(otherPhoto.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "NONE"))))
                .andExpect(status().isNotFound());

        // Foreign visitId -> 404 (BOLA)
        mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-foreign-v-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "BOLA",
                                "visitIds", List.of(otherVisit.toString()),
                                "photoIds", List.of(districtPhoto.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "NONE"))))
                .andExpect(status().isNotFound());

        // Owned photo outside listed visitIds -> 422 VALIDATION_ERROR
        mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-outside-v-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Outside visit",
                                "visitIds", List.of(ownerVisit1.toString()),
                                "photoIds", List.of(visit2Photo.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Non-READY photo -> 422 VALIDATION_ERROR
        mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-proc-p-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Processing photo",
                                "visitIds", List.of(ownerVisit1.toString()),
                                "photoIds", List.of(processingPhoto.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "NONE"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Precision escalation: album DESTINATION > photo DISTRICT -> 422 PRECISION_ESCALATION
        mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-esc-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Escalated",
                                "visitIds", List.of(ownerVisit1.toString()),
                                "photoIds", List.of(districtPhoto.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "DESTINATION"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("PRECISION_ESCALATION"));

        // DESTINATION album (backed by recap) is read-only: PATCH & DELETE -> 409 ALBUM_READ_ONLY
        UUID destRecapId = insertReadyRecap(owner.id(), ownerVisit1, districtPhoto);
        mvc.perform(patch("/v1/albums/" + destRecapId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Cannot edit\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ALBUM_READ_ONLY"));

        mvc.perform(delete("/v1/albums/" + destRecapId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ALBUM_READ_ONLY"));

        // Non-READY album export -> 409 ALBUM_NOT_READY, and PATCH while PENDING -> 409 ALBUM_PROCESSING_IN_PROGRESS
        UUID pendingAlbumId = Ids.newId();
        jdbc.update("""
                INSERT INTO albums (id, user_id, kind, title, layout, location_precision, status, created_at, updated_at)
                VALUES (?, ?, 'JOURNEY', 'Still composing', 'TIMELINE', 'NONE', 'PENDING', now(), now())
                """, pendingAlbumId, owner.id());
        mvc.perform(post("/v1/albums/" + pendingAlbumId + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-not-ready-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"PDF\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ALBUM_NOT_READY"));
        mvc.perform(patch("/v1/albums/" + pendingAlbumId)
                        .header("Authorization", "Bearer " + owner.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Edit while pending\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ALBUM_PROCESSING_IN_PROGRESS"));

        // NONE precision album: exported ZIP and PDF must not contain destination, district, or city
        String noneAlbResp = mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-none-alb-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Riêng tư tuyệt đối",
                                "visitIds", List.of(ownerVisit1.toString()),
                                "photoIds", List.of(nonePhoto.toString()),
                                "layout", "POSTCARD",
                                "locationPrecision", "NONE"))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String noneAlbumId = objectMapper.readTree(noneAlbResp).at("/data/id").asText();
        JsonNode readyNone = pollUntilStatus(owner.token(), "/v1/albums/" + noneAlbumId, "READY");
        assertThat(readyNone.at("/data/sections/0/destination/name").asText()).isEmpty();

        String nonePdfResp = mvc.perform(post("/v1/albums/" + noneAlbumId + "/exports")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-none-pdf-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"format\":\"PDF\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String nonePdfId = objectMapper.readTree(nonePdfResp).at("/data/id").asText();
        pollUntilStatus(owner.token(), "/v1/exports/" + nonePdfId, "READY");

        String nonePdfUri = jdbc.queryForObject(
                "SELECT exported_asset_url FROM album_exports WHERE id = ?", String.class, UUID.fromString(nonePdfId));
        byte[] nonePdfBytes = fakeS3.get(nonePdfUri.substring("s3://hanoilens-media/".length()));
        try (PdfReader reader = new PdfReader(nonePdfBytes)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Riêng tư tuyệt đối")
                    .doesNotContain("Chùa Trấn Quốc")
                    .doesNotContain("Tây Hồ")
                    .doesNotContain("Hà Nội")
                    .doesNotContain("21.04");
        }

        // DISTRICT precision album: shows district only (never specific heritage name or coordinates)
        String districtAlbResp = mvc.perform(post("/v1/albums")
                        .header("Authorization", "Bearer " + owner.token())
                        .header("Idempotency-Key", "val-dist-alb-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Góc phố cuối tuần",
                                "visitIds", List.of(ownerVisit1.toString()),
                                "photoIds", List.of(districtPhoto.toString()),
                                "layout", "TIMELINE",
                                "locationPrecision", "DISTRICT"))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String districtAlbumId = objectMapper.readTree(districtAlbResp).at("/data/id").asText();
        JsonNode readyDistrict = pollUntilStatus(owner.token(), "/v1/albums/" + districtAlbumId, "READY");
        assertThat(readyDistrict.at("/data/sections/0/destination/name").asText())
                .isEqualTo("Tây Hồ, Hà Nội")
                .doesNotContain("Chùa Trấn Quốc");

        // DESTINATION auto-recap with a NONE-precision photo and no custom title must not leak destination name
        UUID ownerVisit3 = insertEndedVisit(owner.id(), dstId);
        UUID noneRecapPhoto = insertReadyPhotoWithS3Bytes(
                owner.id(), ownerVisit3, dstId, "NONE", Instant.now().minusSeconds(15), exifJpeg);
        UUID noneRecapId = insertReadyRecap(owner.id(), ownerVisit3, noneRecapPhoto);
        String noneRecapAlbumJson = mvc.perform(get("/v1/albums/" + noneRecapId)
                        .header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode noneRecapAlbum = objectMapper.readTree(noneRecapAlbumJson);
        assertThat(noneRecapAlbum.at("/data/locationPrecision").asText()).isEqualTo("NONE");
        assertThat(noneRecapAlbum.at("/data/title").asText())
                .isEqualTo("Album tự động")
                .doesNotContain("Chùa Trấn Quốc")
                .doesNotContain("Tây Hồ");
    }

    @Test
    @DisplayName("T49: AlbumRecoveryService resumes stale PROCESSING album composition and stale PROCESSING export")
    void recoveryResumesInterruptedAlbumAndExport() throws Exception {
        UserSession user = registerAndLogin("alb-rec-" + UUID.randomUUID() + "@hanoilens.test");
        UUID dstId = insertDestination("t49-rec-dst", "Hoàng Thành Thăng Long", "Ba Đình", 21.0352, 105.8403);
        UUID visitId = insertEndedVisit(user.id(), dstId);
        byte[] exifJpeg = createJpegWithExif(320, 240, 1);
        UUID photoId = insertReadyPhotoWithS3Bytes(
                user.id(), visitId, dstId, "DESTINATION", Instant.now().minusSeconds(120), exifJpeg);

        Instant staleAt = Instant.now().minusSeconds(600);

        // 1. Stale PROCESSING album -> recovered to READY
        UUID stuckAlbumId = Ids.newId();
        jdbc.update("""
                INSERT INTO albums (id, user_id, kind, title, layout, location_precision, status,
                                    processing_token, processing_started_at, created_at, updated_at)
                VALUES (?, ?, 'JOURNEY', 'Recovered Album', 'TIMELINE', 'DESTINATION', 'PROCESSING', ?, ?, ?, ?)
                """, stuckAlbumId, user.id(), Ids.newId(),
                Timestamp.from(staleAt), Timestamp.from(staleAt), Timestamp.from(staleAt));
        jdbc.update("INSERT INTO album_visits (album_id, visit_id, sort_order) VALUES (?, ?, 0)", stuckAlbumId, visitId);
        jdbc.update("INSERT INTO album_photos (album_id, photo_id, visit_id, sort_order) VALUES (?, ?, ?, 0)",
                stuckAlbumId, photoId, visitId);

        assertThat(albumRecoveryService.recoverInterruptedAlbums(Duration.ofSeconds(60))).isGreaterThanOrEqualTo(1);
        pollUntilStatus(user.token(), "/v1/albums/" + stuckAlbumId, "READY");

        // 2. Stale PROCESSING export -> recovered to READY
        UUID stuckExportId = Ids.newId();
        jdbc.update("""
                INSERT INTO album_exports (id, album_id, user_id, format, status,
                                           processing_token, processing_started_at, requested_at)
                VALUES (?, ?, ?, 'JPEG_ZIP', 'PROCESSING', ?, ?, ?)
                """, stuckExportId, stuckAlbumId, user.id(), Ids.newId(),
                Timestamp.from(staleAt), Timestamp.from(staleAt));

        assertThat(albumRecoveryService.recoverInterruptedExports(Duration.ofSeconds(60))).isGreaterThanOrEqualTo(1);
        pollUntilStatus(user.token(), "/v1/exports/" + stuckExportId, "READY");
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private record UserSession(UUID id, String token) {
    }

    private UserSession registerAndLogin(String email) throws Exception {
        String password = "StrongPassword123!";
        String regResp = mvc.perform(post("/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", password, "displayName", "Journal Tester"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        UUID userId = UUID.fromString(objectMapper.readTree(regResp).at("/data/id").asText());

        String loginResp = mvc.perform(post("/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String token = objectMapper.readTree(loginResp).at("/data/accessToken").asText();
        return new UserSession(userId, token);
    }

    private UUID insertDestination(String slugPrefix, String name, String district, double lat, double lng) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO destinations (id, slug, name, district, geofence_type, center_lat, center_lng, radius_m,
                                          status, summary, is_featured)
                VALUES (?, ?, ?, ?, 'CIRCLE', ?, ?, 250, 'PUBLISHED', 'Test heritage summary.', true)
                """, id, slugPrefix + "-" + id, name, district, lat, lng);
        return id;
    }

    private UUID startActiveVisit(String token, UUID dstId, double lat, double lng) throws Exception {
        String arrivalResp = mvc.perform(post("/v1/destinations/" + dstId + "/arrival-checks")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "position", Map.of("latitude", lat, "longitude", lng),
                                "accuracyMeters", 10,
                                "observedAt", Instant.now().toString()))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String arrivalId = objectMapper.readTree(arrivalResp).at("/data/id").asText();

        String visitResp = mvc.perform(post("/v1/visits")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "visit-start-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "destinationId", dstId.toString(),
                                "arrivalCheckId", arrivalId,
                                "locationPrecision", "EXACT"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return UUID.fromString(objectMapper.readTree(visitResp).at("/data/id").asText());
    }

    private String endVisitAndGetRecapId(String token, UUID visitId) throws Exception {
        String resp = mvc.perform(post("/v1/visits/" + visitId + "/end")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "visit-end-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Great visit\"}"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(resp).at("/data/recap/id").asText();
    }

    private UUID insertEndedVisit(UUID userId, UUID dstId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO visits (id, user_id, destination_id, status, location_precision, started_at, ended_at)
                VALUES (?, ?, ?, 'ENDED', 'EXACT', now() - interval '20 minutes', now())
                """, id, userId, dstId);
        return id;
    }

    private UUID insertReadyPhotoWithS3Bytes(
            UUID userId, UUID visitId, UUID dstId, String precision, Instant capturedAt, byte[] jpegBytes) {
        UUID id = Ids.newId();
        String origKey = "photos/" + userId + "/orig/" + id + ".jpg";
        String thumbKey = "photos/" + userId + "/derived/" + id + "/thumb.jpg";
        String previewKey = "photos/" + userId + "/derived/" + id + "/preview.jpg";
        fakeS3.put(origKey, jpegBytes);
        fakeS3.put(thumbKey, jpegBytes);
        fakeS3.put(previewKey, jpegBytes);
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status, processed_at,
                                    thumbnail_asset_url, preview_asset_url)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'READY', now(), ?, ?)
                """, id, userId, visitId, dstId,
                "s3://hanoilens-media/" + origKey,
                Timestamp.from(capturedAt), precision,
                "s3://hanoilens-media/" + thumbKey,
                "s3://hanoilens-media/" + previewKey);
        return id;
    }

    private UUID insertProcessingPhoto(UUID userId, UUID visitId, UUID dstId) {
        UUID id = Ids.newId();
        jdbc.update("""
                INSERT INTO photos (id, user_id, visit_id, destination_id, original_asset_url,
                                    captured_at, location_precision, processing_status)
                VALUES (?, ?, ?, ?, ?, now(), 'DESTINATION', 'PROCESSING')
                """, id, userId, visitId, dstId, "s3://hanoilens-media/photos/" + userId + "/" + id + ".jpg");
        return id;
    }

    private UUID insertReadyRecap(UUID userId, UUID visitId, UUID photoId) {
        UUID recapId = Ids.newId();
        jdbc.update("""
                INSERT INTO recaps (id, user_id, visit_id, recap_type, summary_text, generated_at, status, created_at)
                VALUES (?, ?, ?, 'JOURNEY', 'Auto journey summary.', now(), 'READY', now())
                """, recapId, userId, visitId);
        jdbc.update("INSERT INTO recap_photos (recap_id, photo_id, sort_order) VALUES (?, ?, 1)", recapId, photoId);
        return recapId;
    }

    private JsonNode pollUntilStatus(String token, String path, String expectedStatus) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            String body = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            last = objectMapper.readTree(body);
            if (expectedStatus.equals(last.at("/data/status").asText())) {
                return last;
            }
            Thread.sleep(60);
        }
        throw new AssertionError("Timed out waiting for " + path + " to reach " + expectedStatus + "; last=" + last);
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws Exception {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                out.put(entry.getName(), zis.readAllBytes());
                zis.closeEntry();
            }
        }
        return out;
    }

    private static byte[] createJpegWithExif(int width, int height, int orientation) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(175, 115, 85));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(45, 95, 145));
            g.fillRect(20, 20, width - 40, height - 40);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        ImageIO.write(img, "jpeg", rawOut);
        byte[] raw = rawOut.toByteArray();

        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(tiff);
        out.writeByte('M');
        out.writeByte('M');
        out.writeShort(42);
        out.writeInt(8);

        int ifd0Start = 8;
        int ifd0Count = 5;
        int ifd0End = ifd0Start + 2 + ifd0Count * 12 + 4;
        byte[] makeBytes = "TestPhone\0".getBytes(StandardCharsets.US_ASCII);
        byte[] modelBytes = "Pixel\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serialBytes = "SN987654\0".getBytes(StandardCharsets.US_ASCII);

        int makeOffset = ifd0End;
        int modelOffset = makeOffset + makeBytes.length;
        int exifIfdOffset = modelOffset + modelBytes.length;
        int exifIfdSize = 2 + 12 + 4;
        int serialOffset = exifIfdOffset + exifIfdSize;
        int gpsIfdOffset = serialOffset + serialBytes.length;
        int gpsIfdSize = 2 + 4 * 12 + 4;
        int latRatOffset = gpsIfdOffset + gpsIfdSize;
        int lonRatOffset = latRatOffset + 24;

        out.writeShort(ifd0Count);
        writeIfdEntry(out, 0x010F, 2, makeBytes.length, makeOffset);
        writeIfdEntry(out, 0x0110, 2, modelBytes.length, modelOffset);
        writeIfdEntry(out, 0x0112, 3, 1, orientation << 16);
        writeIfdEntry(out, 0x8769, 4, 1, exifIfdOffset);
        writeIfdEntry(out, 0x8825, 4, 1, gpsIfdOffset);
        out.writeInt(0);

        out.write(makeBytes);
        out.write(modelBytes);

        out.writeShort(1);
        writeIfdEntry(out, 0xA431, 2, serialBytes.length, serialOffset);
        out.writeInt(0);
        out.write(serialBytes);

        out.writeShort(4);
        writeIfdEntry(out, 0x0001, 2, 2, ('N' << 24));
        writeIfdEntry(out, 0x0002, 5, 3, latRatOffset);
        writeIfdEntry(out, 0x0003, 2, 2, ('E' << 24));
        writeIfdEntry(out, 0x0004, 5, 3, lonRatOffset);
        out.writeInt(0);

        writeRational(out, 21, 1);
        writeRational(out, 1, 1);
        writeRational(out, 4260, 100);
        writeRational(out, 105, 1);
        writeRational(out, 50, 1);
        writeRational(out, 780, 100);
        out.flush();

        byte[] tiffBytes = tiff.toByteArray();
        byte[] exifHeader = new byte[] {'E', 'x', 'i', 'f', 0, 0};
        int segmentLength = 2 + exifHeader.length + tiffBytes.length;

        ByteArrayOutputStream combined = new ByteArrayOutputStream(raw.length + 2 + segmentLength);
        combined.write(raw, 0, 2); // SOI
        combined.write(0xFF);
        combined.write(0xE1);
        combined.write((segmentLength >> 8) & 0xFF);
        combined.write(segmentLength & 0xFF);
        combined.write(exifHeader);
        combined.write(tiffBytes);
        combined.write(raw, 2, raw.length - 2);
        return combined.toByteArray();
    }

    private static void writeIfdEntry(DataOutputStream out, int tag, int type, int count, int valueOrOffset)
            throws IOException {
        out.writeShort(tag);
        out.writeShort(type);
        out.writeInt(count);
        out.writeInt(valueOrOffset);
    }

    private static void writeRational(DataOutputStream out, int num, int den) throws IOException {
        out.writeInt(num);
        out.writeInt(den);
    }
}
