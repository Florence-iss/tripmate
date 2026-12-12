-- Google's photo references are already up to ~480 characters and photo credits can list several people,
-- so a longer one no longer makes saving the place (and the whole plan) fail.
ALTER TABLE place_cache ALTER COLUMN photo_name TYPE TEXT;
ALTER TABLE place_cache ALTER COLUMN photo_credit TYPE TEXT;
