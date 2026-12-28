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
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.DestinationRef;
import vn.edu.usth.hanoilens.modules.destination.DestinationApi.LandmarkRef;
import vn.edu.usth.hanoilens.modules.media.adapter.S3StorageAdapter;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionClassifyCommand;
import vn.edu.usth.hanoilens.modules.media.adapter.VisionInferenceClient.VisionPrediction;
import vn.edu.usth.hanoilens.modules.media.config.MediaProperties;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognitionUnlockView;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognitionView;
import vn.edu.usth.hanoilens.modules.media.dto.RecognitionDtos.RecognizeAndUnlockHeritageRequest;
import vn.edu.usth.hanoilens.modules.media.entity.Photo;
import vn.edu.usth.hanoilens.modules.media.repository.PhotoRepository;
import vn.edu.usth.hanoilens.modules.visit.VisitApi;
import vn.edu.usth.hanoilens.modules.visit.VisitApi.HeritageUnlockResult;
import vn.edu.usth.hanoilens.shared.AiProperties;
import vn.edu.usth.hanoilens.shared.ApiException;
import vn.edu.usth.hanoilens.shared.Ids;

/**
 * Orchestrates Model 1 landmark classification against an owned private photo (T36) and
 * combined GPS + image recognition heritage unlock from Home Camera.
 */
@Service
public class LandmarkRecognitionService {

    public static final String API_RESULT_RECOGNIZED = "RECOGNIZED";
    public static final String API_RESULT_UNKNOWN = "UNKNOWN";

    private static final String DB_STATUS_MATCHED = "MATCHED";
    private static final String DB_STATUS_UNKNOWN = "UNKNOWN";
    private static final int MAX_IMAGE_DIMENSION = 12_000;
    private static final int GPS_CONFIRM_RADIUS_METERS = 500;

    private final PhotoRepository photos;
    private final S3StorageAdapter storage;
    private final DestinationApi destinations;
    private final VisionInferenceClient visionClient;
    private final AiProperties aiProps;
    private final MediaProperties mediaProps;
    private final JdbcTemplate jdbc;
    private final VisitApi visitApi;

    public LandmarkRecognitionService(
            PhotoRepository photos,
            S3StorageAdapter storage,
            DestinationApi destinations,
            VisionInferenceClient visionClient,
            AiProperties aiProps,
            MediaProperties mediaProps,
            JdbcTemplate jdbc) {
        this(photos, storage, destinations, visionClient, aiProps, mediaProps, jdbc, null);
    }

    @Autowired
    public LandmarkRecognitionService(
            PhotoRepository photos,
            S3StorageAdapter storage,
            DestinationApi destinations,
            VisionInferenceClient visionClient,
            AiProperties aiProps,
            MediaProperties mediaProps,
            JdbcTemplate jdbc,
            VisitApi visitApi) {
        this.photos = photos;
        this.storage = storage;
        this.destinations = destinations;
        this.visionClient = visionClient;
        this.aiProps = aiProps;
        this.mediaProps = mediaProps;
        this.jdbc = jdbc;
        this.visitApi = visitApi;
    }

    @Transactional
    public RecognitionView recognize(UUID userId, String rawPhotoId) {
        UUID photoId = Ids.parseOrNotFound(rawPhotoId);
        Photo photo = photos.findByIdAndUserId(photoId, userId)
                .orElseThrow(() -> ApiException.notFound("Photo not found."));

        // Block recognition on photos still being validated/processed or failed to prevent unvalidated decode.
        if (!Photo.STATUS_READY.equals(photo.getProcessingStatus())) {
            throw ApiException.unprocessable("PHOTO_NOT_READY",
                    "The photo is not ready for landmark recognition.");
        }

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

    /**
     * Classifies a sanitized camera photo without requiring a pre-existing visit, optionally checks GPS
     * proximity in memory (never persisting coordinates), and unlocks the recognized heritage + visit.
     */
    @Transactional
    public RecognitionUnlockView recognizeAndUnlockHeritage(UUID userId, RecognizeAndUnlockHeritageRequest request) {
        if (visitApi == null) {
            throw ApiException.unprocessable("VISIT_SERVICE_UNAVAILABLE", "Visit service is not available.");
        }

        byte[] rawBytes = decodeBase64Bounded(request.imageBase64(), mediaProps.getMaxFileBytes());
        byte[] cleanJpegBytes = stripMetadataToCleanJpeg(rawBytes);

        VisionPrediction prediction = visionClient.classify(
                new VisionClassifyCommand(cleanJpegBytes, "image/jpeg", null));

        BigDecimal roundedConfidence = BigDecimal.valueOf(prediction.confidence())
                .setScale(4, RoundingMode.HALF_UP);
        double confidenceValue = roundedConfidence.doubleValue();

        Optional<LandmarkRef> matchedLandmark = Optional.empty();
        if (confidenceValue >= aiProps.visionConfidenceThreshold() && prediction.landmarkIdentifier() != null) {
            matchedLandmark = resolveLandmarkGlobally(
                    prediction.landmarkIdentifier(), request.latitude(), request.longitude());
        }

        if (matchedLandmark.isEmpty()) {
            return new RecognitionUnlockView(
                    null, API_RESULT_UNKNOWN, confidenceValue,
                    null, null, null, null, null, false, false, null);
        }

        LandmarkRef landmark = matchedLandmark.get();
        UUID destinationId = landmark.destinationId();
        boolean gpsConfirmed = isNearDestination(destinationId, request.latitude(), request.longitude());

        UUID recognitionId = Ids.newId();
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO recognition_results
                    (id, user_id, destination_id, landmark_id, photo_id, confidence, presence_confirmed, result_status, recognized_at)
                VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?)
                """,
                recognitionId,
                userId,
                destinationId,
                landmark.id(),
                roundedConfidence,
                gpsConfirmed,
                DB_STATUS_MATCHED,
                Timestamp.from(now));

        HeritageUnlockResult unlock = visitApi.startOrReuseVisitByRecognition(
                userId, destinationId, landmark.id(), recognitionId, request.locationPrecision());

        return new RecognitionUnlockView(
                recognitionId.toString(),
                API_RESULT_RECOGNIZED,
                confidenceValue,
                unlock.destinationId().toString(),
                unlock.destinationName(),
                landmark.id().toString(),
                landmark.name(),
                unlock.visitId().toString(),
                gpsConfirmed,
                unlock.newHeritageStamp(),
                unlock.stampArtworkUrl());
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

    private static byte[] decodeBase64Bounded(String base64, long maxBytes) {
        if (base64 == null || base64.isBlank()) {
            throw ApiException.unprocessable("INVALID_IMAGE", "Image data is empty.");
        }
        long maxChars = ((maxBytes + 2) / 3) * 4 + 128;
        if (base64.length() > maxChars) {
            throw ImageValidationException.tooLarge("Image payload exceeds maximum allowed size.");
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(base64.trim());
            if (decoded.length == 0 || decoded.length > maxBytes) {
                throw ImageValidationException.tooLarge("Image payload exceeds maximum allowed size.");
            }
            return decoded;
        } catch (IllegalArgumentException ex) {
            throw ApiException.unprocessable("INVALID_IMAGE", "Image payload is not valid base64.");
        }
    }

    /**
     * Re-renders decoded pixels onto a brand-new {@link BufferedImage#TYPE_INT_RGB} canvas and encodes fresh JPEG
     * bytes, guaranteeing all EXIF APP1 (GPSLatitude, GPSLongitude, device serials) and XMP segments are stripped.
     */
    public static byte[] stripMetadataToCleanJpeg(byte[] rawImageBytes) {
        try {
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(rawImageBytes));
            if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1
                    || decoded.getWidth() > MAX_IMAGE_DIMENSION || decoded.getHeight() > MAX_IMAGE_DIMENSION) {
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

    private Optional<LandmarkRef> resolveLandmarkGlobally(String identifier, Double latitude, Double longitude) {
        String trimmed = identifier.trim();
        try {
            UUID candidateId = UUID.fromString(trimmed);
            Optional<LandmarkRef> direct = destinations.findLandmark(candidateId);
            if (direct.isPresent()) {
                return direct;
            }
        } catch (IllegalArgumentException ignored) {
        }

        if (latitude != null && longitude != null) {
            List<UUID> nearbyIds = destinations.findPublishedDestinationIdsNear(
                    latitude, longitude, GPS_CONFIRM_RADIUS_METERS * 10, 20);
            for (UUID destId : nearbyIds) {
                Optional<LandmarkRef> found = resolveLandmarkWithinDestination(destId, trimmed);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private boolean isNearDestination(UUID destinationId, Double latitude, Double longitude) {
        if (latitude == null || longitude == null) {
            return false;
        }
        List<UUID> nearby = destinations.findPublishedDestinationIdsNear(
                latitude, longitude, GPS_CONFIRM_RADIUS_METERS, 20);
        return nearby.contains(destinationId);
    }

    static String slugify(String text) {
        String decomposed = Normalizer.normalize(text.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD);
        String ascii = decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        return ascii.replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    }
}
