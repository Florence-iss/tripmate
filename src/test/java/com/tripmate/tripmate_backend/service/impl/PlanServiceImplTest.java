package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;

class PlanServiceImplTest {

	private final PlanServiceImpl planService = new PlanServiceImpl();

	@Test
	void oneDayTripHasOneDay() {
		TripPlan plan = planService.createPlan(
				new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1)));

		assertThat(plan.days()).hasSize(1);
		assertThat(plan.days().get(0).stops()).extracting(TripPlan.Stop::order).containsExactly(1, 2, 3);
	}

	@Test
	void dailyTotalIsEntryPlusFoodPlusTransport() {
		TripPlan plan = planService.createPlan(
				new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2)));

		for (TripPlan.Day day : plan.days()) {
			Budget b = day.budget();
			assertThat(b.total().local()).isEqualByComparingTo(
					b.entry().local().add(b.food().local()).add(b.transport().local()));
			assertThat(b.total().sgd()).isEqualByComparingTo(new BigDecimal("69.30"));
		}
	}
}
