-- Supabase lets anyone with the app's public (publishable) key call the database directly over its REST API.
-- Turning on Row Level Security with no policies blocks all of that access to these tables. The backend is
-- not affected: it connects as the tables' owner, and Postgres doesn't apply RLS to a table's owner.
ALTER TABLE trip_plans ENABLE ROW LEVEL SECURITY;
ALTER TABLE ai_usage ENABLE ROW LEVEL SECURITY;
ALTER TABLE place_cache ENABLE ROW LEVEL SECURITY;
-- flyway_schema_history needs RLS too, but it can't be changed here: Flyway keeps it locked while migrating,
-- so this would wait forever. Run once by hand (Supabase SQL editor, and locally):
--   ALTER TABLE flyway_schema_history ENABLE ROW LEVEL SECURITY;
