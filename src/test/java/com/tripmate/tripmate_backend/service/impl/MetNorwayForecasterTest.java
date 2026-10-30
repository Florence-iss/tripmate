package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.TripPlan.Weather;

/** Uses a fake MET Norway server; never calls the real one. */
class MetNorwayForecasterTest {

	// Kyoto (UTC+9 from longitude 135.75): 2 Nov local = 1 Nov 15:00 UTC .. 2 Nov 15:00 UTC
	private static final String KYOTO_JSON = """
			{"properties": {"timeseries": [
			  {"time": "2026-11-01T21:00:00Z", "data": {"instant": {"details": {"air_temperature": 9.6}},
			    "next_6_hours": {"summary": {"symbol_code": "partlycloudy_day"}}}},
			  {"time": "2026-11-02T00:00:00Z", "data": {"instant": {"details": {"air_temperature": 15.2}},
			    "next_6_hours": {"summary": {"symbol_code": "lightrainshowers_day"}}}},
			  {"time": "2026-11-02T06:00:00Z", "data": {"instant": {"details": {"air_temperature": 17.8}},
			    "next_6_hours": {"summary": {"symbol_code": "cloudy"}}}},
			  {"time": "2026-11-02T12:00:00Z", "data": {"instant": {"details": {"air_temperature": 12.1}},
			    "next_6_hours": {"summary": {"symbol_code": "fair_night"}}}},
			  {"time": "2026-11-09T00:00:00Z", "data": {"instant": {"details": {"air_temperature": 11.8}}}}
			]}}""";

	private final CityLocator cities = mock(CityLocator.class);
	private final RestClient.Builder builder = RestClient.builder().baseUrl("https://met.example")
			.defaultHeader("User-Agent", "TripMate/1.0 test@example.com");
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

	private static final class MovableClock extends Clock {
		Instant now = Instant.parse("2026-10-30T12:00:00Z");

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public java.time.ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}
	}

	@Test
	void turnsStepsIntoLocalDaysWithLowHighAndMorningSummary() {
		MovableClock clock = new MovableClock();
		when(cities.locate("Kyoto", "Japan")).thenReturn(Optional.of(new CityLocator.LatLng(35.0116, 135.7681)));
		server.expect(once(), requestTo(Matchers.startsWith("https://met.example/weatherapi/locationforecast/2.0/compact")))
				.andExpect(queryParam("lat", "35.01"))
				.andExpect(queryParam("lon", "135.77"))
				.andExpect(header("User-Agent", "TripMate/1.0 test@example.com"))
				.andRespond(withSuccess(KYOTO_JSON, MediaType.APPLICATION_JSON));
		MetNorwayForecaster forecaster = new MetNorwayForecaster(builder.build(), cities, clock);

		Map<LocalDate, Weather> days = forecaster.dailyForecast("Kyoto", "Japan");

		// 2 Nov local has 4 steps; 9 Nov has only one step (end of the forecast) and is left out
		assertThat(days).containsOnlyKeys(LocalDate.of(2026, 11, 2));
		Weather nov2 = days.get(LocalDate.of(2026, 11, 2));
		assertThat(nov2.minTempC()).isEqualTo(10);
		assertThat(nov2.maxTempC()).isEqualTo(18);
		assertThat(nov2.summary()).isEqualTo("Light rain showers"); // the 09:00 local step

		// Same place again within 3 hours: served from cache (the fake server allows only one call)
		assertThat(forecaster.dailyForecast("Kyoto", "Japan")).isEqualTo(days);
		server.verify();
	}

	@Test
	void unknownCityGivesNoForecast() {
		when(cities.locate("Atlantis", "Nowhere")).thenReturn(Optional.empty());

		assertThat(new MetNorwayForecaster(builder.build(), cities, new MovableClock()).dailyForecast("Atlantis",
				"Nowhere")).isEmpty();
	}

	@Test
	void describesSymbolCodesInPlainWords() {
		assertThat(MetNorwayForecaster.describe("clearsky_day")).isEqualTo("Clear sky");
		assertThat(MetNorwayForecaster.describe("fair_night")).isEqualTo("Mainly clear");
		assertThat(MetNorwayForecaster.describe("heavyrain")).isEqualTo("Heavy rain");
		assertThat(MetNorwayForecaster.describe("rainshowers_polartwilight")).isEqualTo("Rain showers");
		assertThat(MetNorwayForecaster.describe("lightsnowshowers_day")).isEqualTo("Snow showers");
		assertThat(MetNorwayForecaster.describe("heavyrainandthunder")).isEqualTo("Thunderstorm");
		assertThat(MetNorwayForecaster.describe("something_new")).isEqualTo("Mixed weather");
	}
}
