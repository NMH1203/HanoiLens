-- Watermarked photo exports policy, ownership, variant source & async claim columns (Task T40).
-- Preserves V4/V6 legacy rows while expanding stamp styles and storing export policy parameters
-- required for AFTER_COMMIT rendering, BOLA scoping, and interrupted-job recovery.

ALTER TABLE photo_exports
    DROP CONSTRAINT ck_photo_exports_stamp_style;

ALTER TABLE photo_exports
    ADD COLUMN user_id               UUID,
    ADD COLUMN source_variant_id     UUID,
    ADD COLUMN fields                JSONB       NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN location_precision    VARCHAR(16) NOT NULL DEFAULT 'NONE',
    ADD COLUMN format                VARCHAR(16) NOT NULL DEFAULT 'JPEG',
    ADD COLUMN quality               INTEGER     NOT NULL DEFAULT 90,
    ADD COLUMN processing_token      UUID,
    ADD COLUMN processing_started_at TIMESTAMPTZ;

UPDATE photo_exports pe
   SET user_id = p.user_id
  FROM photos p
 WHERE pe.photo_id = p.id
   AND pe.user_id IS NULL;

ALTER TABLE photo_exports
    ALTER COLUMN user_id SET NOT NULL,
    ADD CONSTRAINT fk_photo_exports_user
        FOREIGN KEY (user_id) REFERENCES users (id),
    ADD CONSTRAINT fk_photo_exports_source_variant
        FOREIGN KEY (source_variant_id) REFERENCES photo_variants (id) ON DELETE SET NULL,
    ADD CONSTRAINT ck_photo_exports_stamp_style CHECK (
        stamp_style IN (
            'POSTCARD', 'MINIMALIST', 'FILM_BORDER', 'HERITAGE_MONOGRAM', 'MAP_STAMP', 'WEATHER',
            'VINTAGE', 'MODERN', 'MINIMAL', 'HERITAGE'
        )
    ),
    ADD CONSTRAINT ck_photo_exports_location_precision CHECK (
        location_precision IN ('NONE', 'DISTRICT', 'DESTINATION', 'APPROXIMATE', 'EXACT')
    ),
    ADD CONSTRAINT ck_photo_exports_format CHECK (format IN ('JPEG')),
    ADD CONSTRAINT ck_photo_exports_quality CHECK (quality BETWEEN 1 AND 100);

CREATE INDEX idx_photo_exports_user_requested
    ON photo_exports (user_id, requested_at DESC, id DESC);
