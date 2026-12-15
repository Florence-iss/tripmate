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
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.AiUsageEntity;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.repository.AiUsageRepository;

class AiUsageLimiterTest {

	private static final Clock NOW = Clock.fixed(Instant.parse("2026-10-23T12:00:00Z"), ZoneOffset.UTC);
	private static final OffsetDateTime DAY_AGO = OffsetDateTime.parse("2026-10-22T12:00:00Z");

	private final AiUsageRepository repo = mock(AiUsageRepository.class);
	private final AiUsageLimiter limiter = new AiUsageLimiter(repo, 5, 30, 10, 60, NOW);

	@Test
	void allowsAndRecordsWhenUnderBothLimits() {
		when(repo.countByKindAndUsedAtAfter(Kind.PLAN, DAY_AGO)).thenReturn(29L);
		when(repo.countByKindAndUserIdAndUsedAtAfter(Kind.PLAN, "user-1", DAY_AGO)).thenReturn(4L);

		assertThat(limiter.tryUse("user-1")).isEqualTo(AiUsageLimiter.Decision.ALLOWED);
		verify(repo).save(any());
	}

	@Test
	void stopsAtUserLimit() {
		when(repo.countByKindAndUsedAtAfter(Kind.PLAN, DAY_AGO)).thenReturn(10L);
		when(repo.countByKindAndUserIdAndUsedAtAfter(eq(Kind.PLAN), eq("user-1"), eq(DAY_AGO))).thenReturn(5L);

		assertThat(limiter.tryUse("user-1")).isEqualTo(AiUsageLimiter.Decision.USER_LIMIT);
		verify(repo, never()).save(any());
	}

	@Test
	void giveBackDeletesTheUsersLatestRecord() {
		AiUsageEntity latest = new AiUsageEntity(Kind.PLAN, "user-1", OffsetDateTime.now(NOW));
		when(repo.findFirstByKindAndUserIdOrderByUsedAtDescIdDesc(Kind.PLAN, "user-1")).thenReturn(Optional.of(latest));

		limiter.giveBack("user-1");

		verify(repo).delete(latest);
	}

	@Test
	void giveBackWithNothingRecordedDoesNothing() {
		when(repo.findFirstByKindAndUserIdOrderByUsedAtDescIdDesc(Kind.PLAN, "user-1")).thenReturn(Optional.empty());

		limiter.giveBack("user-1");

		verify(repo, never()).delete(any());
	}

	@Test
	void stopsAtAppLimitEvenForNewUsers() {
		when(repo.countByKindAndUsedAtAfter(Kind.PLAN, DAY_AGO)).thenReturn(30L);

		assertThat(limiter.tryUse("brand-new-user")).isEqualTo(AiUsageLimiter.Decision.APP_LIMIT);
		verify(repo, never()).save(any());
	}

	@Test
	void packingListsHaveTheirOwnCaps() {
		// Trip plans are used up, but packing lists are counted separately
		when(repo.countByKindAndUsedAtAfter(Kind.PLAN, DAY_AGO)).thenReturn(30L);
		when(repo.countByKindAndUsedAtAfter(Kind.PACKING, DAY_AGO)).thenReturn(59L);
		when(repo.countByKindAndUserIdAndUsedAtAfter(Kind.PACKING, "user-1", DAY_AGO)).thenReturn(9L);

		assertThat(limiter.tryUse(Kind.PACKING, "user-1")).isEqualTo(AiUsageLimiter.Decision.ALLOWED);
		assertThat(limiter.perUser(Kind.PACKING)).isEqualTo(10);
	}

	@Test
	void stopsAtPackingUserLimit() {
		when(repo.countByKindAndUserIdAndUsedAtAfter(Kind.PACKING, "user-1", DAY_AGO)).thenReturn(10L);

		assertThat(limiter.tryUse(Kind.PACKING, "user-1")).isEqualTo(AiUsageLimiter.Decision.USER_LIMIT);
		verify(repo, never()).save(any());
	}

	private static OffsetDateTime at(String time) {
		return OffsetDateTime.parse("2026-10-" + time + "Z");
	}

	@Test
	void allowanceSaysHowManyAreLeft() {
		when(repo.userTimesSince(Kind.PLAN, "user-1", DAY_AGO)).thenReturn(List.of(at("23T09:00:00"), at("23T10:00:00")));
		when(repo.timesSince(Kind.PLAN, DAY_AGO)).thenReturn(List.of(at("23T09:00:00"), at("23T10:00:00")));

		assertThat(limiter.allowance(Kind.PLAN, "user-1")).isEqualTo(new AiUsageLimiter.Allowance(5, 3, null, false));
	}

	@Test
	void whenAllAreUsedTheNextIsReady24HoursAfterTheOldest() {
		List<OffsetDateTime> five = List.of(at("22T13:30:00"), at("22T18:00:00"), at("23T08:00:00"),
				at("23T09:00:00"), at("23T11:00:00"));
		when(repo.userTimesSince(Kind.PLAN, "user-1", DAY_AGO)).thenReturn(five);
		when(repo.timesSince(Kind.PLAN, DAY_AGO)).thenReturn(five);

		assertThat(limiter.allowance(Kind.PLAN, "user-1"))
				.isEqualTo(new AiUsageLimiter.Allowance(5, 0, at("23T13:30:00"), false));
	}

	@Test
	void afterTheLimitIsLoweredTheNextWaitsUntilEnoughHaveAgedOut() {
		// 7 used, limit now 5: three must age out, so the third oldest decides
		List<OffsetDateTime> seven = List.of(at("22T13:00:00"), at("22T14:00:00"), at("22T15:00:00"),
				at("22T16:00:00"), at("22T17:00:00"), at("22T18:00:00"), at("22T19:00:00"));
		when(repo.userTimesSince(Kind.PLAN, "user-1", DAY_AGO)).thenReturn(seven);
		when(repo.timesSince(Kind.PLAN, DAY_AGO)).thenReturn(seven);

		assertThat(limiter.allowance(Kind.PLAN, "user-1").availableAt()).isEqualTo(at("23T15:00:00"));
	}

	@Test
	void whenTheWholeAppIsFullNobodyHasAnyLeftUntilItFreesUp() {
		List<OffsetDateTime> thirty = new java.util.ArrayList<>();
		for (int m = 0; m < 30; m++) {
			thirty.add(at("22T14:00:00").plusMinutes(m));
		}
		when(repo.userTimesSince(Kind.PLAN, "user-1", DAY_AGO)).thenReturn(List.of());
		when(repo.timesSince(Kind.PLAN, DAY_AGO)).thenReturn(thirty);

		assertThat(limiter.allowance(Kind.PLAN, "user-1"))
				.isEqualTo(new AiUsageLimiter.Allowance(5, 0, at("23T14:00:00"), true));
	}
}
