package vn.edu.usth.hanoilens.modules.visit;

import java.util.Optional;
import java.util.UUID;

/**
 * Port the visit module needs to unlock a landmark: "what does this recognition result say?".
 * It is defined here, in the module that needs it, and implemented by the media module (which owns
 * recognition_results). media already depends on visit, so implementing this port adds no new module
 * dependency and keeps Spring Modulith free of cycles (visit must not depend on media).
 */
public interface RecognitionLookup {

    /**
     * One landmark-recognition result and where its photo was taken.
     *
     * @param landmarkId the recognised landmark, or {@code null} for an UNKNOWN result
     * @param visitId    the visit the photo belongs to, or {@code null} if the photo no longer exists
     * @param recognized true only for a confident (RECOGNIZED) result
     */
    record RecognitionRef(UUID id, UUID userId, UUID landmarkId, UUID visitId, boolean recognized) {
    }

    /** Looks a result up by id regardless of owner; the caller must compare {@code userId} itself. */
    Optional<RecognitionRef> findRecognition(UUID recognitionId);
}
