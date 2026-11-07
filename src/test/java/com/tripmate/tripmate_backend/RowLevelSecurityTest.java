package com.tripmate.tripmate_backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Every table in the public schema has Row Level Security on, so the app's public Supabase key can't read or
 * change them directly. Needs `docker compose up -d`.
 */
@SpringBootTest
class RowLevelSecurityTest {

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void everyPublicTableHasRowLevelSecurityOn() {
		List<String> tablesWithoutRls = jdbc.queryForList("""
				SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
				WHERE n.nspname = 'public' AND c.relkind = 'r' AND NOT c.relrowsecurity
				ORDER BY c.relname""", String.class);

		assertThat(tablesWithoutRls).isEmpty();
	}

	@Test
	void theBackendCanStillReadTheTables() {
		// The backend owns the tables, so RLS doesn't hide rows from it
		assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history", Long.class)).isPositive();
	}
}
