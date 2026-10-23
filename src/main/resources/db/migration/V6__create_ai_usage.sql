-- One row per real AI plan, so daily limits survive restarts.
CREATE TABLE ai_usage (
    id       BIGSERIAL    PRIMARY KEY,
    user_id  VARCHAR(64)  NOT NULL,
    used_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX ai_usage_used_at ON ai_usage (used_at);
CREATE INDEX ai_usage_user_used_at ON ai_usage (user_id, used_at);
