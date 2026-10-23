-- Map location from Google Places, used to measure distances between a day's stops.
ALTER TABLE place_cache ADD COLUMN latitude  DOUBLE PRECISION;
ALTER TABLE place_cache ADD COLUMN longitude DOUBLE PRECISION;
