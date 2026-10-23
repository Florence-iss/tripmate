package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.repository.AiUsageRepository;

class AiUsageLimiterTest {

	private static final Clock NOW = Clock.fixed(Instant.parse("2026-10-23T12:00:00Z"), ZoneOffset.UTC);
	private static final OffsetDateTime DAY_AGO = OffsetDateTime.parse("2026-10-22T12:00:00Z");

	private final AiUsageRepository repo = mock(AiUsageRepository.class);
	private final AiUsageLimiter limiter = new AiUsageLimiter(repo, 5, 30, NOW);

	@Test
	void allowsAndRecordsWhenUnderBothLimits() {
		when(repo.countByUsedAtAfter(DAY_AGO)).thenReturn(29L);
		when(repo.countByUserIdAndUsedAtAfter("user-1", DAY_AGO)).thenReturn(4L);

		assertThat(limiter.tryUse("user-1")).isEqualTo(AiUsageLimiter.Decision.ALLOWED);
		verify(repo).save(any());
	}

	@Test
	void stopsAtUserLimit() {
		when(repo.countByUsedAtAfter(DAY_AGO)).thenReturn(10L);
		when(repo.countByUserIdAndUsedAtAfter(eq("user-1"), eq(DAY_AGO))).thenReturn(5L);

		assertThat(limiter.tryUse("user-1")).isEqualTo(AiUsageLimiter.Decision.USER_LIMIT);
		verify(repo, never()).save(any());
	}

	@Test
	void stopsAtAppLimitEvenForNewUsers() {
		when(repo.countByUsedAtAfter(DAY_AGO)).thenReturn(30L);

		assertThat(limiter.tryUse("brand-new-user")).isEqualTo(AiUsageLimiter.Decision.APP_LIMIT);
		verify(repo, never()).save(any());
	}
}
