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

import com.tripmate.tripmate_backend.model.PriceList;
import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.TripPlan;

class PlanDraftValidatorTest {

	private final PlanDraftValidator validator = TestDrafts.validator();

	@Test
	void validDraftBecomesPlanWithBackendComputedTotals() {
		TripPlan plan = validator.toTripPlan(KYOTO_2_DAYS, TestDrafts.validKyoto());

		assertThat(plan.localCurrency()).isEqualTo("JPY");
		assertThat(plan.travelers()).isEqualTo(1);
		assertThat(plan.days()).hasSize(2);
		TripPlan.Day day1 = plan.days().get(0);
		assertThat(day1.stops()).extracting(TripPlan.Stop::order).containsExactly(1, 2);
		assertThat(day1.stops().get(0).arriveAt()).isEqualTo(LocalTime.of(8, 30));
		// entry 500 + mid-range meals 4500 + 1 transit ride 200 (no map location: estimated 3 km)
		assertThat(day1.budget().total().local()).isEqualByComparingTo("5200");
		assertThat(day1.budget().total().sgd()).isEqualByComparingTo(new BigDecimal("46.80"));
		assertThat(day1.budget().transportNote()).isEqualTo("1 public transport ride, about 3 km (estimated)");
		assertThat(plan.carRental()).extracting(c -> c.pricePerDay().local().intValue()).containsExactly(25000, 8000);
	}

	@Test
	void roundsYenToWholeUnitsAndKeepsCentsForBaht() {
		AiPlanDraft.Prices fractionalYen = new AiPlanDraft.Prices(new AiPlanDraft.Meals(300, 600, 800),
				new AiPlanDraft.Meals(800.4, 1500.4, 2200.4), new AiPlanDraft.Meals(2000, 4000, 7000),
				200.4, 500, 400, 25000, 8000, 20);
		AiPlanDraft yen = draft("JPY", 0.0081, fractionalYen, List.of(
				day(1, "2026-11-02", List.of(stop("Gion", "09:00", 499.6), stop("Yasaka Shrine", "11:00", 0))),
				day(2, "2026-11-03", List.of(stop("Nijo Castle", "10:00", 800)))));
		TripPlan.Budget b = validator.toTripPlan(KYOTO_2_DAYS, yen).days().get(0).budget();
		assertThat(b.entry().local()).isEqualByComparingTo("500").extracting(BigDecimal::scale).isEqualTo(0);
		assertThat(b.food().local()).isEqualByComparingTo("4500"); // 800 + 1500 + 2200
		assertThat(b.total().local()).isEqualByComparingTo("5200").extracting(BigDecimal::scale).isEqualTo(0);

		AiPlanDraft.Prices baht = new AiPlanDraft.Prices(new AiPlanDraft.Meals(40, 60, 80),
				new AiPlanDraft.Meals(100.25, 150.5, 200.75), new AiPlanDraft.Meals(300, 500, 800),
				16.5, 35, 6.5, 2500, 1200, 2.5);
		AiPlanDraft bangkok = draft("THB", 0.038, baht, List.of(
				day(1, "2026-11-02", List.of(stop("Wat Pho", "09:00", 300))),
				day(2, "2026-11-03", List.of(stop("Wat Arun", "10:00", 200)))));
		assertThat(validator.toTripPlan(KYOTO_2_DAYS, bangkok).days().get(0).budget().food().local())
				.isEqualByComparingTo("451.50").extracting(BigDecimal::scale).isEqualTo(2);
	}

	@Test
	void rejectsPricesFarOutsideSensibleRanges() {
		AiPlanDraft.Prices silly = new AiPlanDraft.Prices(new AiPlanDraft.Meals(300, 600, 800),
				new AiPlanDraft.Meals(800, 1500, 2200), new AiPlanDraft.Meals(2000, 4000, 7000),
				200, 500, 40000, 25000, 8000, 20); // taxi 40,000 yen per km
		AiPlanDraft bad = draft("JPY", 0.009, silly, TestDrafts.validKyoto().days());

		assertThatThrownBy(() -> validator.toTripPlan(KYOTO_2_DAYS, bad))
				.isInstanceOf(InvalidPlanException.class)
				.hasMessageContaining("price list: taxiPerKm of 40000.0 (S$360.00) is outside S$0.05–15.0");
	}

	@Test
	void rejectsMissingPriceList() {
		AiPlanDraft bad = draft("JPY", 0.009, null, TestDrafts.validKyoto().days());

		assertThatThrownBy(() -> validator.toTripPlan(KYOTO_2_DAYS, bad))
				.isInstanceOf(InvalidPlanException.class).hasMessageContaining("price list is missing");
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
		AiPlanDraft bad = draft("XYZ1", 0.009, TestDrafts.KYOTO_PRICES, List.of(
				day(1, "2026-11-02", List.of()), TestDrafts.validKyoto().days().get(1)));

		assertThatThrownBy(() -> validator.toTripPlan(KYOTO_2_DAYS, bad))
				.isInstanceOf(InvalidPlanException.class)
				.hasMessageContaining("unknown currency 'XYZ1'")
				.hasMessageContaining("day 1 must have 1–6 stops but has 0");
	}
}
