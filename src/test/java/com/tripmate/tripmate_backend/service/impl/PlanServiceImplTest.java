package com.tripmate.tripmate_backend.service.impl;

import static com.tripmate.tripmate_backend.service.impl.TestDrafts.KYOTO_2_DAYS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.service.AiUnavailableException;
import com.tripmate.tripmate_backend.service.PlaceVerifier;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;
import com.tripmate.tripmate_backend.service.TripPlannerAi;

class PlanServiceImplTest {

	private final PlanDraftValidator validator = TestDrafts.validator();
	private final PlaceVerifier noPlaceCheck = (request, draft) -> draft;
	private final TripPlanEnricher noLiveData = p -> p;
	private final SamplePlanBuilder samplePlan = TestDrafts.samplePlanBuilderAt("JPY", "0.009");

	/** Returns the given drafts in order, one per call. */
	private static TripPlannerAi fakeAi(AiPlanDraft... drafts) {
		ArrayDeque<AiPlanDraft> queue = new ArrayDeque<>(List.of(drafts));
		return request -> queue.poll();
	}

	private static final AiPlanDraft WRONG_DAY_COUNT = TestDrafts.draft(List.of(TestDrafts.validKyoto().days().get(0)));

	// --- AI off: sample plan ---

	@Test
	void withoutAiReturnsOneSampleDayPerTripDate() {
		TripPlan plan = new PlanServiceImpl(Optional.empty(), noPlaceCheck, validator, noLiveData, samplePlan).createPlan(
				new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2)), null);

		assertThat(plan.days()).hasSize(2);
		for (TripPlan.Day day : plan.days()) {
			Budget b = day.budget();
			assertThat(b.total().local()).isEqualByComparingTo(
					b.entry().local().add(b.food().local()).add(b.transport().local()));
			assertThat(b.total().sgd()).isEqualByComparingTo(new BigDecimal("63.31")); // 7034 JPY × 0.009
		}
	}

	// --- AI on ---

	@Test
	void usesValidatedAiPlan() {
		TripPlan plan = new PlanServiceImpl(Optional.of(fakeAi(TestDrafts.validKyoto())), noPlaceCheck, validator, noLiveData, samplePlan)
				.createPlan(KYOTO_2_DAYS, "user-1");

		assertThat(plan.days().get(0).stops().get(0).name()).isEqualTo("Kiyomizu-dera");
	}

	@Test
	void retriesOnceWhenFirstDraftFailsChecks() {
		TripPlan plan = new PlanServiceImpl(Optional.of(fakeAi(WRONG_DAY_COUNT, TestDrafts.validKyoto())), noPlaceCheck, validator, noLiveData, samplePlan)
				.createPlan(KYOTO_2_DAYS, "user-1");

		assertThat(plan.days()).hasSize(2);
	}

	@Test
	void checksPlacesBeforeValidating() {
		// Google drops every stop on day 1, so the first draft fails and Claude is asked again
		PlaceVerifier dropsDay1OnFirstCall = new PlaceVerifier() {
			private int calls;

			@Override
			public AiPlanDraft verify(PlanRequest request, AiPlanDraft draft) {
				if (calls++ > 0) {
					return draft;
				}
				AiPlanDraft.Day d1 = draft.days().get(0);
				AiPlanDraft.Day empty = new AiPlanDraft.Day(1, d1.date(), d1.weatherSummary(), d1.minTempC(),
						d1.maxTempC(), List.of());
				return TestDrafts.draft(List.of(empty, draft.days().get(1)));
			}
		};
		TripPlan plan = new PlanServiceImpl(Optional.of(fakeAi(TestDrafts.validKyoto(), TestDrafts.validKyoto())),
				dropsDay1OnFirstCall, validator, noLiveData, samplePlan).createPlan(KYOTO_2_DAYS, "user-1");

		assertThat(plan.days().get(0).stops()).isNotEmpty();
	}

	@Test
	void failedStayLookupStillMakesThePlan() {
		PlaceVerifier lookupFails = new PlaceVerifier() {
			@Override
			public AiPlanDraft verify(PlanRequest request, AiPlanDraft draft) {
				return draft;
			}

			@Override
			public TripPlan.Stay locateStay(PlanRequest request) {
				throw new IllegalStateException("Google is down");
			}
		};
		PlanRequest staying = new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1),
				null, null, null, "Hotel Granvia");

		TripPlan plan = new PlanServiceImpl(Optional.empty(), lookupFails, validator, noLiveData, samplePlan)
				.createPlan(staying, "user-1");

		assertThat(plan.stay().requested()).isEqualTo("Hotel Granvia");
		assertThat(plan.stay().found()).isFalse();
		assertThat(plan.days()).hasSize(1);
	}

	@Test
	void notLoggedInGetsSampleWithNoticeAndNoAiCall() {
		TripPlannerAi neverCalled = request -> {
			throw new AssertionError("AI must not be used without a login");
		};

		TripPlan plan = new PlanServiceImpl(Optional.of(neverCalled), noPlaceCheck, validator, noLiveData, samplePlan)
				.createPlan(KYOTO_2_DAYS, null);

		assertThat(plan.notice()).contains("Log in to get a real plan made by AI");
		assertThat(plan.days().get(0).stops().get(0).name()).isEqualTo("Kyoto Old Town Temple");
	}

	@Test
	void googleRefusingGivesFreeSampleWithoutCountingOrPayingForAi() {
		AiUsageLimiter limiter = org.mockito.Mockito.mock(AiUsageLimiter.class);
		TripPlannerAi neverCalled = request -> {
			throw new AssertionError("AI must not be paid for while places can't be checked");
		};
		PlaceVerifier googleDown = new PlaceVerifier() {
			@Override
			public com.tripmate.tripmate_backend.model.AiPlanDraft verify(
					com.tripmate.tripmate_backend.model.PlanRequest request,
					com.tripmate.tripmate_backend.model.AiPlanDraft draft) {
				throw new AssertionError("not reached");
			}

			@Override
			public boolean canVerify() {
				return false;
			}
		};

		TripPlan plan = new PlanServiceImpl(Optional.of(neverCalled), googleDown, validator, noLiveData, samplePlan,
				limiter).createPlan(KYOTO_2_DAYS, "user-1");

		assertThat(plan.notice()).contains("can't check places on Google right now")
				.contains("didn't use any of your AI plans");
		org.mockito.Mockito.verifyNoInteractions(limiter);
	}

	@Test
	void dailyLimitsGiveSampleWithNotice() {
		AiUsageLimiter limiter = org.mockito.Mockito.mock(AiUsageLimiter.class);
		org.mockito.Mockito.when(limiter.perUser(com.tripmate.tripmate_backend.model.AiUsageEntity.Kind.PLAN)).thenReturn(5);
		org.mockito.Mockito.when(limiter.tryUse("user-1")).thenReturn(AiUsageLimiter.Decision.USER_LIMIT);
		org.mockito.Mockito.when(limiter.tryUse("user-2")).thenReturn(AiUsageLimiter.Decision.APP_LIMIT);
		TripPlannerAi neverCalled = request -> {
			throw new AssertionError("AI must not be used over the limit");
		};
		PlanServiceImpl service = new PlanServiceImpl(Optional.of(neverCalled), noPlaceCheck, validator, noLiveData,
				samplePlan, limiter);

		assertThat(service.createPlan(KYOTO_2_DAYS, "user-1").notice()).contains("used your 5 AI plans for the last 24 hours");
		assertThat(service.createPlan(KYOTO_2_DAYS, "user-2").notice()).contains("AI plans are all used for now");
	}

	// --- Failed AI plans and the daily allowance ---

	private static AiUsageLimiter allowingLimiter() {
		AiUsageLimiter limiter = org.mockito.Mockito.mock(AiUsageLimiter.class);
		org.mockito.Mockito.when(limiter.tryUse("user-1")).thenReturn(AiUsageLimiter.Decision.ALLOWED);
		return limiter;
	}

	private static AiUnavailableException turnedAway() {
		return new AiUnavailableException("Claude request failed: 401 invalid x-api-key", null);
	}

	@Test
	void givesTheAiPlanBackWhenClaudeTurnsTheRequestAway() {
		AiUsageLimiter limiter = allowingLimiter();
		TripPlannerAi wrongKey = request -> {
			throw turnedAway();
		};
		PlanServiceImpl service = new PlanServiceImpl(Optional.of(wrongKey), noPlaceCheck, validator, noLiveData,
				samplePlan, limiter);

		assertThatThrownBy(() -> service.createPlan(KYOTO_2_DAYS, "user-1")).isInstanceOf(AiUnavailableException.class);
		org.mockito.Mockito.verify(limiter).giveBack("user-1");
	}

	@Test
	void keepsCountingWhenClaudeAnsweredButThePlanFailedChecks() {
		AiUsageLimiter limiter = allowingLimiter();
		PlanServiceImpl service = new PlanServiceImpl(Optional.of(fakeAi(WRONG_DAY_COUNT, WRONG_DAY_COUNT)),
				noPlaceCheck, validator, noLiveData, samplePlan, limiter);

		assertThatThrownBy(() -> service.createPlan(KYOTO_2_DAYS, "user-1")).isInstanceOf(PlanGenerationException.class);
		org.mockito.Mockito.verify(limiter, org.mockito.Mockito.never()).giveBack(org.mockito.ArgumentMatchers.any());
	}

	@Test
	void keepsCountingWhenTheRetryIsTurnedAwayAfterAPaidAnswer() {
		AiUsageLimiter limiter = allowingLimiter();
		TripPlannerAi badThenDown = new TripPlannerAi() {
			private int calls;

			@Override
			public AiPlanDraft draftPlan(PlanRequest request) {
				if (calls++ == 0) {
					return WRONG_DAY_COUNT; // answered (paid), but fails our checks
				}
				throw turnedAway();
			}
		};
		PlanServiceImpl service = new PlanServiceImpl(Optional.of(badThenDown), noPlaceCheck, validator, noLiveData,
				samplePlan, limiter);

		assertThatThrownBy(() -> service.createPlan(KYOTO_2_DAYS, "user-1"))
				.isInstanceOf(PlanGenerationException.class)
				.isNotInstanceOf(AiUnavailableException.class);
		org.mockito.Mockito.verify(limiter, org.mockito.Mockito.never()).giveBack(org.mockito.ArgumentMatchers.any());
	}

	@Test
	void failedAndSamplePlansAreCountedForTheAdminPage() {
		UsageStats stats = org.mockito.Mockito.mock(UsageStats.class);
		PlanServiceImpl failing = new PlanServiceImpl(Optional.of(fakeAi(WRONG_DAY_COUNT, WRONG_DAY_COUNT)),
				noPlaceCheck, validator, noLiveData, samplePlan, allowingLimiter());
		failing.setUsageStats(stats);
		PlanServiceImpl sample = new PlanServiceImpl(Optional.empty(), noPlaceCheck, validator, noLiveData, samplePlan);
		sample.setUsageStats(stats);

		assertThatThrownBy(() -> failing.createPlan(KYOTO_2_DAYS, "user-1")).isInstanceOf(PlanGenerationException.class);
		sample.createPlan(KYOTO_2_DAYS, null);

		org.mockito.Mockito.verify(stats).add(UsageStats.PLAN_FAILED);
		org.mockito.Mockito.verify(stats).add(UsageStats.PLAN_SAMPLE);
	}

	@Test
	void givesUpAfterTwoBadDrafts() {
		PlanServiceImpl service = new PlanServiceImpl(
				Optional.of(fakeAi(WRONG_DAY_COUNT, WRONG_DAY_COUNT, TestDrafts.validKyoto())), noPlaceCheck, validator, noLiveData, samplePlan);

		assertThatThrownBy(() -> service.createPlan(KYOTO_2_DAYS, "user-1"))
				.isInstanceOf(PlanGenerationException.class)
				.hasCauseInstanceOf(InvalidPlanException.class);
	}
}
