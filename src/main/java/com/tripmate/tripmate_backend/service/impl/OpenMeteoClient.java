package com.tripmate.tripmate_backend.service.impl;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.OpenMeteo;

/** Open-Meteo geocoding (free, no key): finds a city's location. Fallback for CityLocator when Google is off. */
@Component
public class OpenMeteoClient {

	private final RestClient geocoding;

	public OpenMeteoClient(RestClient.Builder builder,
			@Value("${tripmate.weather.geocoding-url:https://geocoding-api.open-meteo.com}") String geocodingUrl) {
		this.geocoding = builder.clone().baseUrl(geocodingUrl).build();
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

	/** Places whose name starts with the text typed so far (Open-Meteo matches from the start of the name). */
	public List<OpenMeteo.Match> search(String text) {
		OpenMeteo.SearchResponse response = geocoding.get()
				.uri(u -> u.path("/v1/search").queryParam("name", text).queryParam("count", 20)
						.queryParam("language", "en").queryParam("format", "json").build())
				.retrieve()
				.body(OpenMeteo.SearchResponse.class);
		return response == null || response.results() == null ? List.of() : response.results();
	}
}
