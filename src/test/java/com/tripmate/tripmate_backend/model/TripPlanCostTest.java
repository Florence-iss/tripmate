package com.tripmate.tripmate_backend.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Money;

import tools.jackson.databind.json.JsonMapper;

class TripPlanCostTest {

	private static Money thb(String local, String sgd) {
		return new Money(new BigDecimal(local), sgd == null ? null : new BigDecimal(sgd));
	}

	private static Day day(int n, Budget budget) {
		return new Day(n, LocalDate.of(2027, 1, n), null, List.of(), budget);
	}

	private static TripPlan plan(int travelers, List<Day> days) {
		return new TripPlan("Thailand", "Chiang Mai", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, days.size()),
				travelers, TravelStyle.BUDGET, TransportMode.SELF_DRIVE, null, "THB", List.of(), List.of(), List.of(),
				days);
	}

	@Test
	void addsUpEveryDayAndSplitsPerTraveller() {
		TripPlan plan = plan(2, List.of(
				day(1, new Budget(thb("300", "11.70"), thb("900", "35.10"), thb("1500", "58.50"), thb("2700", "105.30"), null)),
				day(2, new Budget(thb("0", "0.00"), thb("800", "31.20"), thb("1401", "54.64"), thb("2201", "85.84"), null))));

		TripPlan.TripCost cost = plan.tripCost();

		assertThat(cost.entry()).isEqualTo(thb("300", "11.70"));
		assertThat(cost.food()).isEqualTo(thb("1700", "66.30"));
		assertThat(cost.transport()).isEqualTo(thb("2901", "113.14"));
		assertThat(cost.total()).isEqualTo(thb("4901", "191.14"));
		assertThat(cost.perPerson()).isEqualTo(thb("2451", "95.57")); // rounded half up
	}

	@Test
	void sgdIsLeftOutIfAnyDayHasNoRate() {
		TripPlan plan = plan(1, List.of(
				day(1, new Budget(thb("1", "0.04"), thb("1", "0.04"), thb("1", "0.04"), thb("3", "0.12"), null)),
				day(2, new Budget(thb("1", null), thb("1", null), thb("1", null), thb("3", null), null))));

		assertThat(plan.tripCost().total()).isEqualTo(thb("6", null));
		assertThat(plan(1, List.of(day(1, null))).tripCost()).isNull();
	}

	@Test
	void sentWithThePlanButIgnoredWhenASavedTripIsReadBack() {
		JsonMapper json = JsonMapper.builder().findAndAddModules().build();
		TripPlan plan = plan(1, List.of(
				day(1, new Budget(thb("1", "0.04"), thb("1", "0.04"), thb("1", "0.04"), thb("3", "0.12"), null))));

		String sent = json.writeValueAsString(plan);
		assertThat(sent).contains("\"tripCost\"");

		TripPlan readBack = json.readValue(sent, TripPlan.class);
		assertThat(readBack.tripCost().total()).isEqualTo(thb("3", "0.12"));
	}
}
