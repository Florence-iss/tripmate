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

	static AiPlanDraft.Day day(int number, String date, List<AiPlanDraft.Stop> stops) {
		return new AiPlanDraft.Day(number, date, "Usually mild and dry", 9, 18, stops, 4500, 1500);
	}

	static AiPlanDraft.Stop stop(String name, String time, double fee) {
		return new AiPlanDraft.Stop(name, time, "09:00–17:00", fee, List.of("Closed Wednesdays"));
	}

	static AiPlanDraft draft(List<AiPlanDraft.Day> days) {
		return new AiPlanDraft("JPY", 0.009, List.of("Walking shoes"),
				List.of(new AiPlanDraft.Food("Yudofu", "Simmered tofu")),
				List.of(new AiPlanDraft.CarRental("With driver", 30000)), days);
	}

	static AiPlanDraft validKyoto() {
		return draft(List.of(
				day(1, "2026-11-02", List.of(stop("Kiyomizu-dera", "08:30", 500), stop("Gion", "13:00", 0))),
				day(2, "2026-11-03", List.of(stop("Fushimi Inari Taisha", "08:00", 0),
						stop("Kyoto National Museum", "11:30", 700)))));
	}

	/** A sample-plan builder whose exchange rate is fixed: 1 unit of currency = rateToSgd SGD. */
	static SamplePlanBuilder samplePlanBuilderAt(String currency, String rateToSgd) {
		ExchangeRateClient rates = mock(ExchangeRateClient.class);
		when(rates.toSgd(currency)).thenReturn(Optional.of(new BigDecimal(rateToSgd)));
		return new SamplePlanBuilder(rates);
	}

	private TestDrafts() {
	}
}
