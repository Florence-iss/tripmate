-- Which city each Claude call was for ("Kyoto, Japan"), for the admin report's popular destinations.
-- A place, not a person: still no user ID.
ALTER TABLE ai_calls ADD COLUMN place VARCHAR(210);
CREATE INDEX ai_calls_kind_called_at ON ai_calls (kind, called_at);
