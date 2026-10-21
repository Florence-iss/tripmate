-- Google Places answers, so the same place is not looked up (and paid for) again.
CREATE TABLE place_cache (
    id               BIGSERIAL PRIMARY KEY,
    query_key        VARCHAR(400) NOT NULL UNIQUE, -- lower-case "name, city, country"
    found            BOOLEAN      NOT NULL,
    google_place_id  VARCHAR(300),
    name             VARCHAR(300),
    address          VARCHAR(500),
    business_status  VARCHAR(40),
    open_days        VARCHAR(20),  -- Google day numbers it opens (0 = Sunday), e.g. "1,2,3"; NULL = hours unknown
    weekday_hours    TEXT,         -- Google's 7 lines, Monday to Sunday, one per line
    maps_url         VARCHAR(500),
    fetched_at       TIMESTAMPTZ  NOT NULL
);
