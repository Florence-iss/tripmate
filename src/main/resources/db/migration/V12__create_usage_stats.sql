-- For the owner's admin page. Counts per UTC day of things worth watching that aren't counted elsewhere: every
-- Google call by kind (to compare with Google's free monthly allowances), sample and failed plans, places added
-- and removed. Uncapped, unlike google_daily_usage (which holds the daily caps).
CREATE TABLE daily_stats (
    day   DATE        NOT NULL,
    name  VARCHAR(40) NOT NULL,
    count INTEGER     NOT NULL,
    PRIMARY KEY (day, name)
);

-- One row per paid Claude call with its tokens and estimated US$ cost. No user ID: it's about money, not people,
-- so it stays when an account is deleted.
CREATE TABLE ai_calls (
    id            BIGSERIAL    PRIMARY KEY,
    called_at     TIMESTAMPTZ  NOT NULL,
    kind          VARCHAR(20)  NOT NULL, -- PLAN or PACKING
    model         VARCHAR(80)  NOT NULL,
    input_tokens  INTEGER      NOT NULL,
    output_tokens INTEGER      NOT NULL,
    usd           NUMERIC(10, 5)          -- null for a model without a known price
);
CREATE INDEX ai_calls_called_at ON ai_calls (called_at);

-- Like every table: the app's public Supabase key can't read or change them (the backend owns them, so it can)
ALTER TABLE daily_stats ENABLE ROW LEVEL SECURITY;
ALTER TABLE ai_calls ENABLE ROW LEVEL SECURITY;
