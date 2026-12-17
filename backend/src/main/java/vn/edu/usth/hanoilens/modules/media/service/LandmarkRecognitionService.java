package vn.edu.usth.hanoilens.modules.media.service;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionClassifyCommand;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionPrediction;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognitionView;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.shared.AiProperties;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Orchestrates Model 1 landmark classification against an owned private photo (T36).
 * Guarantees:
 * - Foreign or missing photos return 404 (BOLA/IDOR).
 * - Image bytes are re-encoded into a fresh RGB JPEG buffer so GPS/EXIF metadata can never reach the AI runtime.
 * - Predictions below the confidence threshold return {@code UNKNOWN} with {@code landmarkId = null}.
 */
@Service
public class LandmarkRecognitionService {

    public static final String API_RESULT_RECOGNIZED = "RECOGNIZED";
    public static final String API_RESULT_UNKNOWN = "UNKNOWN";

    private static final String DB_STATUS_MATCHED = "MATCHED";
    private static final String DB_STATUS_UNKNOWN = "UNKNOWN";

    private final PhotoRepository photos;
    private final S3StorageAdapter storage;
    private final DestinationApi destinations;
    private final VisionInferenceClient visionClient;
    private final AiProperties aiProps;
    private final MediaProperties mediaProps;
    private final JdbcTemplate jdbc;

    public LandmarkRecognitionService(
            PhotoRepository photos,
            S3StorageAdapter storage,
            DestinationApi destinations,
            VisionInferenceClient visionClient,
            AiProperties aiProps,
            MediaProperties mediaProps,
            JdbcTemplate jdbc) {
        this.photos = photos;
        this.storage = storage;
        this.destinations = destinations;
        this.visionClient = visionClient;
        this.aiProps = aiProps;
        this.mediaProps = mediaProps;
        this.jdbc = jdbc;
    }

    @Transactional
    public RecognitionView recognize(UUID userId, String rawPhotoId) {
        UUID photoId = Ids.parseOrNotFound(rawPhotoId);
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));

        byte[] storedBytes = loadStoredBytes(photo)
                .orElseThrow(() -> ApiException.unprocessable("PHOTO_NOT_READY",
                        "The photo asset is not available for landmark recognition."));

        byte[] cleanJpegBytes = stripMetadataToCleanJpeg(storedBytes);

        VisionPrediction prediction = visionClient.classify(
                new VisionClassifyCommand(cleanJpegBytes, "image/jpeg", photo.getDestinationId()));

        BigDecimal roundedConfidence = BigDecimal.valueOf(prediction.confidence())
                .setScale(4, RoundingMode.HALF_UP);
        double confidenceValue = roundedConfidence.doubleValue();

        Optional<LandmarkRef> matchedLandmark = Optional.empty();
        if (confidenceValue >= aiProps.visionConfidenceThreshold() && prediction.landmarkIdentifier() != null) {
            matchedLandmark = resolveLandmarkWithinDestination(photo.getDestinationId(), prediction.landmarkIdentifier());
        }

        UUID recognitionId = Ids.newId();
        Instant now = Instant.now();
        UUID landmarkUuid = matchedLandmark.map(LandmarkRef::id).orElse(null);
        String dbStatus = matchedLandmark.isPresent() ? DB_STATUS_MATCHED : DB_STATUS_UNKNOWN;
        String apiResult = matchedLandmark.isPresent() ? API_RESULT_RECOGNIZED : API_RESULT_UNKNOWN;

        jdbc.update("""
                INSERT INTO recognition_results
                    (id, user_id, destination_id, landmark_id, photo_id, confidence, presence_confirmed, result_status, recognized_at)
                VALUES (?, ?, ?, ?, ?, ?, FALSE, ?, ?)
                """,
                recognitionId,
                userId,
                photo.getDestinationId(),
                landmarkUuid,
                photo.getId(),
                roundedConfidence,
                dbStatus,
                Timestamp.from(now));

        return new RecognitionView(
                recognitionId.toString(),
                landmarkUuid == null ? null : landmarkUuid.toString(),
                confidenceValue,
                apiResult);
    }

    private Optional<byte[]> loadStoredBytes(Photo photo) {
        long maxBytes = mediaProps.getMaxFileBytes();
        if (photo.getPreviewAssetUrl() != null && !photo.getPreviewAssetUrl().isBlank()) {
            Optional<byte[]> preview = storage.extractObjectKey(photo.getPreviewAssetUrl())
                    .flatMap(key -> storage.getObjectBytes(key, maxBytes));
            if (preview.isPresent()) {
                return preview;
            }
        }
        return storage.extractObjectKey(photo.getOriginalAssetUrl())
                .flatMap(key -> storage.getObjectBytes(key, maxBytes));
    }

    /**
     * Re-renders decoded pixels onto a brand-new {@link BufferedImage#TYPE_INT_RGB} canvas and encodes fresh JPEG
     * bytes, guaranteeing all EXIF APP1 (GPSLatitude, GPSLongitude, device serials) and XMP segments are stripped.
     */
    public static byte[] stripMetadataToCleanJpeg(byte[] rawImageBytes) {
        try {
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(rawImageBytes));
            if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1) {
                throw ApiException.unprocessable("INVALID_IMAGE", "Photo could not be decoded for recognition.");
            }
            BufferedImage rgbCanvas = new BufferedImage(
                    decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgbCanvas.createGraphics();
            try {
                g.drawImage(decoded, 0, 0, null);
            } finally {
                g.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(rgbCanvas, "jpg", out)) {
                throw ApiException.unprocessable("INVALID_IMAGE", "Failed to prepare clean image for recognition.");
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw ApiException.unprocessable("INVALID_IMAGE", "Photo could not be decoded for recognition.");
        }
    }

    private Optional<LandmarkRef> resolveLandmarkWithinDestination(UUID destinationId, String identifier) {
        String trimmed = identifier.trim();
        try {
            UUID candidateId = UUID.fromString(trimmed);
            return destinations.findLandmark(candidateId)
                    .filter(lm -> destinationId.equals(lm.destinationId()));
        } catch (IllegalArgumentException ignored) {
            // Vision classifier may emit a normalized slug or landmark name; match within the photo's destination.
        }

        String normalizedTarget = slugify(trimmed);
        List<LandmarkRef> candidates = destinations.findLandmarksByDestination(destinationId);
        return candidates.stream()
                .filter(lm -> lm.name().equalsIgnoreCase(trimmed) || slugify(lm.name()).equals(normalizedTarget))
                .findFirst();
    }

    static String slugify(String text) {
        String decomposed = Normalizer.normalize(text.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD);
        String ascii = decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        return ascii.replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }
}
