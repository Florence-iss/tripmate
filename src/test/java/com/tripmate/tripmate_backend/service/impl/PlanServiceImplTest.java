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
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.TripPlannerAi;

class PlanServiceImplTest {

	private final PlanDraftValidator validator = new PlanDraftValidator();

	/** Returns the given drafts in order, one per call. */
	private static TripPlannerAi fakeAi(AiPlanDraft... drafts) {
		ArrayDeque<AiPlanDraft> queue = new ArrayDeque<>(List.of(drafts));
		return request -> queue.poll();
	}

	private static final AiPlanDraft WRONG_DAY_COUNT = TestDrafts.draft(List.of(TestDrafts.validKyoto().days().get(0)));

	// --- AI off: sample plan ---

	@Test
	void withoutAiReturnsOneSampleDayPerTripDate() {
		TripPlan plan = new PlanServiceImpl(Optional.empty(), validator).createPlan(
				new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2)));

		assertThat(plan.days()).hasSize(2);
		for (TripPlan.Day day : plan.days()) {
			Budget b = day.budget();
			assertThat(b.total().local()).isEqualByComparingTo(
					b.entry().local().add(b.food().local()).add(b.transport().local()));
			assertThat(b.total().sgd()).isEqualByComparingTo(new BigDecimal("69.30"));
		}
	}

	// --- AI on ---

	@Test
	void usesValidatedAiPlan() {
		TripPlan plan = new PlanServiceImpl(Optional.of(fakeAi(TestDrafts.validKyoto())), validator)
				.createPlan(KYOTO_2_DAYS);

		assertThat(plan.days().get(0).stops().get(0).name()).isEqualTo("Kiyomizu-dera");
	}

	@Test
	void retriesOnceWhenFirstDraftFailsChecks() {
		TripPlan plan = new PlanServiceImpl(Optional.of(fakeAi(WRONG_DAY_COUNT, TestDrafts.validKyoto())), validator)
				.createPlan(KYOTO_2_DAYS);

		assertThat(plan.days()).hasSize(2);
	}

	@Test
	void givesUpAfterTwoBadDrafts() {
		PlanServiceImpl service = new PlanServiceImpl(
				Optional.of(fakeAi(WRONG_DAY_COUNT, WRONG_DAY_COUNT, TestDrafts.validKyoto())), validator);

		assertThatThrownBy(() -> service.createPlan(KYOTO_2_DAYS))
				.isInstanceOf(PlanGenerationException.class)
				.hasCauseInstanceOf(InvalidPlanException.class);
	}
}
