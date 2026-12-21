-- Fence recap worker updates when an interrupted job is reclaimed.
ALTER TABLE recaps
    ADD COLUMN processing_token UUID,
    ADD COLUMN processing_started_at TIMESTAMPTZ;

UPDATE recaps SET processing_started_at = created_at WHERE status = 'PROCESSING';
