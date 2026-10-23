package com.tripmate.tripmate_backend.service.impl;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;

/** Ready-made requests and AI drafts for tests. */
final class TestDrafts {

	static final PlanRequest KYOTO_2_DAYS =
			new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 3));

	/**
	 * Kyoto prices in JPY (at 0.009 SGD per yen all within the validator's ranges).
	 * Mid-range meals: 800 + 1500 + 2200 = 4500 a day. Transit ride 200.
	 */
	static final AiPlanDraft.Prices KYOTO_PRICES = new AiPlanDraft.Prices(
			new AiPlanDraft.Meals(300, 600, 800),
			new AiPlanDraft.Meals(800, 1500, 2200),
			new AiPlanDraft.Meals(2000, 4000, 7000),
			200, 500, 400, 25000, 8000, 20);

	static AiPlanDraft.Day day(int number, String date, List<AiPlanDraft.Stop> stops) {
		return new AiPlanDraft.Day(number, date, "Usually mild and dry", 9, 18, stops);
	}

	static AiPlanDraft.Stop stop(String name, String time, double fee) {
		return new AiPlanDraft.Stop(name, time, "09:00–17:00", fee, List.of("Closed Wednesdays"));
	}

	static AiPlanDraft draft(List<AiPlanDraft.Day> days) {
		return draft("JPY", 0.009, KYOTO_PRICES, days);
	}

	static AiPlanDraft draft(String currency, double rateToSgd, AiPlanDraft.Prices prices, List<AiPlanDraft.Day> days) {
		return new AiPlanDraft(currency, rateToSgd, List.of("Walking shoes"),
				List.of(new AiPlanDraft.Food("Yudofu", "Simmered tofu")), prices, days);
	}

	static AiPlanDraft validKyoto() {
		return draft(List.of(
				day(1, "2026-11-02", List.of(stop("Kiyomizu-dera", "08:30", 500), stop("Gion", "13:00", 0))),
				day(2, "2026-11-03", List.of(stop("Fushimi Inari Taisha", "08:00", 0),
						stop("Kyoto National Museum", "11:30", 700)))));
	}

	static PlanDraftValidator validator() {
		return new PlanDraftValidator(new DailyCostCalculator());
	}

	/** A sample-plan builder whose exchange rate is fixed: 1 unit of currency = rateToSgd SGD. */
	static SamplePlanBuilder samplePlanBuilderAt(String currency, String rateToSgd) {
		ExchangeRateClient rates = mock(ExchangeRateClient.class);
		when(rates.toSgd(currency)).thenReturn(Optional.of(new BigDecimal(rateToSgd)));
		return new SamplePlanBuilder(rates, new DailyCostCalculator());
	}

	private TestDrafts() {
	}
}
