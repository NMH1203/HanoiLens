package vn.edu.usth.hanoilens.modules.recap.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.plugins.jpeg.JPEGImageWriteParam;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.stereotype.Component;

/**
 * Pure Java renderer producing EXIF-free {@code JPEG_ZIP} archives and Vietnamese-Unicode
 * {@code PDF} travel journals from derived album photos (Task T49).
 *
 * <p>Every embedded JPEG is re-encoded onto a clean {@link BufferedImage#TYPE_INT_RGB} raster so
 * zero GPS, device, XMP, or IPTC metadata can ever survive into exported artifacts.
 */
@Component
public class AlbumExportRenderer {

    private static final String BODY_FONT_RESOURCE = "media/fonts/DroidSans.ttf";
    private static final String TITLE_FONT_RESOURCE = "media/fonts/DroidSerif-Bold.ttf";
    private static final ZoneId HANOI_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.forLanguageTag("vi-VN")).withZone(HANOI_ZONE);
    private static final float JPEG_QUALITY = 0.90f;

    public record ExportSection(
            String locationLine,
            Instant capturedAt,
            List<byte[]> derivedPhotoBytes
    ) {
    }

    public record ExportPayload(
            String title,
            String layout,
            String locationPrecision,
            List<ExportSection> sections
    ) {
    }

    public byte[] renderZip(ExportPayload payload) {
        if (payload == null || payload.sections() == null || payload.sections().isEmpty()) {
            throw new IllegalArgumentException("Album export requires at least one photo section.");
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream(32_768);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            int photoIndex = 1;
            StringBuilder info = new StringBuilder();
            info.append("Title: ").append(safeText(payload.title())).append('\n');
            info.append("Layout: ").append(safeText(payload.layout())).append('\n');

            for (ExportSection section : payload.sections()) {
                if (section.locationLine() != null && !section.locationLine().isBlank()) {
                    info.append("Location: ").append(section.locationLine()).append('\n');
                }
                if (section.capturedAt() != null) {
                    info.append("Captured: ").append(DATE_FORMAT.format(section.capturedAt())).append('\n');
                }
                for (byte[] rawBytes : section.derivedPhotoBytes()) {
                    byte[] cleanJpeg = reencodeCleanJpeg(rawBytes);
                    String entryName = String.format(Locale.ROOT, "%02d_photo.jpg", photoIndex++);
                    zos.putNextEntry(new ZipEntry(entryName));
                    zos.write(cleanJpeg);
                    zos.closeEntry();
                }
            }

            if (photoIndex == 1) {
                throw new IllegalStateException("No readable photos available for ZIP export.");
            }

            info.append("Photos: ").append(photoIndex - 1).append('\n');
            zos.putNextEntry(new ZipEntry("album_info.txt"));
            zos.write(info.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();
            return baos.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build album ZIP archive.", ex);
        }
    }

    public byte[] renderPdf(ExportPayload payload) {
        if (payload == null || payload.sections() == null || payload.sections().isEmpty()) {
            throw new IllegalArgumentException("Album export requires at least one photo section.");
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream(65_536);
        Document document = new Document(PageSize.A4, 36f, 36f, 42f, 42f);
        try {
            PdfWriter.getInstance(document, baos);
            document.addTitle(safeText(payload.title()));
            document.addCreator("Hanoi Lens");
            document.open();

            BaseFont titleBase = loadEmbeddedFont(TITLE_FONT_RESOURCE);
            BaseFont bodyBase = loadEmbeddedFont(BODY_FONT_RESOURCE);
            Font titleFont = titleBase != null
                    ? new Font(titleBase, 20f, Font.NORMAL, new Color(34, 28, 24))
                    : new Font(Font.HELVETICA, 20f, Font.BOLD, new Color(34, 28, 24));
            Font sectionFont = titleBase != null
                    ? new Font(titleBase, 13f, Font.NORMAL, new Color(110, 45, 32))
                    : new Font(Font.HELVETICA, 13f, Font.BOLD, new Color(110, 45, 32));
            Font metaFont = bodyBase != null
                    ? new Font(bodyBase, 10f, Font.NORMAL, new Color(95, 90, 85))
                    : new Font(Font.HELVETICA, 10f, Font.NORMAL, new Color(95, 90, 85));

            Paragraph heading = new Paragraph(safeText(payload.title()), titleFont);
            heading.setSpacingAfter(6f);
            document.add(heading);

            int totalPhotos = payload.sections().stream()
                    .mapToInt(s -> s.derivedPhotoBytes().size())
                    .sum();
            Paragraph subtitle = new Paragraph(
                    String.format(Locale.ROOT, "Hanoi Lens · %s · %d photos", safeText(payload.layout()), totalPhotos),
                    metaFont);
            subtitle.setSpacingAfter(16f);
            document.add(subtitle);

            float maxImageWidth = PageSize.A4.getWidth() - 72f;
            float maxImageHeight = 360f;
            int renderedPhotos = 0;

            for (ExportSection section : payload.sections()) {
                boolean hasLocation = section.locationLine() != null && !section.locationLine().isBlank();
                if (hasLocation) {
                    Paragraph loc = new Paragraph(section.locationLine(), sectionFont);
                    loc.setSpacingBefore(10f);
                    loc.setSpacingAfter(2f);
                    document.add(loc);
                }
                if (section.capturedAt() != null) {
                    Paragraph ts = new Paragraph(DATE_FORMAT.format(section.capturedAt()), metaFont);
                    ts.setSpacingBefore(hasLocation ? 0f : 8f);
                    ts.setSpacingAfter(8f);
                    document.add(ts);
                }
                for (byte[] rawBytes : section.derivedPhotoBytes()) {
                    byte[] cleanJpeg = reencodeCleanJpeg(rawBytes);
                    Image img = Image.getInstance(cleanJpeg);
                    img.scaleToFit(maxImageWidth, maxImageHeight);
                    img.setAlignment(Element.ALIGN_CENTER);
                    img.setSpacingAfter(12f);
                    document.add(img);
                    renderedPhotos++;
                }
            }

            if (renderedPhotos == 0) {
                throw new IllegalStateException("No readable photos available for PDF export.");
            }
            document.close();
            return baos.toByteArray();
        } catch (DocumentException | IOException ex) {
            if (document.isOpen()) {
                document.close();
            }
            throw new IllegalStateException("Failed to render album PDF document.", ex);
        }
    }

    /**
     * Re-encodes any readable raster image onto a clean {@link BufferedImage#TYPE_INT_RGB} JPEG
     * without copying any EXIF, GPS, device, XMP, or IPTC segments.
     */
    public byte[] reencodeCleanJpeg(byte[] imageBytes) throws IOException {
        if (imageBytes == null || imageBytes.length == 0) {
            throw new IOException("Empty image bytes.");
        }
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(imageBytes));
        if (decoded == null) {
            throw new IOException("Unsupported or corrupted image bytes.");
        }
        BufferedImage rgb = new BufferedImage(decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
            g.drawImage(decoded, 0, 0, null);
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(16_384);
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IOException("No JPEG ImageWriter available.");
        }
        ImageWriter writer = writers.next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            JPEGImageWriteParam params = new JPEGImageWriteParam(Locale.ROOT);
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(rgb, null, null), params);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static BaseFont loadEmbeddedFont(String classpathResource) {
        try (InputStream in = AlbumExportRenderer.class.getClassLoader().getResourceAsStream(classpathResource)) {
            if (in == null) {
                return null;
            }
            byte[] ttfBytes = in.readAllBytes();
            String virtualName = classpathResource.substring(classpathResource.lastIndexOf('/') + 1);
            return BaseFont.createFont(virtualName, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, ttfBytes, null);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String safeText(String value) {
        return value == null ? "" : value.trim();
    }
}
