package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;

class SamplePlanBuilderTest {

	private static PlanRequest trip(String country, String city) {
		return new PlanRequest(country, city, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1));
	}

	@Test
	void findsCurrencyFromCountryName() {
		assertThat(CountryCurrency.forCountry("Myanmar")).contains("MMK");
		assertThat(CountryCurrency.forCountry("japan")).contains("JPY");
		assertThat(CountryCurrency.forCountry("Thailand")).contains("THB");
		assertThat(CountryCurrency.forCountry("USA")).contains("USD");
		assertThat(CountryCurrency.forCountry("South Korea")).contains("KRW");
		assertThat(CountryCurrency.forCountry("Atlantis")).isEmpty();
	}

	@Test
	void pricesSampleInLocalCurrencyAtTodaysRate() {
		// 1 MMK = 0.0006 SGD → S$4.50 temple fee = 7500 MMK
		TripPlan plan = TestDrafts.samplePlanBuilderAt("MMK", "0.0006").build(trip("Myanmar", "Mandalay"));

		assertThat(plan.localCurrency()).isEqualTo("MMK");
		TripPlan.Day day = plan.days().get(0);
		assertThat(day.stops().get(0).entryFee().local()).isEqualByComparingTo("7500");
		assertThat(day.stops().get(0).entryFee().sgd()).isEqualByComparingTo("4.50");
		// entry 7500 + 0 + 18000, mid-range meals 13333 + 25000 + 36667, 2 transit rides × 2500
		assertThat(day.budget().total().local()).isEqualByComparingTo("105500");
		assertThat(day.budget().total().sgd()).isEqualByComparingTo("63.30");
	}

	@Test
	void smallValueCurrenciesUseWholeUnits() {
		// S$4.50 / 0.000609 = 7389.16 MMK → shown as 7389
		TripPlan plan = TestDrafts.samplePlanBuilderAt("MMK", "0.000609").build(trip("Myanmar", "Mandalay"));

		assertThat(plan.days().get(0).stops().get(0).entryFee().local()).isEqualByComparingTo("7389");
		assertThat(plan.days().get(0).stops().get(0).entryFee().local().scale()).isZero();
	}

	@Test
	void fallsBackToSgdWhenCountryUnknownOrRateServiceDown() {
		ExchangeRateClient down = mock(ExchangeRateClient.class);
		when(down.toSgd("JPY")).thenThrow(new ResourceAccessException("timeout"));
		ExchangeRateClient unused = mock(ExchangeRateClient.class);

		TripPlan rateDown = new SamplePlanBuilder(down, new DailyCostCalculator()).build(trip("Japan", "Kyoto"));
		TripPlan unknown = new SamplePlanBuilder(unused, new DailyCostCalculator()).build(trip("Atlantis", "Poseidonia"));

		for (TripPlan plan : new TripPlan[] { rateDown, unknown }) {
			assertThat(plan.localCurrency()).isEqualTo("SGD");
			assertThat(plan.days().get(0).budget().total().local()).isEqualByComparingTo("63.30");
			assertThat(plan.days().get(0).budget().total().sgd()).isEqualByComparingTo("63.30");
		}
	}

	@Test
	void noRateForCurrencyAlsoFallsBackToSgd() {
		ExchangeRateClient noRate = mock(ExchangeRateClient.class);
		when(noRate.toSgd("MMK")).thenReturn(Optional.empty());

		assertThat(new SamplePlanBuilder(noRate, new DailyCostCalculator()).build(trip("Myanmar", "Yangon")).localCurrency()).isEqualTo("SGD");
	}

	@Test
	void japanAtOldPlaceholderRateKeepsFamiliarAmounts() {
		TripPlan plan = TestDrafts.samplePlanBuilderAt("JPY", "0.009").build(trip("Japan", "Kyoto"));

		assertThat(plan.days().get(0).budget().total().local()).isEqualByComparingTo("7034");
		assertThat(plan.carRental().get(0).pricePerDay().local()).isEqualByComparingTo(new BigDecimal("25000"));
	}
}
