-- =============================================================================
-- V14 — Visits have no CANCELLED state (ADR 011, docs/API.md §7, openapi.yaml VisitStatus)
-- Owner : Lê Bá Ninh (visit)
-- V7 added CANCELLED; the agreed contract is ACTIVE -> PAUSED -> ACTIVE, and ACTIVE/PAUSED -> ENDED (terminal).
-- V7 is already merged, so it is NOT edited: this file tightens the constraints instead.
-- =============================================================================

-- Any visit cancelled before this migration becomes a normal ended visit (ended_at is already set for it).
UPDATE visits SET status = 'ENDED' WHERE status = 'CANCELLED';

ALTER TABLE visits
    DROP CONSTRAINT ck_visits_status,
    DROP CONSTRAINT ck_visits_ended_at;

ALTER TABLE visits
    ADD CONSTRAINT ck_visits_status   CHECK (status IN ('ACTIVE', 'PAUSED', 'ENDED')),
    ADD CONSTRAINT ck_visits_ended_at CHECK ((status = 'ENDED') = (ended_at IS NOT NULL));

COMMENT ON COLUMN visits.status IS 'ACTIVE | PAUSED | ENDED (ENDED is terminal). Visits have no coordinate columns.';

-- uq_visits_one_open_per_user (V3, renamed in V11) already enforces "one ACTIVE or PAUSED visit per user"
-- (409 ACTIVE_VISIT_EXISTS); it is intentionally left unchanged.
