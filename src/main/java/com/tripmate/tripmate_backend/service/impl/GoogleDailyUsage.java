package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Counts paid Google calls per kind and UTC day in the database (table google_daily_usage), so a daily cap still
 * holds when the free server restarts after sleeping. One statement adds the call only while under the cap, so two
 * visitors at once can't both slip past it.
 */
@Component
public class GoogleDailyUsage {

	private final JdbcTemplate jdbc;
	private final Clock clock;

	@Autowired
	public GoogleDailyUsage(JdbcTemplate jdbc) {
		this(jdbc, Clock.systemUTC());
	}

	GoogleDailyUsage(JdbcTemplate jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/** Counts one call of this kind for today; false (and nothing counted) once today's cap is reached. */
	public boolean countOne(String kind, int perDay) {
		if (perDay <= 0) {
			return false;
		}
		LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
		Integer calls = jdbc.query("""
				INSERT INTO google_daily_usage (day, kind, calls) VALUES (?, ?, 1)
				ON CONFLICT (day, kind) DO UPDATE SET calls = google_daily_usage.calls + 1
				WHERE google_daily_usage.calls < ?
				RETURNING calls""", rs -> rs.next() ? rs.getInt(1) : null, today, kind, perDay);
		return calls != null;
	}
}
