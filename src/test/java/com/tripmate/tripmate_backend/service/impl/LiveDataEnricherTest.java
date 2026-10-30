package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.service.WeatherForecaster;

class LiveDataEnricherTest {

	// "Today" is 21 Oct 2026; MET Norway forecasts reach about 9 days ahead (30 Oct)
	private static final Clock TODAY = Clock.fixed(Instant.parse("2026-10-21T04:00:00Z"), ZoneId.of("Asia/Singapore"));

	private final WeatherForecaster weather = mock(WeatherForecaster.class);
	private final ExchangeRateClient rates = mock(ExchangeRateClient.class);
	private final LiveDataEnricher enricher = new LiveDataEnricher(weather, rates, TODAY);

	@BeforeEach
	void setUp() {
		when(rates.toSgd("JPY")).thenReturn(Optional.of(new BigDecimal("0.008")));
		when(weather.forecastDays()).thenReturn(9);
	}

	/** The free sample plan (local amounts: entry 1700, food 5000, transport 334, total 7034 JPY). */
	private static TripPlan samplePlan(LocalDate start, LocalDate end) {
		return new PlanServiceImpl(Optional.empty(), (r, d) -> d, TestDrafts.validator(), p -> p,
				TestDrafts.samplePlanBuilderAt("JPY", "0.009"))
				.createPlan(new PlanRequest("Japan", "Kyoto", start, end), null);
	}

	@Test
	void recalculatesEverySgdAmountWithRealRate() {
		when(weather.dailyForecast("Kyoto", "Japan")).thenReturn(Map.of());
		TripPlan plan = enricher.enrich(samplePlan(LocalDate.of(2026, 10, 25), LocalDate.of(2026, 10, 25)));

		TripPlan.Budget budget = plan.days().get(0).budget();
		assertThat(budget.total().local()).isEqualByComparingTo("7034");
		assertThat(budget.total().sgd()).isEqualByComparingTo("56.27"); // 7034 × 0.008
		assertThat(plan.days().get(0).stops().get(0).entryFee().sgd()).isEqualByComparingTo("4.00");
		assertThat(plan.carRental().get(0).pricePerDay().sgd()).isEqualByComparingTo("200.00");
	}

	@Test
	void usesForecastForDaysItCovers() {
		// Trip 29 Oct – 1 Nov: the forecast only has 29 and 30 Oct
		when(weather.dailyForecast("Kyoto", "Japan")).thenReturn(Map.of(
				LocalDate.of(2026, 10, 29), new TripPlan.Weather("Clear sky", 9, 20),
				LocalDate.of(2026, 10, 30), new TripPlan.Weather("Rain", 11, 15)));

		TripPlan plan = enricher.enrich(samplePlan(LocalDate.of(2026, 10, 29), LocalDate.of(2026, 11, 1)));

		assertThat(plan.days()).extracting(d -> d.weather().summary())
				.containsExactly("Forecast: Clear sky", "Forecast: Rain", "Partly cloudy", "Partly cloudy");
		assertThat(plan.days().get(0).weather().minTempC()).isEqualTo(9);
		assertThat(plan.days().get(0).weather().maxTempC()).isEqualTo(20);
	}

	@Test
	void tripTooFarAheadKeepsTypicalWeatherWithoutAskingForAForecast() {
		TripPlan plan = enricher.enrich(samplePlan(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 2)));

		assertThat(plan.days()).allSatisfy(d -> assertThat(d.weather().summary()).isEqualTo("Partly cloudy"));
		verify(weather, never()).dailyForecast(anyString(), anyString());
	}

	@Test
	void serviceFailureKeepsThePlan() {
		when(rates.toSgd("JPY")).thenThrow(new ResourceAccessException("timeout"));
		when(weather.dailyForecast("Kyoto", "Japan")).thenThrow(new ResourceAccessException("timeout"));
		TripPlan before = samplePlan(LocalDate.of(2026, 10, 25), LocalDate.of(2026, 10, 25));

		TripPlan after = enricher.enrich(before);

		assertThat(after).isEqualTo(before);
	}
}
