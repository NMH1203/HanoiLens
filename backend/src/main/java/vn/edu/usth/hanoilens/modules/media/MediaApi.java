package vn.edu.usth.hanoilens.modules.media;

import java.util.Optional;
import java.util.UUID;

/** Published application-service interface of the media module (ARCHITECTURE §6: visit reads recognitions here). */
public interface MediaApi {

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
