-- Bilingual event titles & descriptions so public /v1/events adapts to Accept-Language (vi / en).
ALTER TABLE cultural_events
    ADD COLUMN IF NOT EXISTS title_vi VARCHAR(240),
    ADD COLUMN IF NOT EXISTS description_vi TEXT,
    ADD COLUMN IF NOT EXISTS title_en VARCHAR(240),
    ADD COLUMN IF NOT EXISTS description_en TEXT;
