-- Saved trip plans (used from week 8, created now so Flyway is set up from day one)
CREATE TABLE trip_plans (
    id          BIGSERIAL PRIMARY KEY,
    country     VARCHAR(100) NOT NULL,
    city        VARCHAR(100) NOT NULL,
    start_date  DATE         NOT NULL,
    end_date    DATE         NOT NULL,
    plan_json   JSONB        NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
