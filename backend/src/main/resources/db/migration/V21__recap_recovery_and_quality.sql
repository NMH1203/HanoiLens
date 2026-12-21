-- Task T39 hardening:
-- 1) Durable visit intent when synchronous PENDING recap insert fails (F1).
-- 2) One JOURNEY recap per visit + user_edited guard for late photo refresh (F1/F4).
-- 3) Deterministic image sharpness and perceptual dHash for recap photo selection (F2).

ALTER TABLE visits
    ADD COLUMN auto_recap_pending BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_visits_auto_recap_pending
    ON visits (ended_at ASC, id ASC)
    WHERE status = 'ENDED' AND auto_recap_pending = TRUE;

ALTER TABLE recaps
    ADD COLUMN user_edited BOOLEAN NOT NULL DEFAULT FALSE;

CREATE UNIQUE INDEX uq_recaps_visit_destination
    ON recaps (visit_id)
    WHERE recap_type = 'JOURNEY' AND visit_id IS NOT NULL;

ALTER TABLE photos
    ADD COLUMN sharpness_score DOUBLE PRECISION,
    ADD COLUMN perceptual_hash VARCHAR(16);
