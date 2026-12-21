-- =============================================================================
-- V19 — Recap editable metadata (title, note) and keyset pagination index (T39)
-- =============================================================================

ALTER TABLE recaps
    ADD COLUMN title VARCHAR(120),
    ADD COLUMN note  VARCHAR(500);

CREATE INDEX idx_recaps_user_created_at
    ON recaps (user_id, created_at DESC, id DESC);
