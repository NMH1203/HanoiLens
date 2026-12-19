package vn.edu.usth.hanoilens.modules.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;

class ImageProcessingServiceTest {

    private MediaProperties properties;
    private ImageProcessingService processingService;

    @BeforeEach
    void setUp() {
        properties = new MediaProperties();
        ImageValidationService validationService = new ImageValidationService(properties);
        processingService = new ImageProcessingService(validationService, properties);
    }

    @Test
    @DisplayName("T24: Normalizes EXIF Orientation 6 (90° CW) and strips 100% of GPS, Make, Model, and Serial EXIF")
    void process_normalizesOrientation6AndStripsAllExifMetadata() throws Exception {
        byte[] jpegWithExif = createJpegWithExif(120, 80, 6);

        // Sanity check: confirm test fixture genuinely contains Orientation=6, GPS, Make, Model, and BodySerialNumber
        Metadata inputMeta = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegWithExif));
        ExifIFD0Directory inputIfd0 = inputMeta.getFirstDirectoryOfType(ExifIFD0Directory.class);
        ExifSubIFDDirectory inputSubIfd = inputMeta.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
        GpsDirectory inputGps = inputMeta.getFirstDirectoryOfType(GpsDirectory.class);
        assertThat(inputIfd0).isNotNull();
        assertThat(inputIfd0.getInt(ExifIFD0Directory.TAG_ORIENTATION)).isEqualTo(6);
        assertThat(inputIfd0.getString(ExifIFD0Directory.TAG_MAKE)).isEqualTo("TestPhone");
        assertThat(inputIfd0.getString(ExifIFD0Directory.TAG_MODEL)).isEqualTo("Pixel");
        assertThat(inputSubIfd).isNotNull();
        assertThat(inputSubIfd.getString(ExifSubIFDDirectory.TAG_BODY_SERIAL_NUMBER)).isEqualTo("SN123456");
        assertThat(inputGps).isNotNull();
        assertThat(inputGps.getGeoLocation()).isNotNull();

        ProcessedVariants variants = processingService.process(jpegWithExif, "image/jpeg");

        assertThat(variants.outputContentType()).isEqualTo("image/jpeg");

        BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(variants.thumbnailBytes()));
        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(variants.previewBytes()));

        // Orientation 6 rotates 120x80 landscape into 80x120 portrait (height > width)
        assertThat(thumb.getWidth()).isEqualTo(80);
        assertThat(thumb.getHeight()).isEqualTo(120);
        assertThat(preview.getWidth()).isEqualTo(80);
        assertThat(preview.getHeight()).isEqualTo(120);

        // Input had red quadrant in top-left (x<60, y<40); after 90° CW rotation it must be in top-right (x>40, y<60)
        Color topRight = new Color(preview.getRGB(65, 20));
        assertThat(topRight.getRed()).isGreaterThan(180);
        assertThat(topRight.getBlue()).isLessThan(80);

        // Both derived variants must have zero GPS and zero EXIF device/orientation metadata
        assertStrippedOfExifAndGps(variants.thumbnailBytes());
        assertStrippedOfExifAndGps(variants.previewBytes());
    }

    @Test
    @DisplayName("T24: Resizes oversized rotated JPEG to thumbnail (<=400px) and preview (<=1280px) preserving aspect ratio")
    void process_resizesLargeRotatedJpegProportionally() throws Exception {
        byte[] largeJpeg = createJpegWithExif(2400, 1600, 6);

        ProcessedVariants variants = processingService.process(largeJpeg, "image/jpeg");

        BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(variants.thumbnailBytes()));
        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(variants.previewBytes()));

        // Rotated 2400x1600 -> 1600x2400 portrait -> thumb 267x400, preview 853x1280
        assertThat(thumb.getWidth()).isEqualTo(267);
        assertThat(thumb.getHeight()).isEqualTo(400);
        assertThat(preview.getWidth()).isEqualTo(853);
        assertThat(preview.getHeight()).isEqualTo(1280);

        assertStrippedOfExifAndGps(variants.thumbnailBytes());
        assertStrippedOfExifAndGps(variants.previewBytes());
    }

    @ParameterizedTest
    @CsvSource({
            "1, 120, 80, R, G, B, Y",
            "2, 120, 80, G, R, Y, B",
            "3, 120, 80, Y, B, G, R",
            "4, 120, 80, B, Y, R, G",
            "5,  80, 120, R, B, G, Y",
            "6,  80, 120, B, R, Y, G",
            "7,  80, 120, Y, G, B, R",
            "8,  80, 120, G, Y, R, B"
    })
    @DisplayName("T24: Verifies dimensions, exact 4-corner pixel orientation, and EXIF stripping for all EXIF orientations 1..8")
    void process_supportsAllExifOrientations(
            int orientation,
            int expectedW,
            int expectedH,
            String expectedTl,
            String expectedTr,
            String expectedBl,
            String expectedBr) throws Exception {
        byte[] jpeg = createJpegWithExif(120, 80, orientation);

        ProcessedVariants variants = processingService.process(jpeg, "image/jpeg");

        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(variants.previewBytes()));
        assertThat(preview.getWidth()).isEqualTo(expectedW);
        assertThat(preview.getHeight()).isEqualTo(expectedH);

        // Sample the center of each quadrant to confirm rotation/flip direction (not just aspect ratio)
        int qx1 = expectedW / 4;
        int qx2 = (expectedW * 3) / 4;
        int qy1 = expectedH / 4;
        int qy2 = (expectedH * 3) / 4;
        assertThat(classifyMarkerColor(preview.getRGB(qx1, qy1))).as("orientation %d TL", orientation).isEqualTo(expectedTl);
        assertThat(classifyMarkerColor(preview.getRGB(qx2, qy1))).as("orientation %d TR", orientation).isEqualTo(expectedTr);
        assertThat(classifyMarkerColor(preview.getRGB(qx1, qy2))).as("orientation %d BL", orientation).isEqualTo(expectedBl);
        assertThat(classifyMarkerColor(preview.getRGB(qx2, qy2))).as("orientation %d BR", orientation).isEqualTo(expectedBr);

        assertStrippedOfExifAndGps(variants.thumbnailBytes());
        assertStrippedOfExifAndGps(variants.previewBytes());
    }

    @Test
    @DisplayName("T24: Transparent ARGB PNG is flattened onto white RGB canvas and encoded cleanly as EXIF-free JPEG")
    void process_transparentPngConvertsCleanlyToRgbJpeg() throws Exception {
        BufferedImage argb = new BufferedImage(1600, 800, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = argb.createGraphics();
        try {
            // Leave background fully transparent; draw opaque green square in the center
            g.setColor(new Color(20, 160, 60, 255));
            g.fillRect(600, 200, 400, 400);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        assertThat(ImageIO.write(argb, "png", pngOut)).isTrue();

        ProcessedVariants variants = processingService.process(pngOut.toByteArray(), "image/png");

        BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(variants.thumbnailBytes()));
        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(variants.previewBytes()));
        assertThat(thumb.getWidth()).isEqualTo(400);
        assertThat(thumb.getHeight()).isEqualTo(200);
        assertThat(preview.getWidth()).isEqualTo(1280);
        assertThat(preview.getHeight()).isEqualTo(640);

        // Transparent corner must be white (flattened), not pink or black
        Color corner = new Color(thumb.getRGB(5, 5));
        assertThat(corner.getRed()).isGreaterThan(240);
        assertThat(corner.getGreen()).isGreaterThan(240);
        assertThat(corner.getBlue()).isGreaterThan(240);

        assertStrippedOfExifAndGps(variants.thumbnailBytes());
        assertStrippedOfExifAndGps(variants.previewBytes());
    }

    @Test
    @DisplayName("T24/T39: Computes higher Laplacian sharpness for crisp images and stable dHash for near-duplicates")
    void process_computesSharpnessAndPerceptualHash() throws Exception {
        // Sharp checkerboard-like pattern vs flat/low-frequency gradient
        BufferedImage sharp = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        BufferedImage sharpSlightlyBrighter = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        BufferedImage blurry = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        BufferedImage distinct = new BufferedImage(320, 240, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 240; y++) {
            for (int x = 0; x < 320; x++) {
                boolean cell = ((x / 16) + (y / 16)) % 2 == 0;
                int v = cell ? 220 : 30;
                int vBright = cell ? 235 : 45;
                sharp.setRGB(x, y, new Color(v, v, v).getRGB());
                sharpSlightlyBrighter.setRGB(x, y, new Color(vBright, vBright, vBright).getRGB());

                int flat = 120 + (x / 40);
                blurry.setRGB(x, y, new Color(flat, flat, flat).getRGB());

                int inv = ((x / 40) % 2 == 0) ? 20 : 240;
                distinct.setRGB(x, y, new Color(inv, inv, inv).getRGB());
            }
        }
        ByteArrayOutputStream sharpOut = new ByteArrayOutputStream();
        ByteArrayOutputStream dupOut = new ByteArrayOutputStream();
        ByteArrayOutputStream blurryOut = new ByteArrayOutputStream();
        ByteArrayOutputStream distinctOut = new ByteArrayOutputStream();
        ImageIO.write(sharp, "png", sharpOut);
        ImageIO.write(sharpSlightlyBrighter, "png", dupOut);
        ImageIO.write(blurry, "png", blurryOut);
        ImageIO.write(distinct, "png", distinctOut);

        ProcessedVariants sharpRes = processingService.process(sharpOut.toByteArray(), "image/png");
        ProcessedVariants dupRes = processingService.process(dupOut.toByteArray(), "image/png");
        ProcessedVariants blurryRes = processingService.process(blurryOut.toByteArray(), "image/png");
        ProcessedVariants distinctRes = processingService.process(distinctOut.toByteArray(), "image/png");

        assertThat(sharpRes.sharpnessScore()).isNotNull().isGreaterThan(blurryRes.sharpnessScore() * 10.0);
        assertThat(sharpRes.perceptualHash()).hasSize(16);
        assertThat(dupRes.perceptualHash()).hasSize(16);
        long sharpBits = Long.parseUnsignedLong(sharpRes.perceptualHash(), 16);
        long dupBits = Long.parseUnsignedLong(dupRes.perceptualHash(), 16);
        long distinctBits = Long.parseUnsignedLong(distinctRes.perceptualHash(), 16);
        assertThat(Long.bitCount(sharpBits ^ dupBits)).isLessThanOrEqualTo(4);
        assertThat(Long.bitCount(sharpBits ^ distinctBits)).isGreaterThan(8);
    }

    @Test
    @DisplayName("T24: Malicious non-image payload is rejected by embedded T23 validation before processing")
    void process_rejectsInvalidPayload() {
        byte[] script = "#!/bin/sh\nrm -rf /\n".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> processingService.process(script, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE));
    }

    static void assertStrippedOfExifAndGps(byte[] jpegBytes) throws Exception {
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpegBytes));
        assertThat(metadata.getDirectoriesOfType(GpsDirectory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifIFD0Directory.class)).isEmpty();
        assertThat(metadata.getDirectoriesOfType(ExifSubIFDDirectory.class)).isEmpty();
    }

    /**
     * Classifies a JPEG-compressed quadrant sample into one of the four corner markers:
     * R (Red), G (Green), B (Blue), Y (Yellow).
     */
    private static String classifyMarkerColor(int rgb) {
        Color c = new Color(rgb);
        int r = c.getRed();
        int g = c.getGreen();
        int b = c.getBlue();
        if (r > 180 && g > 180 && b < 90) {
            return "Y";
        }
        if (r > 180 && g < 90 && b < 90) {
            return "R";
        }
        if (r < 90 && g > 160 && b < 90) {
            return "G";
        }
        if (r < 90 && g < 110 && b > 160) {
            return "B";
        }
        throw new AssertionError("Unexpected RGB color after JPEG round-trip: (" + r + "," + g + "," + b + ")");
    }

    /**
     * Builds a clean synthetic JPEG with 4 distinct color quadrants (TL=Red, TR=Green, BL=Blue, BR=Yellow)
     * and a valid TIFF big-endian EXIF APP1 block containing:
     * Make="TestPhone", Model="Pixel", Orientation={orientation}, BodySerialNumber="SN123456",
     * and synthetic Hanoi GPS coordinates (21.0285 N, 105.8355 E).
     */
    static byte[] createJpegWithExif(int width, int height, int orientation) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            int halfW = width / 2;
            int halfH = height / 2;
            g.setColor(new Color(230, 30, 30));   // TL = Red
            g.fillRect(0, 0, halfW, halfH);
            g.setColor(new Color(30, 210, 40));   // TR = Green
            g.fillRect(halfW, 0, width - halfW, halfH);
            g.setColor(new Color(30, 60, 230));   // BL = Blue
            g.fillRect(0, halfH, halfW, height - halfH);
            g.setColor(new Color(240, 225, 30));  // BR = Yellow
            g.fillRect(halfW, halfH, width - halfW, height - halfH);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, "jpeg", jpegOut)).isTrue();
        byte[] rawJpeg = jpegOut.toByteArray();

        byte[] app1 = buildExifApp1Segment(orientation);
        ByteArrayOutputStream combined = new ByteArrayOutputStream(rawJpeg.length + app1.length);
        combined.write(rawJpeg, 0, 2); // SOI (FF D8)
        combined.write(app1);
        combined.write(rawJpeg, 2, rawJpeg.length - 2);
        return combined.toByteArray();
    }

    private static byte[] buildExifApp1Segment(int orientation) {
        byte[] make = "TestPhone\0".getBytes(StandardCharsets.US_ASCII);
        byte[] model = "Pixel\0".getBytes(StandardCharsets.US_ASCII);
        byte[] serial = "SN123456\0".getBytes(StandardCharsets.US_ASCII);

        int ifd0Offset = 8;
        int ifd0Size = 2 + 5 * 12 + 4; // 66 -> ends at 74
        int exifSubIfdOffset = ifd0Offset + ifd0Size; // 74
        int exifSubIfdSize = 2 + 1 * 12 + 4; // 18 -> ends at 92
        int gpsIfdOffset = exifSubIfdOffset + exifSubIfdSize; // 92
        int gpsIfdSize = 2 + 4 * 12 + 4; // 54 -> ends at 146

        int makeOffset = gpsIfdOffset + gpsIfdSize;
        int modelOffset = makeOffset + make.length;
        int serialOffset = modelOffset + model.length;
        int gpsLatOffset = serialOffset + serial.length;
        int gpsLonOffset = gpsLatOffset + 24;
        int tiffTotalSize = gpsLonOffset + 24;

        ByteBuffer tiff = ByteBuffer.allocate(tiffTotalSize).order(ByteOrder.BIG_ENDIAN);
        // TIFF header
        tiff.put((byte) 'M').put((byte) 'M');
        tiff.putShort((short) 42);
        tiff.putInt(ifd0Offset);

        // IFD0 (5 entries sorted by tag ID)
        tiff.putShort((short) 5);
        putIfdEntry(tiff, 0x010F, 2, make.length, makeOffset);                // Make
        putIfdEntry(tiff, 0x0110, 2, model.length, modelOffset);              // Model
        putIfdEntry(tiff, 0x0112, 3, 1, (orientation & 0xFFFF) << 16);        // Orientation (SHORT inline)
        putIfdEntry(tiff, 0x8769, 4, 1, exifSubIfdOffset);                    // ExifOffset
        putIfdEntry(tiff, 0x8825, 4, 1, gpsIfdOffset);                        // GPSInfo
        tiff.putInt(0);

        // ExifSubIFD (1 entry)
        tiff.putShort((short) 1);
        putIfdEntry(tiff, 0xA431, 2, serial.length, serialOffset);            // BodySerialNumber
        tiff.putInt(0);

        // GPS IFD (4 entries)
        tiff.putShort((short) 4);
        putIfdEntry(tiff, 0x0001, 2, 2, ('N' << 24));                         // GPSLatitudeRef = "N\0"
        putIfdEntry(tiff, 0x0002, 5, 3, gpsLatOffset);                        // GPSLatitude
        putIfdEntry(tiff, 0x0003, 2, 2, ('E' << 24));                         // GPSLongitudeRef = "E\0"
        putIfdEntry(tiff, 0x0004, 5, 3, gpsLonOffset);                        // GPSLongitude
        tiff.putInt(0);

        // Data payload
        tiff.put(make);
        tiff.put(model);
        tiff.put(serial);
        // 21° 01' 42.60" N
        tiff.putInt(21).putInt(1).putInt(1).putInt(1).putInt(4260).putInt(100);
        // 105° 50' 07.90" E
        tiff.putInt(105).putInt(1).putInt(50).putInt(1).putInt(790).putInt(100);

        byte[] tiffBytes = tiff.array();
        byte[] exifHeader = {'E', 'x', 'i', 'f', 0x00, 0x00};
        ByteBuffer app1 = ByteBuffer.allocate(2 + 2 + exifHeader.length + tiffBytes.length)
                .order(ByteOrder.BIG_ENDIAN);
        app1.put((byte) 0xFF).put((byte) 0xE1);
        app1.putShort((short) (2 + exifHeader.length + tiffBytes.length));
        app1.put(exifHeader);
        app1.put(tiffBytes);
        return app1.array();
    }

    private static void putIfdEntry(ByteBuffer buf, int tag, int type, int count, int valueOrOffset) {
        buf.putShort((short) tag);
        buf.putShort((short) type);
        buf.putInt(count);
        buf.putInt(valueOrOffset);
    }
}
