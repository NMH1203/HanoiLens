package vn.edu.usth.hanoilens.modules.recap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Pageable;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.AlbumExportRequest;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.CreateAlbumRequest;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.UpdateAlbumRequest;
import vn.edu.usth.hanoilens.modules.recap.entity.AlbumExport;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumExportRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.AlbumRepository;
import vn.edu.usth.hanoilens.modules.recap.repository.RecapRepository;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumExportRenderer.ExportPayload;
import vn.edu.usth.hanoilens.modules.recap.service.AlbumExportRenderer.ExportSection;

/**
 * Pure unit tests (no Docker required) verifying {@link AlbumLocationFormatter},
 * {@link AlbumExportRenderer} (ZIP EXIF stripping &amp; PDF Unicode/privacy rendering), strict
 * DTO unknown-field rejection, and {@link AlbumRecoveryService} orphan handling (Task T49).
 */
class AlbumExportUnitTest {

    private AlbumLocationFormatter formatter;
    private AlbumExportRenderer renderer;

    @BeforeEach
    void setUp() {
        formatter = new AlbumLocationFormatter();
        renderer = new AlbumExportRenderer();
    }

    @Test
    @DisplayName("T49: AlbumLocationFormatter enforces precision hierarchy and never emits coordinates")
    void locationFormatter_enforcesHierarchyAndRedaction() {
        DestinationRef vanMieu = new DestinationRef(
                UUID.randomUUID(), "van-mieu", "Văn Miếu - Quốc Tử Giám", "Đống Đa");

        assertThat(formatter.exceedsPhotoPrecision("DESTINATION", "DISTRICT")).isTrue();
        assertThat(formatter.exceedsPhotoPrecision("DISTRICT", "NONE")).isTrue();
        assertThat(formatter.exceedsPhotoPrecision("DESTINATION", "DESTINATION")).isFalse();
        assertThat(formatter.exceedsPhotoPrecision("DISTRICT", "EXACT")).isFalse();
        assertThat(formatter.exceedsPhotoPrecision("NONE", "NONE")).isFalse();

        assertThat(formatter.strictestAlbumPrecision(List.of("EXACT", "DISTRICT", "DESTINATION")))
                .isEqualTo("DISTRICT");
        assertThat(formatter.strictestAlbumPrecision(List.of("EXACT", "NONE")))
                .isEqualTo("NONE");
        assertThat(formatter.strictestAlbumPrecision(List.of("EXACT", "APPROXIMATE")))
                .isEqualTo("DESTINATION");

        // NONE: completely empty
        assertThat(formatter.formatDestinationLabel("NONE", vanMieu)).isEmpty();
        assertThat(formatter.formatExportLocationLine("NONE", vanMieu)).isEmpty();

        // DISTRICT: district only, never specific heritage name
        assertThat(formatter.formatDestinationLabel("DISTRICT", vanMieu))
                .isEqualTo("Đống Đa, Hà Nội")
                .doesNotContain("Văn Miếu");
        assertThat(formatter.formatExportLocationLine("DISTRICT", vanMieu))
                .isEqualTo("Đống Đa, Hà Nội")
                .doesNotContain("Văn Miếu");

        // DESTINATION: heritage name (+ district for export line), never coordinates
        assertThat(formatter.formatDestinationLabel("DESTINATION", vanMieu))
                .isEqualTo("Văn Miếu - Quốc Tử Giám");
        assertThat(formatter.formatExportLocationLine("DESTINATION", vanMieu))
                .isEqualTo("Văn Miếu - Quốc Tử Giám, Đống Đa");
    }

    @Test
    @DisplayName("T49: AlbumExportRenderer strips 100% EXIF GPS/device tags in JPEG_ZIP and renders valid Unicode PDF")
    void renderer_stripsExifInZipAndRendersPrivacySafePdf() throws Exception {
        byte[] jpegWithExif = createJpegWithFakeExifMarkers(320, 240);
        Metadata beforeMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegWithExif));
        assertThat(beforeMeta.getDirectoriesOfType(GpsDirectory.class)).isNotEmpty();
        assertThat(beforeMeta.getDirectoriesOfType(ExifIFD0Directory.class)).isNotEmpty();

        ExportPayload destPayload = new ExportPayload(
                "Một sáng ở Văn Miếu",
                "TIMELINE",
                "DESTINATION",
                List.of(new ExportSection(
                        "Văn Miếu - Quốc Tử Giám, Đống Đa",
                        Instant.parse("2026-11-07T02:30:00Z"),
                        List.of(jpegWithExif, jpegWithExif))));

        // 1. JPEG_ZIP verification
        byte[] zipBytes = renderer.renderZip(destPayload);
        Map<String, byte[]> entries = unzip(zipBytes);
        assertThat(entries.keySet()).containsExactlyInAnyOrder("01_photo.jpg", "02_photo.jpg", "album_info.txt");

        String infoTxt = new String(entries.get("album_info.txt"), StandardCharsets.UTF_8);
        assertThat(infoTxt).contains("Một sáng ở Văn Miếu")
                .contains("Văn Miếu - Quốc Tử Giám, Đống Đa")
                .contains("Photos: 2")
                .doesNotContain("21.0285");

        for (String photoEntry : List.of("01_photo.jpg", "02_photo.jpg")) {
            byte[] photoBytes = entries.get(photoEntry);
            Metadata meta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(photoBytes));
            assertThat(meta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
            assertThat(meta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
            assertThat(meta.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(photoBytes));
            assertThat(decoded).isNotNull();
            assertThat(decoded.getWidth()).isEqualTo(320);
            assertThat(decoded.getHeight()).isEqualTo(240);
        }

        // 2. PDF verification (DESTINATION precision)
        byte[] pdfBytes = renderer.renderPdf(destPayload);
        try (PdfReader reader = new PdfReader(pdfBytes)) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
            StringBuilder extracted = new StringBuilder();
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int p = 1; p <= reader.getNumberOfPages(); p++) {
                extracted.append(extractor.getTextFromPage(p)).append('\n');
            }
            assertThat(extracted.toString())
                    .contains("Một sáng ở Văn Miếu")
                    .contains("Văn Miếu - Quốc Tử Giám, Đống Đa")
                    .doesNotContain("21.0285");

            // Verify embedded JPEG XObject streams inside the PDF also carry 0 EXIF GPS/device tags
            int embeddedImagesChecked = 0;
            for (int i = 1; i < reader.getXrefSize(); i++) {
                PdfObject obj = reader.getPdfObject(i);
                if (obj instanceof PRStream stream && PdfName.IMAGE.equals(stream.getAsName(PdfName.SUBTYPE))) {
                    byte[] rawImg = PdfReader.getStreamBytesRaw(stream);
                    Metadata imgMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(rawImg));
                    assertThat(imgMeta.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
                    assertThat(imgMeta.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
                    assertThat(imgMeta.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
                    embeddedImagesChecked++;
                }
            }
            assertThat(embeddedImagesChecked).isEqualTo(2);
        }

        // 3. NONE precision must omit all location text in both ZIP and PDF
        ExportPayload nonePayload = new ExportPayload(
                "Ảnh kỷ niệm",
                "POSTCARD",
                "NONE",
                List.of(new ExportSection("", Instant.parse("2026-11-07T02:30:00Z"), List.of(jpegWithExif))));

        Map<String, byte[]> noneZip = unzip(renderer.renderZip(nonePayload));
        String noneInfo = new String(noneZip.get("album_info.txt"), StandardCharsets.UTF_8);
        assertThat(noneInfo).doesNotContain("Location:").doesNotContain("Hà Nội").doesNotContain("Đống Đa");

        byte[] nonePdf = renderer.renderPdf(nonePayload);
        try (PdfReader reader = new PdfReader(nonePdf)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Ảnh kỷ niệm").doesNotContain("Hà Nội").doesNotContain("Văn Miếu");
        }
    }

    @Test
    @DisplayName("T49: Album DTOs reject unknown JSON properties even when FAIL_ON_UNKNOWN_PROPERTIES is disabled")
    void albumDtos_rejectUnknownJsonProperties() {
        ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"title\":\"Test\",\"visitIds\":[\"v1\"],\"photoIds\":[\"p1\"],\"layout\":\"TIMELINE\","
                        + "\"locationPrecision\":\"NONE\",\"extra\":true}",
                CreateAlbumRequest.class)).isInstanceOf(Exception.class);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"title\":\"Test\",\"unknownField\":123}",
                UpdateAlbumRequest.class)).isInstanceOf(Exception.class);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"format\":\"PDF\",\"extra\":\"nope\"}",
                AlbumExportRequest.class)).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("T49: AlbumRecoveryService marks orphaned export FAILED instead of skipping indefinitely")
    @SuppressWarnings("unchecked")
    void recoveryService_marksOrphanedExportFailed() {
        AlbumRepository albumRepo = mock(AlbumRepository.class);
        AlbumExportRepository exportRepo = mock(AlbumExportRepository.class);
        RecapRepository recapRepo = mock(RecapRepository.class);
        AlbumStateService albumState = mock(AlbumStateService.class);
        AlbumExportStateService exportState = mock(AlbumExportStateService.class);
        ObjectProvider<AlbumComposeListener> composeProvider = mock(ObjectProvider.class);
        ObjectProvider<AlbumExportListener> exportProvider = mock(ObjectProvider.class);
        AlbumExportListener exportListener = mock(AlbumExportListener.class);
        when(exportProvider.getIfAvailable()).thenReturn(exportListener);

        UUID exportId = UUID.randomUUID();
        UUID missingAlbumId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        AlbumExport orphaned = AlbumExport.forJourneyAlbum(
                exportId, missingAlbumId, userId, AlbumExport.FORMAT_PDF, Instant.now().minusSeconds(600));

        when(exportRepo.findInterruptedExports(any(), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(orphaned));
        when(albumRepo.existsById(missingAlbumId)).thenReturn(false);

        AlbumRecoveryService recovery = new AlbumRecoveryService(
                albumRepo, exportRepo, recapRepo, albumState, exportState,
                composeProvider, exportProvider, true, 120);

        int dispatched = recovery.recoverInterruptedExports(Duration.ofSeconds(60));
        assertThat(dispatched).isZero();
        verify(exportState).markFailedIfPending(exportId, AlbumExportListener.CODE_ALBUM_NOT_FOUND);
        verify(exportListener, never()).processExportAsync(any(), any());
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

    private static byte[] createJpegWithFakeExifMarkers(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(180, 120, 90));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(40, 80, 130));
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
        int ifd0Count = 4;
        int ifd0End = ifd0Start + 2 + ifd0Count * 12 + 4;
        byte[] makeBytes = "TestPhone\0".getBytes(StandardCharsets.US_ASCII);
        byte[] modelBytes = "Pixel\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serialBytes = "SN123456\0".getBytes(StandardCharsets.US_ASCII);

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
        combined.write(raw, 0, 2);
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
