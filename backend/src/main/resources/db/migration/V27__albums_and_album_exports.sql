-- Task T49: User-composed albums and asynchronous album exports (JPEG_ZIP / PDF).
-- Follows ADR 011 schema naming rules: no "journey", "jlv", or "reward" identifiers in DDL objects.

CREATE TABLE albums (
    id                    UUID PRIMARY KEY,
    user_id               UUID         NOT NULL REFERENCES users (id),
    kind                  VARCHAR(16)  NOT NULL DEFAULT 'JOURNEY'
        CONSTRAINT ck_albums_kind CHECK (kind IN ('JOURNEY')),
    title                 VARCHAR(120) NOT NULL,
    layout                VARCHAR(24)  NOT NULL
        CONSTRAINT ck_albums_layout CHECK (layout IN ('TIMELINE', 'BY_DESTINATION', 'POSTCARD', 'FILM')),
    location_precision    VARCHAR(16)  NOT NULL
        CONSTRAINT ck_albums_location_precision CHECK (location_precision IN ('NONE', 'DESTINATION', 'DISTRICT')),
    status                VARCHAR(16)  NOT NULL DEFAULT 'PENDING'
        CONSTRAINT ck_albums_status CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED')),
    error_code            VARCHAR(60),
    processing_token      UUID,
    processing_started_at TIMESTAMPTZ,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    ready_at              TIMESTAMPTZ,
    CONSTRAINT ck_albums_ready CHECK (status <> 'READY' OR ready_at IS NOT NULL)
);

CREATE INDEX idx_albums_user_created_at
    ON albums (user_id, created_at DESC, id DESC);

CREATE INDEX idx_albums_pending
    ON albums (status, created_at)
    WHERE status IN ('PENDING', 'PROCESSING');

CREATE TABLE album_visits (
    album_id   UUID    NOT NULL REFERENCES albums (id) ON DELETE CASCADE,
    visit_id   UUID    NOT NULL REFERENCES visits (id),
    sort_order INTEGER NOT NULL CONSTRAINT ck_album_visits_order CHECK (sort_order >= 0),
    PRIMARY KEY (album_id, visit_id)
);

CREATE INDEX idx_album_visits_visit
    ON album_visits (visit_id);

CREATE TABLE album_photos (
    album_id   UUID    NOT NULL REFERENCES albums (id) ON DELETE CASCADE,
    photo_id   UUID    NOT NULL REFERENCES photos (id) ON DELETE CASCADE,
    visit_id   UUID    NOT NULL REFERENCES visits (id),
    sort_order INTEGER NOT NULL CONSTRAINT ck_album_photos_order CHECK (sort_order >= 0),
    PRIMARY KEY (album_id, photo_id)
);

CREATE INDEX idx_album_photos_album_order
    ON album_photos (album_id, sort_order ASC);

CREATE TABLE album_exports (
    id                    UUID PRIMARY KEY,
    album_id              UUID        REFERENCES albums (id) ON DELETE CASCADE,
    recap_id              UUID        REFERENCES recaps (id) ON DELETE CASCADE,
    user_id               UUID        NOT NULL REFERENCES users (id),
    format                VARCHAR(16) NOT NULL
        CONSTRAINT ck_album_exports_format CHECK (format IN ('JPEG_ZIP', 'PDF')),
    status                VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CONSTRAINT ck_album_exports_status CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED')),
    error_code            VARCHAR(60),
    exported_asset_url    TEXT,
    processing_token      UUID,
    processing_started_at TIMESTAMPTZ,
    requested_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    exported_at           TIMESTAMPTZ,
    CONSTRAINT ck_album_exports_target CHECK (
        (album_id IS NOT NULL AND recap_id IS NULL)
        OR (album_id IS NULL AND recap_id IS NOT NULL)
    ),
    CONSTRAINT ck_album_exports_ready CHECK (
        status <> 'READY' OR (exported_asset_url IS NOT NULL AND exported_at IS NOT NULL)
    )
);

CREATE INDEX idx_album_exports_user
    ON album_exports (user_id, requested_at DESC);

CREATE INDEX idx_album_exports_album
    ON album_exports (album_id);

CREATE INDEX idx_album_exports_recap
    ON album_exports (recap_id);

CREATE INDEX idx_album_exports_pending
    ON album_exports (status, requested_at)
    WHERE status IN ('PENDING', 'PROCESSING');
