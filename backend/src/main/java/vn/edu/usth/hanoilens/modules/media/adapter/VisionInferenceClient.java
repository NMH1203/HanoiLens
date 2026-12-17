package vn.edu.usth.hanoilens.modules.media.adapter;

import java.util.UUID;

/**
 * Outbound port to the internal FastAPI vision classifier (Model 1).
 * Privacy contract: payloads carry only EXIF-stripped image bytes and the destination identifier;
 * user coordinates, user IDs, and device metadata are never transmitted.
 */
public interface VisionInferenceClient {

    record VisionClassifyCommand(byte[] sanitizedImageBytes, String contentType, UUID destinationId) {
    }

    record VisionPrediction(String landmarkIdentifier, double confidence) {
    }

    VisionPrediction classify(VisionClassifyCommand command);
}
