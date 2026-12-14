package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.HomeFood;
import com.tripmate.tripmate_backend.model.OpenMeteo;

import tools.jackson.databind.json.JsonMapper;

/**
 * Food from home with a fake Google and the real (local) database for the shared 30-day cache. Never calls (or
 * pays for) anything real. Needs `docker compose up -d`.
 */
@SpringBootTest
class HomeFoodFinderDatabaseTest {

	private static final String CITY = "Testville";

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	private final GooglePlacesClient google = mock(GooglePlacesClient.class);
	private final CityCentres cities = mock(CityCentres.class);
	private final GoogleDailyUsage usage = mock(GoogleDailyUsage.class);

	private HomeFoodFinder finderOn(String instant) {
		return new HomeFoodFinder(google, cities, usage, jdbc, json, 20,
				Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
	}

	private static GooglePlace restaurant(String name, String status, double lat, Double rating) {
		return new GooglePlace("id-" + name, new GooglePlace.DisplayName(name), "1 Jalan Test, " + CITY + ", Malaysia",
				status, null, null, new GooglePlace.LatLng(lat, 101.69), null, rating, rating == null ? null : 120);
	}

	@BeforeEach
	@AfterEach
	void clean() {
		jdbc.update("DELETE FROM home_food_cache WHERE query_key LIKE ?", "%|testville|%");
	}

	@BeforeEach
	void defaults() {
		when(google.isConfigured()).thenReturn(true);
		when(cities.centreOf(CITY, "Malaysia")).thenReturn(Optional.of(new OpenMeteo.Place(CITY, "Malaysia", 3.14, 101.69)));
		when(usage.countOne(HomeFoodFinder.USAGE_KIND, 20)).thenReturn(true);
		when(google.searchRestaurants(eq("Myanmar food restaurant"), eq(3.14), eq(101.69), anyInt())).thenReturn(List.of(
				restaurant("Yangon Kitchen", "OPERATIONAL", 3.15, 4.6),
				restaurant("Closed Mohinga House", "CLOSED_PERMANENTLY", 3.15, 4.9),
				restaurant("Far Away Myanmar", "OPERATIONAL", 4.5, 4.8), // ~150 km away: another city
				restaurant("Shwe Taung", "OPERATIONAL", 3.13, null)));
	}

	@Test
	void listsOpenRestaurantsNearTheCityWithRatingsAndShortAddresses() {
		HomeFood food = finderOn("2026-12-14T10:00:00Z").find("Myanmar", CITY, "Malaysia");

		assertThat(food.note()).isNull();
		assertThat(food.restaurants()).extracting(HomeFood.Restaurant::name).containsExactly("Yangon Kitchen", "Shwe Taung");
		HomeFood.Restaurant first = food.restaurants().get(0);
		assertThat(first.rating()).isEqualTo(4.6);
		assertThat(first.ratingCount()).isEqualTo(120);
		assertThat(first.address()).isEqualTo("1 Jalan Test, " + CITY);
		assertThat(first.placeId()).isEqualTo("id-Yangon Kitchen");
	}

	@Test
	void theSameSearchIsAnsweredFromTheDatabaseFor30Days() {
		finderOn("2026-12-14T10:00:00Z").find("Myanmar", CITY, "Malaysia");
		HomeFood again = finderOn("2027-01-10T10:00:00Z").find("myanmar", CITY, "malaysia"); // a restarted server

		assertThat(again.restaurants()).hasSize(2);
		verify(google, times(1)).searchRestaurants(anyString(), anyDouble(), anyDouble(), anyInt());
		verify(usage, times(1)).countOne(anyString(), anyInt());

		finderOn("2027-01-20T10:00:00Z").find("Myanmar", CITY, "Malaysia"); // over 30 days: asked again
		verify(google, times(2)).searchRestaurants(anyString(), anyDouble(), anyDouble(), anyInt());
	}

	@Test
	void dailyCapGoogleDownOrUnknownCityGiveANoteAndNothingIsKept() {
		when(usage.countOne(HomeFoodFinder.USAGE_KIND, 20)).thenReturn(false);
		assertThat(finderOn("2026-12-14T10:00:00Z").find("Myanmar", CITY, "Malaysia").note()).contains("used up");
		verify(google, never()).searchRestaurants(anyString(), anyDouble(), anyDouble(), anyInt());

		when(usage.countOne(HomeFoodFinder.USAGE_KIND, 20)).thenReturn(true);
		when(google.searchRestaurants(eq("Thai food restaurant"), anyDouble(), anyDouble(), anyInt()))
				.thenThrow(new RestClientException("down"));
		assertThat(finderOn("2026-12-14T10:00:00Z").find("Thai", CITY, "Malaysia").note()).contains("couldn't reach");

		when(cities.centreOf("Nowhere", "Malaysia")).thenReturn(Optional.empty());
		assertThat(finderOn("2026-12-14T10:00:00Z").find("Myanmar", "Nowhere", "Malaysia").note())
				.contains("couldn't find Nowhere");

		assertThat(jdbc.queryForObject("SELECT count(*) FROM home_food_cache WHERE query_key LIKE ?", Integer.class,
				"%|testville|%")).isZero();
	}

	@Test
	void noRestaurantsFoundSaysSo() {
		when(google.searchRestaurants(eq("Mongolian food restaurant"), anyDouble(), anyDouble(), anyInt()))
				.thenReturn(List.of());

		HomeFood food = finderOn("2026-12-14T10:00:00Z").find("Mongolian", CITY, "Malaysia");

		assertThat(food.restaurants()).isEmpty();
		assertThat(food.note()).isEqualTo("Google found no Mongolian restaurants near " + CITY + ".");
	}

	@Test
	void onlyLetterCuisinesAreAccepted() {
		assertThat(HomeFoodFinder.tidyCuisine("  Myanmar  ")).isEqualTo("Myanmar");
		assertThat(HomeFoodFinder.tidyCuisine("Sri Lankan")).isEqualTo("Sri Lankan");
		assertThat(HomeFoodFinder.tidyCuisine("ပြည်ထောင်စု")).isNull(); // Myanmar letters include marks; not needed
		assertThat(HomeFoodFinder.tidyCuisine("x")).isNull();
		assertThat(HomeFoodFinder.tidyCuisine("pizza; drop table")).isNull();
		assertThat(HomeFoodFinder.tidyCuisine("a".repeat(31))).isNull();
	}
}
