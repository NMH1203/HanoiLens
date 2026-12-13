-- =============================================================================
-- V15 — A landmark is unlocked with a recognition result (ADR 011, docs/API.md §7)
-- Owner : Lê Bá Ninh (visit)
-- PUT /visits/{visitId}/landmarks/{landmarkId} now requires a recognitionId; the check-in row remembers
-- which recognition unlocked the landmark (openapi VisitLandmark.recognitionId).
-- =============================================================================

ALTER TABLE visit_landmarks
    ADD COLUMN recognition_id UUID,
    ADD CONSTRAINT fk_visit_landmarks_recognition
        FOREIGN KEY (recognition_id) REFERENCES recognition_results (id) ON DELETE SET NULL;

CREATE INDEX idx_visit_landmarks_recognition_id ON visit_landmarks (recognition_id) WHERE recognition_id IS NOT NULL;

COMMENT ON COLUMN visit_landmarks.recognition_id IS
    'The RECOGNIZED result that unlocked this landmark. NULL only for rows created before V15.';
