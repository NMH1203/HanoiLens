-- =============================================================================
-- V13 — Add auto_journey_album to users table (T11 / MVP §16)
-- Owner : Lê Bá Tiệp (identity, profile)
-- Default: TRUE (controls automatic journey album creation when visit ends)
-- =============================================================================

ALTER TABLE users
    ADD COLUMN auto_journey_album BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN users.auto_journey_album IS 'Controls whether ending a visit creates the automatic journey album (recap).';
