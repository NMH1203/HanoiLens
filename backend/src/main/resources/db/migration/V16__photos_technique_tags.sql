-- =============================================================================
-- V16 — Photo technique_tags metadata & visit capture-order pagination index (T47)
-- Owner: Lương Quỳnh Anh (media)
-- Adds technique_tags JSONB array matching openapi.yaml Photo.techniqueTags
-- and an index for keyset pagination of GET /v1/visits/{visitId}/photos.
-- =============================================================================

ALTER TABLE photos
    ADD COLUMN technique_tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD CONSTRAINT ck_photos_technique_tags_array
        CHECK (jsonb_typeof(technique_tags) = 'array');

CREATE INDEX idx_photos_visit_captured_at
    ON photos (visit_id, user_id, captured_at ASC, id ASC);

COMMENT ON COLUMN photos.technique_tags IS 'User-editable photography technique tags (JSON string array).';
