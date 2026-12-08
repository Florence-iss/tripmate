-- Must-pack items Claude wrote for a city and month, saved so the same list is never paid for twice.
CREATE TABLE packing_list_cache (
    id          BIGSERIAL    PRIMARY KEY,
    cache_key   VARCHAR(250) NOT NULL UNIQUE, -- lower-case "country|city|month number", e.g. "japan|kyoto|1"
    items_json  TEXT         NOT NULL,        -- [{"name": ..., "reason": ...}, ...], already checked
    created_at  TIMESTAMPTZ  NOT NULL
);
ALTER TABLE packing_list_cache ENABLE ROW LEVEL SECURITY;

-- ai_usage now counts two kinds of AI work, each with its own daily cap.
ALTER TABLE ai_usage ADD COLUMN kind VARCHAR(20) NOT NULL DEFAULT 'PLAN';
DROP INDEX ai_usage_used_at;
DROP INDEX ai_usage_user_used_at;
CREATE INDEX ai_usage_kind_used_at ON ai_usage (kind, used_at);
CREATE INDEX ai_usage_kind_user_used_at ON ai_usage (kind, user_id, used_at);
