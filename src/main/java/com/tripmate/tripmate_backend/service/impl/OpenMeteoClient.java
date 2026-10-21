package com.tripmate.tripmate_backend.service.impl;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.OpenMeteo;

/** Open-Meteo (free, no key): finds a city's location and its daily forecast. */
@Component
public class OpenMeteoClient {

	/** Open-Meteo forecasts today plus the next 15 days. */
	public static final int FORECAST_DAYS = 16;

	private final RestClient geocoding;
	private final RestClient forecast;

	public OpenMeteoClient(RestClient.Builder builder,
			@Value("${tripmate.weather.geocoding-url:https://geocoding-api.open-meteo.com}") String geocodingUrl,
			@Value("${tripmate.weather.forecast-url:https://api.open-meteo.com}") String forecastUrl) {
		this.geocoding = builder.clone().baseUrl(geocodingUrl).build();
		this.forecast = builder.clone().baseUrl(forecastUrl).build();
	}

	/** The best match for the city, preferring one in the given country. */
	public Optional<OpenMeteo.Place> findCity(String city, String country) {
		OpenMeteo.GeocodingResponse response = geocoding.get()
				.uri(u -> u.path("/v1/search").queryParam("name", city).queryParam("count", 10)
						.queryParam("language", "en").queryParam("format", "json").build())
				.retrieve()
				.body(OpenMeteo.GeocodingResponse.class);
		List<OpenMeteo.Place> places = response == null || response.results() == null ? List.of() : response.results();
		return places.stream().filter(p -> country.equalsIgnoreCase(p.country())).findFirst()
				.or(() -> places.stream().findFirst());
	}

	/** Daily weather from start to end (both inside the forecast range). */
	public OpenMeteo.Daily dailyForecast(OpenMeteo.Place place, LocalDate start, LocalDate end) {
		OpenMeteo.ForecastResponse response = forecast.get()
				.uri(u -> u.path("/v1/forecast")
						.queryParam("latitude", place.latitude()).queryParam("longitude", place.longitude())
						.queryParam("daily", "weather_code,temperature_2m_max,temperature_2m_min")
						.queryParam("timezone", "auto")
						.queryParam("start_date", start).queryParam("end_date", end).build())
				.retrieve()
				.body(OpenMeteo.ForecastResponse.class);
		return response == null ? null : response.daily();
	}
}
