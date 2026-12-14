-- "Food from home" restaurant lists, e.g. Myanmar restaurants in Kuala Lumpur, one per cuisine + city, shared by
-- everyone: a repeat search is free (Google's restaurant search with ratings is paid after 1,000 a month).
CREATE TABLE home_food_cache (
    query_key  VARCHAR(250) PRIMARY KEY,
    places_json TEXT        NOT NULL,
    fetched_at TIMESTAMPTZ  NOT NULL
);
-- Like every table: the app's public Supabase key can't read or change it (the backend owns it, so it can)
ALTER TABLE home_food_cache ENABLE ROW LEVEL SECURITY;
