-- =============================================================================
-- V17 — Stamp catalogue: one heritage stamp per destination and one stamp per landmark
--       (ADR 011, docs/API.md §8, ARCHITECTURE §10)
-- Owner : Lê Bá Ninh (visit: user_stamps) — the stamps catalogue itself is read through the destination module.
-- V3 allowed ONE stamp per destination (uq_stamps_destination). The agreed model is:
--   * HERITAGE stamp  — collected when a visit is created
--   * LANDMARK stamp  — collected when a landmark is unlocked with a recognition (T20)
-- V3 and V11 are already merged, so they are not edited; existing stamps become HERITAGE stamps.
-- =============================================================================

ALTER TABLE stamps DROP CONSTRAINT uq_stamps_destination;

ALTER TABLE stamps
    ADD COLUMN kind        VARCHAR(16) NOT NULL DEFAULT 'HERITAGE',
    ADD COLUMN landmark_id UUID,
    ADD CONSTRAINT fk_stamps_landmark FOREIGN KEY (landmark_id) REFERENCES landmarks (id),
    ADD CONSTRAINT ck_stamps_kind CHECK (kind IN ('HERITAGE', 'LANDMARK')),
    ADD CONSTRAINT ck_stamps_kind_landmark CHECK ((kind = 'LANDMARK') = (landmark_id IS NOT NULL));

ALTER TABLE stamps ALTER COLUMN kind DROP DEFAULT;

CREATE UNIQUE INDEX uq_stamps_heritage_destination ON stamps (destination_id) WHERE kind = 'HERITAGE';
CREATE UNIQUE INDEX uq_stamps_landmark             ON stamps (landmark_id) WHERE landmark_id IS NOT NULL;
CREATE INDEX idx_stamps_destination_id             ON stamps (destination_id);

-- Backfill the catalogue for what already exists. Later destinations and landmarks get their rows the first time
-- they are needed (StampCatalogueApi creates missing rows idempotently).
INSERT INTO stamps (id, destination_id, kind, title)
SELECT gen_random_uuid(), d.id, 'HERITAGE', left(d.name, 160)
  FROM destinations d
 WHERE d.status = 'PUBLISHED'
   AND NOT EXISTS (SELECT 1 FROM stamps s WHERE s.destination_id = d.id AND s.kind = 'HERITAGE');

INSERT INTO stamps (id, destination_id, kind, landmark_id, title)
SELECT gen_random_uuid(), l.destination_id, 'LANDMARK', l.id, left(l.name, 160)
  FROM landmarks l
  JOIN destinations d ON d.id = l.destination_id
 WHERE d.status = 'PUBLISHED'
   AND NOT EXISTS (SELECT 1 FROM stamps s WHERE s.landmark_id = l.id);

COMMENT ON COLUMN stamps.kind IS 'HERITAGE (one per destination) | LANDMARK (one per landmark).';
COMMENT ON TABLE user_stamps IS 'A stamp a user has collected; (user_id, stamp_id) is unique, so a stamp is collected once.';
