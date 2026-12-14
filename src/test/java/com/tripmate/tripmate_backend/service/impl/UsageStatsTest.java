package com.tripmate.tripmate_backend.service.impl;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** "Asked for more AI plans" counts each person once a day, however often they tap. */
class UsageStatsTest {

	private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

	private static class MovableClock extends Clock {
		Instant now = Instant.parse("2026-12-14T10:00:00Z");

		@Override
		public ZoneOffset getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}

	@Test
	void countsEachPersonOnceADay() {
		MovableClock clock = new MovableClock();
		UsageStats stats = new UsageStats(jdbc, clock);

		stats.addOncePerUser(UsageStats.MORE_PLANS_WANTED, "user-1");
		stats.addOncePerUser(UsageStats.MORE_PLANS_WANTED, "user-1");
		stats.addOncePerUser(UsageStats.MORE_PLANS_WANTED, "user-2");
		verify(jdbc, times(2)).update(anyString(), eq(LocalDate.of(2026, 12, 14)), eq(UsageStats.MORE_PLANS_WANTED));

		clock.now = Instant.parse("2026-12-15T01:00:00Z");
		stats.addOncePerUser(UsageStats.MORE_PLANS_WANTED, "user-1");
		verify(jdbc).update(anyString(), eq(LocalDate.of(2026, 12, 15)), eq(UsageStats.MORE_PLANS_WANTED));
		verify(jdbc, times(3)).update(anyString(), any(LocalDate.class), any(String.class));
	}
}
