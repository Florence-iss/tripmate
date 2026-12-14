package com.tripmate.tripmate_backend.service.impl;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.OpenMeteo;
import com.tripmate.tripmate_backend.model.PlaceSuggestion;

/**
 * Suggests hotels, areas and places in the trip's city while the user types in the "Staying at" box, so the name
 * they pick is one Google knows (the plan later looks the stay up on Google). Uses Google Autocomplete, which is
 * paid after 10,000 calls a month, so:
 * <ul>
 * <li>only places within 50 km of the city (found free with Open-Meteo) are asked for;</li>
 * <li>answers are remembered, so the same letters in the same city aren't asked again;</li>
 * <li>at most PLACE_SUGGEST_LIMIT_PER_DAY (300) Google calls a day, counted in the database: about 9,300 a month at
 * most, inside Google's free 10,000. After that the list is empty until the next day (UTC).</li>
 * </ul>
 * Hints are optional: if anything fails, the list is just empty and the user types the name themselves.
 */
@Component
public class PlaceSuggester {

	static final int MAX_SUGGESTIONS = 5;
	static final int MIN_LETTERS = 3;
	static final int MAX_LETTERS = 80;
	static final int RADIUS_METERS = 50_000; // Google's largest; covers a city and its suburbs
	static final String USAGE_KIND = "PLACE_SUGGEST";
	private static final int CACHE_SIZE = 2000;

	private static final Logger log = LoggerFactory.getLogger(PlaceSuggester.class);

	private final GooglePlacesClient google;
	private final OpenMeteoClient openMeteo;
	private final GoogleDailyUsage usage;
	private final int perDay;

	/** City → its centre, or empty if Open-Meteo doesn't know it (also remembered, so it isn't asked again). */
	private final Map<String, Optional<OpenMeteo.Place>> cities = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Optional<OpenMeteo.Place>> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	/** Most recently used answers, oldest dropped first. */
	private final Map<String, List<PlaceSuggestion>> cache = new LinkedHashMap<>(256, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, List<PlaceSuggestion>> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	public PlaceSuggester(GooglePlacesClient google, OpenMeteoClient openMeteo, GoogleDailyUsage usage,
			@Value("${tripmate.places.suggest-limit-per-day:300}") int perDay) {
		this.google = google;
		this.openMeteo = openMeteo;
		this.usage = usage;
		this.perDay = perDay;
	}

	public List<PlaceSuggestion> suggest(String typed, String city, String country) {
		String text = tidy(typed);
		String cityName = tidy(city);
		String countryName = tidy(country);
		if (text.length() < MIN_LETTERS || text.length() > MAX_LETTERS || cityName.length() < 2
				|| cityName.length() > 100 || countryName.length() < 2 || countryName.length() > 100
				|| !google.isConfigured()) {
			return List.of();
		}
		String key = (cityName + "|" + countryName + "|" + text).toLowerCase(Locale.ROOT);
		synchronized (cache) {
			List<PlaceSuggestion> known = cache.get(key);
			if (known != null) {
				return known;
			}
		}
		Optional<OpenMeteo.Place> centre = centreOf(cityName, countryName);
		if (centre.isEmpty()) {
			return List.of();
		}
		if (!usage.countOne(USAGE_KIND, perDay)) {
			log.info("Place hints paused until tomorrow (UTC): {} Google calls used today", perDay);
			return List.of();
		}
		List<GooglePlace.PlacePrediction> found;
		try {
			found = google.autocomplete(text, centre.get().latitude(), centre.get().longitude(), RADIUS_METERS);
		}
		catch (RestClientException e) {
			log.warn("Place hints unavailable for '{}' in {}: {}", text, cityName, e.getMessage());
			return List.of(); // not remembered, so the next try asks again
		}
		List<PlaceSuggestion> suggestions = found.stream()
				.map(PlaceSuggester::toSuggestion)
				.map(s -> withoutCountry(s, countryName))
				.filter(s -> !s.name().isBlank())
				.distinct()
				.limit(MAX_SUGGESTIONS)
				.toList();
		synchronized (cache) {
			cache.put(key, suggestions);
		}
		return suggestions;
	}

	private Optional<OpenMeteo.Place> centreOf(String city, String country) {
		String key = (city + "|" + country).toLowerCase(Locale.ROOT);
		synchronized (cities) {
			Optional<OpenMeteo.Place> known = cities.get(key);
			if (known != null) {
				return known;
			}
		}
		try {
			Optional<OpenMeteo.Place> place = openMeteo.findCity(city, country)
					.filter(p -> country.equalsIgnoreCase(p.country())); // the wrong country's city would mislead
			synchronized (cities) {
				cities.put(key, place);
			}
			return place;
		}
		catch (RestClientException e) {
			log.warn("Open-Meteo could not locate {}, {} for place hints: {}", city, country, e.getMessage());
			return Optional.empty(); // not remembered: try again next time
		}
	}

	static PlaceSuggestion toSuggestion(GooglePlace.PlacePrediction p) {
		String name = p.structuredFormat() != null && p.structuredFormat().mainText() != null
				? p.structuredFormat().mainText().text()
				: p.text() != null ? p.text().text() : null;
		String address = p.structuredFormat() != null && p.structuredFormat().secondaryText() != null
				? p.structuredFormat().secondaryText().text()
				: null;
		return new PlaceSuggestion(name == null ? "" : name.strip(), address == null ? "" : address.strip());
	}

	/** "Jalan Ampang, Kuala Lumpur, Malaysia" → "Jalan Ampang, Kuala Lumpur": the user already chose the country. */
	static PlaceSuggestion withoutCountry(PlaceSuggestion s, String country) {
		String end = ", " + country;
		String address = s.address();
		if (address.length() > end.length() && address.toLowerCase(Locale.ROOT).endsWith(end.toLowerCase(Locale.ROOT))) {
			address = address.substring(0, address.length() - end.length());
		}
		return new PlaceSuggestion(s.name(), address);
	}

	private static String tidy(String text) {
		return text == null ? "" : text.strip().replaceAll("\\s+", " ");
	}
}
