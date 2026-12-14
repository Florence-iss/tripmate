-- How many paid Google calls of each kind were made each day (UTC), e.g. hotel/place hints. Kept in the database,
-- not memory, because the free server restarts after every sleep and a memory count would start again at zero.
CREATE TABLE google_daily_usage (
    day   DATE        NOT NULL,
    kind  VARCHAR(30) NOT NULL,
    calls INTEGER     NOT NULL,
    PRIMARY KEY (day, kind)
);
-- Like every table: the app's public Supabase key can't read or change it (the backend owns it, so it can)
ALTER TABLE google_daily_usage ENABLE ROW LEVEL SECURITY;
