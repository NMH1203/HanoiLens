-- Non-destructive server-side photo edit variants (Task T48).
-- Original photos remain immutable; deleting a photo cascades DB variant rows while
-- PhotoDeletedCleanupListener removes derived variant objects from S3 after commit.
-- processing_token + processing_started_at fence worker updates when an interrupted job is reclaimed.

CREATE TABLE photo_variants (
    id                    UUID        NOT NULL,
    photo_id              UUID        NOT NULL,
    user_id               UUID        NOT NULL,
    kind                  VARCHAR(16) NOT NULL,
    status                VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    error_code            VARCHAR(60),
    asset_url             TEXT,
    edit_recipe           JSONB       NOT NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at          TIMESTAMPTZ,
    processing_token      UUID,
    processing_started_at TIMESTAMPTZ,
    CONSTRAINT pk_photo_variants PRIMARY KEY (id),
    CONSTRAINT fk_photo_variants_photo FOREIGN KEY (photo_id) REFERENCES photos (id) ON DELETE CASCADE,
    CONSTRAINT fk_photo_variants_user  FOREIGN KEY (user_id)  REFERENCES users (id),
    CONSTRAINT ck_photo_variants_kind  CHECK (kind IN ('EDIT')),
    CONSTRAINT ck_photo_variants_status CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED')),
    CONSTRAINT ck_photo_variants_ready CHECK (
        status <> 'READY' OR (asset_url IS NOT NULL AND processed_at IS NOT NULL)
    )
);

CREATE INDEX idx_photo_variants_photo_created
    ON photo_variants (photo_id, created_at ASC, id ASC);

CREATE INDEX idx_photo_variants_pending
    ON photo_variants (status, created_at ASC)
    WHERE status IN ('PENDING', 'PROCESSING');
