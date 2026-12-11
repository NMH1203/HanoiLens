package vn.edu.usth.hanoilens.modules.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;

class ImageValidationServiceTest {

    private MediaProperties properties;
    private ImageValidationService validationService;

    @BeforeEach
    void setUp() {
        properties = new MediaProperties();
        validationService = new ImageValidationService(properties);
    }

    @Test
    @DisplayName("Valid JPEG passes all 4 layers and returns verified dimensions and content type")
    void validateAndDecode_validJpeg() throws IOException {
        byte[] jpegBytes = createSampleImageBytes("jpeg", 100, 80);

        ValidatedImage result = validationService.validateAndDecode(jpegBytes, "image/jpeg");

        assertThat(result).isNotNull();
        assertThat(result.detectedContentType()).isEqualTo("image/jpeg");
        assertThat(result.width()).isEqualTo(100);
        assertThat(result.height()).isEqualTo(80);
        assertThat(result.image().getWidth()).isEqualTo(100);
        assertThat(result.image().getHeight()).isEqualTo(80);
    }

    @Test
    @DisplayName("Valid camera JPEG with EXIF APP1 segment and benign trailing 0x00 padding passes validation")
    void validateAndDecode_acceptsCameraJpegWithExifAndTrailingZeroPadding() throws IOException {
        byte[] baseJpeg = createSampleImageBytes("jpeg", 100, 80);
        byte[] exifApp1 = {
                (byte) 0xFF, (byte) 0xE1, 0x00, 0x10,
                'E', 'x', 'i', 'f', 0x00, 0x00,
                'M', 'M', 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08
        };
        // Insert APP1 right after SOI (FF D8) and append 4 benign 0x00 padding bytes after EOI (FF D9)
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(baseJpeg, 0, 2);
        out.write(exifApp1);
        out.write(baseJpeg, 2, baseJpeg.length - 2);
        out.write(new byte[] {0x00, 0x00, 0x00, 0x00});

        ValidatedImage result = validationService.validateAndDecode(out.toByteArray(), "image/jpeg");

        assertThat(result.detectedContentType()).isEqualTo("image/jpeg");
        assertThat(result.width()).isEqualTo(100);
        assertThat(result.height()).isEqualTo(80);
    }

    @Test
    @DisplayName("Valid PNG passes all 4 layers (including when declaredContentType is null)")
    void validateAndDecode_validPng() throws IOException {
        byte[] pngBytes = createSampleImageBytes("png", 100, 80);

        ValidatedImage withDeclared = validationService.validateAndDecode(pngBytes, "image/png");
        assertThat(withDeclared.detectedContentType()).isEqualTo("image/png");
        assertThat(withDeclared.width()).isEqualTo(100);
        assertThat(withDeclared.height()).isEqualTo(80);

        ValidatedImage withoutDeclared = validationService.validateAndDecode(pngBytes, null);
        assertThat(withoutDeclared.detectedContentType()).isEqualTo("image/png");
        assertThat(withoutDeclared.width()).isEqualTo(100);
        assertThat(withoutDeclared.height()).isEqualTo(80);
    }

    @Test
    @DisplayName("Layer 1: Empty or null payload is rejected with INVALID_IMAGE")
    void validateAndDecode_rejectsEmptyOrNull() {
        assertThatThrownBy(() -> validationService.validateAndDecode(new byte[0], "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));

        assertThatThrownBy(() -> validationService.validateAndDecode(null, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));
    }

    @Test
    @DisplayName("Layer 1: Payload exceeding maxFileBytes is rejected with TOO_LARGE")
    void validateAndDecode_rejectsOversizedPayload() {
        properties.setMaxFileBytes(1024);
        byte[] oversized = new byte[1025];
        oversized[0] = (byte) 0xFF;
        oversized[1] = (byte) 0xD8;
        oversized[2] = (byte) 0xFF;

        assertThatThrownBy(() -> validationService.validateAndDecode(oversized, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_TOO_LARGE));
    }

    @Test
    @DisplayName("Layer 2 (TM-3.3): Shell script renamed to .jpg is rejected with UNSUPPORTED_MEDIA_TYPE")
    void validateAndDecode_rejectsDisguisedScript() {
        byte[] script = "#!/bin/sh\nrm -rf /\n".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> validationService.validateAndDecode(script, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE));
    }

    @Test
    @DisplayName("Layer 2 (TM-3.3): GIF signature is rejected with UNSUPPORTED_MEDIA_TYPE")
    void validateAndDecode_rejectsGifFormat() {
        byte[] gifHeader = "GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> validationService.validateAndDecode(gifHeader, null))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE));
    }

    @Test
    @DisplayName("Layer 2 (TM-3.3): Real PNG declared as image/jpeg (and vice versa) is rejected with UNSUPPORTED_MEDIA_TYPE")
    void validateAndDecode_rejectsMimeMismatch() throws IOException {
        byte[] pngBytes = createSampleImageBytes("png", 32, 32);
        byte[] jpegBytes = createSampleImageBytes("jpeg", 32, 32);

        assertThatThrownBy(() -> validationService.validateAndDecode(pngBytes, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE));

        assertThatThrownBy(() -> validationService.validateAndDecode(jpegBytes, "image/png"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_UNSUPPORTED_MEDIA_TYPE));
    }

    @Test
    @DisplayName("Layer 2/4 (TM-3.3): Polyglot with JPEG magic bytes + HTML/script junk is rejected with INVALID_IMAGE")
    void validateAndDecode_rejectsPolyglotJunkPayload() {
        byte[] html = "<html><script>alert('xss')</script></html>".getBytes(StandardCharsets.UTF_8);
        byte[] polyglot = new byte[3 + html.length];
        polyglot[0] = (byte) 0xFF;
        polyglot[1] = (byte) 0xD8;
        polyglot[2] = (byte) 0xFF;
        System.arraycopy(html, 0, polyglot, 3, html.length);

        assertThatThrownBy(() -> validationService.validateAndDecode(polyglot, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));
    }

    @Test
    @DisplayName("Layer 4 (TM-3.3): Valid JPEG/PNG with appended trailing script payload is rejected with INVALID_IMAGE")
    void validateAndDecode_rejectsTrailingPolyglotPayload() throws IOException {
        byte[] trailing = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);

        byte[] jpeg = createSampleImageBytes("jpeg", 40, 40);
        byte[] jpegPolyglot = concat(jpeg, trailing);
        assertThatThrownBy(() -> validationService.validateAndDecode(jpegPolyglot, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));

        byte[] png = createSampleImageBytes("png", 40, 40);
        byte[] pngPolyglot = concat(png, trailing);
        assertThatThrownBy(() -> validationService.validateAndDecode(pngPolyglot, "image/png"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));
    }

    @Test
    @DisplayName("Layer 4 (TM-3.3): Truncated JPEG and truncated PNG (40% cut off) are rejected with INVALID_IMAGE")
    void validateAndDecode_rejectsTruncatedJpegAndPng() throws IOException {
        byte[] validJpeg = createSampleImageBytes("jpeg", 120, 90);
        byte[] truncatedJpeg = Arrays.copyOf(validJpeg, (int) (validJpeg.length * 0.6));

        assertThatThrownBy(() -> validationService.validateAndDecode(truncatedJpeg, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));

        byte[] validPng = createSampleImageBytes("png", 120, 90);
        byte[] truncatedPng = Arrays.copyOf(validPng, (int) (validPng.length * 0.6));

        assertThatThrownBy(() -> validationService.validateAndDecode(truncatedPng, "image/png"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_INVALID_IMAGE));
    }

    @Test
    @DisplayName("Layer 3 (TM-3.3): PNG decompression bomb (20000x20000 in <100 bytes) is rejected before decode without OOM")
    void validateAndDecode_rejectsPngDecompressionBombByDimension() {
        byte[] bombHeader = buildMinimalPngHeader(20_000, 20_000);
        assertThat(bombHeader.length).isLessThan(100);

        assertThatThrownBy(() -> validationService.validateAndDecode(bombHeader, "image/png"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_IMAGE_DIMENSIONS_EXCEEDED));
    }

    @Test
    @DisplayName("Layer 3 (TM-3.3): PNG exceeding maxPixels (8000x8000 = 64 MP > 40 MP) is rejected before decode")
    void validateAndDecode_rejectsPngDecompressionBombByTotalPixels() {
        byte[] pixelBombHeader = buildMinimalPngHeader(8_000, 8_000);
        assertThat(pixelBombHeader.length).isLessThan(100);

        assertThatThrownBy(() -> validationService.validateAndDecode(pixelBombHeader, "image/png"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_IMAGE_DIMENSIONS_EXCEEDED));
    }

    @Test
    @DisplayName("Layer 3 (TM-3.3): JPEG decompression bomb (20000x20000 in <2KB) is rejected before decode without OOM")
    void validateAndDecode_rejectsJpegDecompressionBombByDimension() throws IOException {
        byte[] jpegBomb = buildJpegDecompressionBomb(20_000, 20_000);
        assertThat(jpegBomb.length).isLessThan(2_048);

        assertThatThrownBy(() -> validationService.validateAndDecode(jpegBomb, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_IMAGE_DIMENSIONS_EXCEEDED));
    }

    @Test
    @DisplayName("Layer 3 (TM-3.3): JPEG exceeding maxPixels (8000x8000 = 64 MP > 40 MP) is rejected before decode without OOM")
    void validateAndDecode_rejectsJpegDecompressionBombByTotalPixels() throws IOException {
        byte[] jpegPixelBomb = buildJpegDecompressionBomb(8_000, 8_000);
        assertThat(jpegPixelBomb.length).isLessThan(2_048);

        assertThatThrownBy(() -> validationService.validateAndDecode(jpegPixelBomb, "image/jpeg"))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> assertThat(((ImageValidationException) ex).getErrorCode())
                        .isEqualTo(ImageValidationException.CODE_IMAGE_DIMENSIONS_EXCEEDED));
    }

    private static byte[] createSampleImageBytes(String format, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(42, 110, 180));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(235, 195, 65));
            g.fillOval(10, 10, Math.max(10, width - 20), Math.max(10, height - 20));
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        boolean written = ImageIO.write(image, format, baos);
        assertThat(written).isTrue();
        return baos.toByteArray();
    }

    /**
     * Builds a minimal PNG payload (33 bytes): 8-byte PNG signature + 25-byte IHDR chunk with valid CRC32.
     */
    private static byte[] buildMinimalPngHeader(int width, int height) {
        byte[] signature = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] chunkType = {'I', 'H', 'D', 'R'};
        ByteBuffer ihdrData = ByteBuffer.allocate(13);
        ihdrData.putInt(width);
        ihdrData.putInt(height);
        ihdrData.put((byte) 8); // bit depth
        ihdrData.put((byte) 2); // color type: Truecolor RGB
        ihdrData.put((byte) 0); // compression method
        ihdrData.put((byte) 0); // filter method
        ihdrData.put((byte) 0); // interlace method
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

    /**
     * Builds a realistic tiny JPEG decompression bomb by generating a valid 16x16 JPEG
     * and patching its SOF0/SOF2 frame header height and width to oversized dimensions.
     */
    private static byte[] buildJpegDecompressionBomb(int width, int height) throws IOException {
        byte[] jpeg = createSampleImageBytes("jpeg", 16, 16);
        int i = 2; // skip SOI (FF D8)
        while (i + 3 < jpeg.length) {
            if ((jpeg[i] & 0xFF) != 0xFF) {
                break;
            }
            while (i < jpeg.length && (jpeg[i] & 0xFF) == 0xFF) {
                i++;
            }
            if (i >= jpeg.length) {
                break;
            }
            int marker = jpeg[i] & 0xFF;
            if (marker == 0xD9 || marker == 0xDA) { // EOI or SOS
                break;
            }
            int segmentLen = ((jpeg[i + 1] & 0xFF) << 8) | (jpeg[i + 2] & 0xFF);
            if (marker == 0xC0 || marker == 0xC2) { // SOF0 or SOF2
                jpeg[i + 4] = (byte) ((height >> 8) & 0xFF);
                jpeg[i + 5] = (byte) (height & 0xFF);
                jpeg[i + 6] = (byte) ((width >> 8) & 0xFF);
                jpeg[i + 7] = (byte) (width & 0xFF);
                return jpeg;
            }
            i += 1 + segmentLen;
        }
        throw new IllegalStateException("SOF marker not found in sample JPEG.");
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] combined = new byte[first.length + second.length];
        System.arraycopy(first, 0, combined, 0, first.length);
        System.arraycopy(second, 0, combined, first.length, second.length);
        return combined;
    }
}
