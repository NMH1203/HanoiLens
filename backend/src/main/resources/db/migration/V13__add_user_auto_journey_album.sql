-- =============================================================================
-- V13 — Add the automatic recap preference to users (T11 / MVP §16)
-- Owner : Lê Bá Tiệp (identity, profile)
-- Default: TRUE (controls automatic journey album creation when visit ends)
-- =============================================================================

ALTER TABLE users
    ADD COLUMN auto_recap BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN users.auto_recap IS 'Profile preference exposed as autoJourneyAlbum; controls automatic recap creation when a visit ends.';
