-- Saved trips belong to a Supabase user (the login ticket's "sub", a UUID).
ALTER TABLE trip_plans ADD COLUMN user_id VARCHAR(64) NOT NULL;
CREATE INDEX trip_plans_user_created ON trip_plans (user_id, created_at DESC);
