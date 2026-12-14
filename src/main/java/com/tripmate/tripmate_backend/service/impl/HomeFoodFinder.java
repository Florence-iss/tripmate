package com.tripmate.tripmate_backend.service.impl;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.HomeFood;
import com.tripmate.tripmate_backend.model.HomeFood.Restaurant;
import com.tripmate.tripmate_backend.model.OpenMeteo;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Finds restaurants serving the traveller's home food (e.g. Myanmar food) in the trip's city, with Google's
 * restaurant search. That search is paid after 1,000 a month, so:
 * <ul>
 * <li>each cuisine + city list is kept for 30 days in the database (home_food_cache) and shared by everyone;</li>
 * <li>at most HOME_FOOD_LIMIT_PER_DAY (20) new Google searches a day (google_daily_usage), then a note says so.</li>
 * </ul>
 * Only open restaurants within 40 km of the city centre are kept, so a city without any doesn't list another
 * city's.
 */
@Service
public class HomeFoodFinder {

	static final String USAGE_KIND = "HOME_FOOD";
	static final int MAX_RESTAURANTS = 6;
	static final int SEARCH_RADIUS_METERS = 30_000;
	static final double MAX_KM_FROM_CENTRE = 40;
	static final Duration KEEP_FOR = Duration.ofDays(30);
	private static final TypeReference<List<Restaurant>> LIST = new TypeReference<>() {
	};

	private static final Logger log = LoggerFactory.getLogger(HomeFoodFinder.class);

	private final GooglePlacesClient google;
	private final CityCentres cities;
	private final GoogleDailyUsage usage;
	private final JdbcTemplate jdbc;
	private final JsonMapper json;
	private final int perDay;
	private final Clock clock;

	@Autowired
	public HomeFoodFinder(GooglePlacesClient google, CityCentres cities, GoogleDailyUsage usage, JdbcTemplate jdbc,
			JsonMapper json, @Value("${tripmate.food.home-limit-per-day:20}") int perDay) {
		this(google, cities, usage, jdbc, json, perDay, Clock.systemUTC());
	}

	HomeFoodFinder(GooglePlacesClient google, CityCentres cities, GoogleDailyUsage usage, JdbcTemplate jdbc,
			JsonMapper json, int perDay, Clock clock) {
		this.google = google;
		this.cities = cities;
		this.usage = usage;
		this.jdbc = jdbc;
		this.json = json;
		this.perDay = perDay;
		this.clock = clock;
	}

	/** The cuisine as typed, tidied: letters, spaces, hyphens and apostrophes, 2–30 characters; null if not. */
	public static String tidyCuisine(String typed) {
		String text = typed == null ? "" : typed.strip().replaceAll("\\s+", " ");
		return text.length() >= 2 && text.length() <= 30 && text.matches("[\\p{L}][\\p{L} '\\-]*") ? text : null;
	}

	/** cuisine must already be tidied ({@link #tidyCuisine}); city and country are the trip's. */
	public HomeFood find(String cuisine, String city, String country) {
		String cityName = city.strip();
		String countryName = country.strip();
		String key = (cuisine + "|" + cityName + "|" + countryName).toLowerCase(Locale.ROOT);
		Optional<List<Restaurant>> kept = cached(key);
		if (kept.isPresent()) {
			return result(cuisine, cityName, kept.get());
		}
		if (!google.isConfigured()) {
			return new HomeFood(cuisine, cityName, List.of(), "Restaurant search isn't available right now.");
		}
		Optional<OpenMeteo.Place> centre = cities.centreOf(cityName, countryName);
		if (centre.isEmpty()) {
			return new HomeFood(cuisine, cityName, List.of(), "We couldn't find " + cityName + " on the map.");
		}
		if (!usage.countOne(USAGE_KIND, perDay)) {
			log.info("Food-from-home searches paused until tomorrow (UTC): {} used today", perDay);
			return new HomeFood(cuisine, cityName, List.of(),
					"Today's restaurant searches are used up. Please try again tomorrow.");
		}
		List<GooglePlace> found;
		try {
			found = google.searchRestaurants(cuisine + " food restaurant", centre.get().latitude(),
					centre.get().longitude(), SEARCH_RADIUS_METERS);
		}
		catch (RestClientException e) {
			log.warn("Food-from-home search failed for {} in {}: {}", cuisine, cityName, e.getMessage());
			return new HomeFood(cuisine, cityName, List.of(), "We couldn't reach Google. Please try again soon.");
		}
		List<Restaurant> restaurants = found.stream()
				.filter(p -> p != null && p.displayName() != null && p.displayName().text() != null
						&& p.location() != null && !isClosed(p.businessStatus()))
				.filter(p -> straightKm(centre.get(), p.location()) <= MAX_KM_FROM_CENTRE)
				.map(p -> new Restaurant(p.displayName().text().strip(), withoutCountry(p.formattedAddress(), countryName),
						p.rating(), p.userRatingCount(), p.location().latitude(), p.location().longitude(), p.id()))
				.limit(MAX_RESTAURANTS)
				.toList();
		keep(key, restaurants);
		return result(cuisine, cityName, restaurants);
	}

	private static HomeFood result(String cuisine, String city, List<Restaurant> restaurants) {
		return new HomeFood(cuisine, city, restaurants,
				restaurants.isEmpty() ? "Google found no " + cuisine + " restaurants near " + city + "." : null);
	}

	private Optional<List<Restaurant>> cached(String key) {
		List<Optional<List<Restaurant>>> rows = jdbc.query(
				"SELECT places_json FROM home_food_cache WHERE query_key = ? AND fetched_at > ?",
				(rs, n) -> Optional.ofNullable(json.readValue(rs.getString(1), LIST)), key,
				Timestamp.from(clock.instant().minus(KEEP_FOR)));
		return rows.isEmpty() ? Optional.empty() : rows.get(0);
	}

	private void keep(String key, List<Restaurant> restaurants) {
		jdbc.update("""
				INSERT INTO home_food_cache (query_key, places_json, fetched_at) VALUES (?, ?, ?)
				ON CONFLICT (query_key) DO UPDATE SET places_json = EXCLUDED.places_json, fetched_at = EXCLUDED.fetched_at""",
				key, json.writeValueAsString(restaurants), Timestamp.from(Instant.now(clock)));
	}

	private static boolean isClosed(String status) {
		return "CLOSED_PERMANENTLY".equals(status) || "CLOSED_TEMPORARILY".equals(status);
	}

	private static double straightKm(OpenMeteo.Place centre, GooglePlace.LatLng at) {
		Double road = DailyCostCalculator.roadKm(centre.latitude(), centre.longitude(), at.latitude(), at.longitude());
		return road == null ? Double.MAX_VALUE : road / DailyCostCalculator.ROAD_FACTOR;
	}

	/** "Jalan Ampang, Kuala Lumpur, Malaysia" → "Jalan Ampang, Kuala Lumpur": the user already chose the country. */
	static String withoutCountry(String address, String country) {
		if (address == null) {
			return "";
		}
		String end = ", " + country;
		String text = address.strip();
		return text.length() > end.length() && text.toLowerCase(Locale.ROOT).endsWith(end.toLowerCase(Locale.ROOT))
				? text.substring(0, text.length() - end.length())
				: text;
	}
}
