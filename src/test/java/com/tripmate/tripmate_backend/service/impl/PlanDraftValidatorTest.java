package com.tripmate.tripmate_backend.service.impl;

import static com.tripmate.tripmate_backend.service.impl.TestDrafts.KYOTO_2_DAYS;
import static com.tripmate.tripmate_backend.service.impl.TestDrafts.day;
import static com.tripmate.tripmate_backend.service.impl.TestDrafts.draft;
import static com.tripmate.tripmate_backend.service.impl.TestDrafts.stop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.TripPlan;

class PlanDraftValidatorTest {

	private final PlanDraftValidator validator = new PlanDraftValidator();

	@Test
	void validDraftBecomesPlanWithBackendComputedTotals() {
		TripPlan plan = validator.toTripPlan(KYOTO_2_DAYS, TestDrafts.validKyoto());

		assertThat(plan.localCurrency()).isEqualTo("JPY");
		assertThat(plan.days()).hasSize(2);
		TripPlan.Day day1 = plan.days().get(0);
		assertThat(day1.stops()).extracting(TripPlan.Stop::order).containsExactly(1, 2);
		assertThat(day1.stops().get(0).arriveAt()).isEqualTo(LocalTime.of(8, 30));
		// entry 500 + food 4500 + transport 1500, worked out here, not by the AI
		assertThat(day1.budget().total().local()).isEqualByComparingTo("6500");
		assertThat(day1.budget().total().sgd()).isEqualByComparingTo(new BigDecimal("58.50"));
	}

	@Test
	void roundsYenToWholeUnitsAndKeepsCentsForBaht() {
		AiPlanDraft yen = new AiPlanDraft("JPY", 0.0081, List.of(), List.of(), List.of(), List.of(
				new AiPlanDraft.Day(1, "2026-11-02", "Mild", 9, 18, List.of(stop("Gion", "09:00", 499.6)), 4523.37, 1500.4),
				day(2, "2026-11-03", List.of(stop("Nijo Castle", "10:00", 800)))));
		TripPlan.Budget b = validator.toTripPlan(KYOTO_2_DAYS, yen).days().get(0).budget();
		assertThat(b.entry().local()).isEqualByComparingTo("500").extracting(BigDecimal::scale).isEqualTo(0);
		assertThat(b.food().local()).isEqualByComparingTo("4523");
		assertThat(b.total().local()).isEqualByComparingTo("6523"); // 500 + 4523 + 1500

		AiPlanDraft baht = new AiPlanDraft("THB", 0.038, List.of(), List.of(), List.of(), List.of(
				new AiPlanDraft.Day(1, "2026-11-02", "Hot", 25, 33, List.of(stop("Wat Pho", "09:00", 300)), 450.5, 120.25),
				day(2, "2026-11-03", List.of(stop("Wat Arun", "10:00", 200)))));
		assertThat(validator.toTripPlan(KYOTO_2_DAYS, baht).days().get(0).budget().food().local())
				.isEqualByComparingTo("450.50").extracting(BigDecimal::scale).isEqualTo(2);
	}

	@Test
	void rejectsWrongNumberOfDays() {
		AiPlanDraft oneDay = draft(List.of(day(1, "2026-11-02", List.of(stop("Gion", "10:00", 0)))));

		assertThatThrownBy(() -> validator.toTripPlan(KYOTO_2_DAYS, oneDay))
				.isInstanceOf(InvalidPlanException.class)
				.hasMessageContaining("expected 2 days but got 1");
	}

	@Test
	void rejectsWrongDatesBadTimesAndNegativeFees() {
		AiPlanDraft bad = draft(List.of(
				day(1, "2026-11-05", List.of(stop("Gion", "25:99", 0))),
				day(2, "2026-11-03", List.of(stop("Nijo Castle", "14:00", -100), stop("Pontocho", "09:00", 0)))));

		assertThatThrownBy(() -> validator.toTripPlan(KYOTO_2_DAYS, bad))
				.isInstanceOfSatisfying(InvalidPlanException.class, e -> assertThat(e.getProblems()).containsExactlyInAnyOrder(
						"day 1 should be 2026-11-02 but is 2026-11-05",
						"day 1 stop 1 has an invalid time '25:99'",
						"day 2 stop 1 has a negative entry fee",
						"day 2 stop 2 (09:00) is not after the previous stop (14:00)"));
	}

	@Test
	void rejectsUnknownCurrencyAndDayWithoutStops() {
		AiPlanDraft bad = new AiPlanDraft("XYZ1", 0.009, List.of(), List.of(), List.of(), List.of(
				day(1, "2026-11-02", List.of()), TestDrafts.validKyoto().days().get(1)));

		assertThatThrownBy(() -> validator.toTripPlan(KYOTO_2_DAYS, bad))
				.isInstanceOf(InvalidPlanException.class)
				.hasMessageContaining("unknown currency 'XYZ1'")
				.hasMessageContaining("day 1 must have 1–6 stops but has 0");
	}
}
