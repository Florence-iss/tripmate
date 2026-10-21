package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.OpenMeteo;

class OpenMeteoClientTest {

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
	private final OpenMeteoClient client = new OpenMeteoClient(builder, "https://geo.example", "https://wx.example");

	@Test
	void prefersCityInRequestedCountry() {
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://geo.example/v1/search")))
				.andExpect(queryParam("name", "Kyoto"))
				.andRespond(withSuccess("""
						{"results": [
						  {"name": "Kyoto", "country": "Tanzania", "latitude": -2.05, "longitude": 31.68},
						  {"name": "Kyoto", "country": "Japan", "latitude": 35.02, "longitude": 135.75}]}""",
						MediaType.APPLICATION_JSON));

		assertThat(client.findCity("Kyoto", "japan")).hasValueSatisfying(p -> assertThat(p.latitude()).isEqualTo(35.02));
	}

	@Test
	void asksForDailyForecastBetweenDates() {
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://wx.example/v1/forecast")))
				.andExpect(queryParam("start_date", "2026-11-01"))
				.andExpect(queryParam("end_date", "2026-11-02"))
				.andExpect(queryParam("daily", "weather_code,temperature_2m_max,temperature_2m_min"))
				.andRespond(withSuccess("""
						{"daily": {"time": ["2026-11-01", "2026-11-02"], "weather_code": [3, 61],
						 "temperature_2m_max": [17.5, 15.7], "temperature_2m_min": [11.1, 11.0]}}""",
						MediaType.APPLICATION_JSON));

		OpenMeteo.Daily daily = client.dailyForecast(new OpenMeteo.Place("Kyoto", "Japan", 35.02, 135.75),
				LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2));

		assertThat(daily.weather_code()).containsExactly(3, 61);
		assertThat(daily.temperature_2m_max()).containsExactly(17.5, 15.7);
	}
}
