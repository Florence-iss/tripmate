-- First Google photo of each place (a reference, not the image) and who took it.
ALTER TABLE place_cache ADD COLUMN photo_name    VARCHAR(500);
ALTER TABLE place_cache ADD COLUMN photo_credit  VARCHAR(300);
ALTER TABLE place_cache ADD COLUMN photo_checked BOOLEAN NOT NULL DEFAULT FALSE;
