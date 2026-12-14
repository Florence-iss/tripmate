package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;


/** The daily Google cap is counted in the real (local) database, so it survives restarts. Needs `docker compose up -d`. */
@SpringBootTest
class GoogleDailyUsageDatabaseTest {

	private static final String KIND = "TEST_KIND";

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	@AfterEach
	void clean() {
		jdbc.update("DELETE FROM google_daily_usage WHERE kind = ?", KIND);
	}

	private GoogleDailyUsage on(String instant) {
		return new GoogleDailyUsage(jdbc, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
	}

	@Test
	void stopsAtTheCapAndStartsAgainNextDay() {
		GoogleDailyUsage monday = on("2026-12-14T10:00:00Z");
		assertThat(monday.countOne(KIND, 2)).isTrue();
		assertThat(monday.countOne(KIND, 2)).isTrue();
		assertThat(monday.countOne(KIND, 2)).isFalse();
		assertThat(monday.countOne(KIND, 2)).isFalse();

		// a restarted server (new object) still sees today's count
		assertThat(on("2026-12-14T23:59:00Z").countOne(KIND, 2)).isFalse();

		assertThat(on("2026-12-15T00:01:00Z").countOne(KIND, 2)).isTrue();
		assertThat(jdbc.queryForObject("SELECT calls FROM google_daily_usage WHERE kind = ? AND day = DATE '2026-12-14'",
				Integer.class, KIND)).isEqualTo(2);
	}

	@Test
	void zeroCapAllowsNothing() {
		assertThat(on("2026-12-14T10:00:00Z").countOne(KIND, 0)).isFalse();
	}
}
