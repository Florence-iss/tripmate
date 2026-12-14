package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;

/**
 * Calls Google Places API (New): Text Search, Place Details (photos) and Autocomplete. The API key comes from
 * GOOGLE_PLACES_API_KEY.
 * Remembers when Google last failed (refused key, outage, timeout), so {@link #isWorking()} can stop paid AI plans
 * from being made while their places can't be checked.
 */
@Component
public class GooglePlacesClient {

	static final String FIELD_MASK = "places.id,places.displayName,places.formattedAddress,"
			+ "places.businessStatus,places.regularOpeningHours,places.googleMapsUri,places.location,places.photos";

	/** For restaurant lists: no hours or photos, but the rating (Google's Enterprise kind of Text Search). */
	static final String FOOD_FIELD_MASK = "places.id,places.displayName,places.formattedAddress,places.businessStatus,"
			+ "places.googleMapsUri,places.location,places.rating,places.userRatingCount";

	/** Asks only for place IDs: Google's free kind of Text Search, used to see if Google works again. */
	static final String PROBE_FIELD_MASK = "places.id";
	/** Place Details asking only for photos (Google's free IDs-only kind). */
	static final String PHOTOS_FIELD_MASK = "photos";
	/** After a failure, wait this long before checking Google again. */
	static final Duration RECHECK_AFTER = Duration.ofMinutes(5);

	private static final Logger log = LoggerFactory.getLogger(GooglePlacesClient.class);

	private final RestClient restClient;
	private final String apiKey;
	private final Clock clock;
	private volatile Instant lastFailure; // null = the last call worked
	private UsageStats stats; // null = calls aren't counted (tests)

	@Autowired
	public GooglePlacesClient(RestClient.Builder builder,
			@Value("${tripmate.places.api-key:}") String apiKey,
			@Value("${tripmate.places.base-url:https://places.googleapis.com}") String baseUrl) {
		this(builder, apiKey, baseUrl, Clock.systemUTC());
	}

	GooglePlacesClient(RestClient.Builder builder, String apiKey, String baseUrl, Clock clock) {
		this.restClient = builder.baseUrl(baseUrl).build();
		this.apiKey = apiKey;
		this.clock = clock;
	}

	/** Counts every paid call by kind for the admin page; missing in some tests. */
	@Autowired(required = false)
	void setUsageStats(UsageStats stats) {
		this.stats = stats;
	}

	private void count(String kind) {
		if (stats != null) {
			stats.add(kind);
		}
	}

	public boolean isConfigured() {
		return apiKey != null && !apiKey.isBlank();
	}

	/**
	 * False if Google failed recently. Within RECHECK_AFTER of a failure this answers straight away; after that it
	 * tries one free IDs-only search to see if Google works again. True if no key is set (places aren't checked).
	 */
	public boolean isWorking() {
		Instant failed = lastFailure;
		if (!isConfigured() || failed == null) {
			return true;
		}
		if (clock.instant().isBefore(failed.plus(RECHECK_AFTER))) {
			return false;
		}
		try {
			search("Singapore", PROBE_FIELD_MASK);
			log.info("Google Places works again");
			return true;
		}
		catch (RestClientException e) {
			return false; // search() already noted the failure
		}
	}

	/** Best match for a text like "Kiyomizu-dera, Kyoto, Japan", or empty if Google finds nothing. */
	public Optional<GooglePlace> searchText(String query) {
		count(UsageStats.GOOGLE_PLACE_CHECK); // Text Search Enterprise (opening hours): 1,000 free a month
		GooglePlace.SearchResponse response = search(query, FIELD_MASK);
		List<GooglePlace> places = response == null || response.places() == null ? List.of() : response.places();
		return places.stream().findFirst();
	}

	/**
	 * The place's first photo as Google lists it right now. Google's photo references expire and must not be
	 * stored, so this is asked again each time a photo is shown. Asking only for photos is Google's free kind of
	 * Place Details. Photo calls don't pause AI plans: a missing photo doesn't mean Google is down.
	 */
	public Optional<GooglePlace.Photo> currentPhoto(String placeId) {
		GooglePlace place = restClient.get()
				.uri(u -> u.path("/v1/places/{id}").build(placeId))
				.header("X-Goog-Api-Key", apiKey)
				.header("X-Goog-FieldMask", PHOTOS_FIELD_MASK)
				.retrieve()
				.body(GooglePlace.class);
		return place == null || place.photos() == null ? Optional.empty()
				: place.photos().stream().filter(p -> p != null && p.name() != null && !p.name().isBlank()).findFirst();
	}

	/**
	 * A temporary image link for a fresh photo reference (from {@link #currentPhoto}), sized to maxWidthPx. Uses
	 * skipHttpRedirect so Google returns the link instead of the image, and the link works without our API key
	 * (safe to send to the app).
	 */
	public Optional<String> photoUrl(String photoName, int maxWidthPx) {
		count(UsageStats.GOOGLE_PHOTO); // Place Details Photos: 1,000 free a month
		GooglePlace.PhotoMedia media = restClient.get()
				.uri(u -> u.path("/v1/" + photoName + "/media")
						.queryParam("maxWidthPx", maxWidthPx)
						.queryParam("skipHttpRedirect", true)
						.build())
				.header("X-Goog-Api-Key", apiKey)
				.retrieve()
				.body(GooglePlace.PhotoMedia.class);
		return Optional.ofNullable(media).map(GooglePlace.PhotoMedia::photoUri).filter(uri -> !uri.isBlank());
	}

	/**
	 * Places whose name matches half-typed text, only within radiusMeters of a point (the trip's city), e.g. hotels
	 * for the "Staying at" box. Each call is a paid Autocomplete request (10,000 free a month), so callers cap and
	 * remember them. Hint failures don't pause AI plans.
	 */
	public List<GooglePlace.PlacePrediction> autocomplete(String input, double latitude, double longitude,
			int radiusMeters) {
		count(UsageStats.GOOGLE_AUTOCOMPLETE); // Autocomplete Requests: 10,000 free a month
		Map<String, Object> circle = Map.of("center", Map.of("latitude", latitude, "longitude", longitude),
				"radius", radiusMeters);
		GooglePlace.AutocompleteResponse response = restClient.post()
				.uri("/v1/places:autocomplete")
				.header("X-Goog-Api-Key", apiKey)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("input", input, "languageCode", "en", "locationRestriction", Map.of("circle", circle)))
				.retrieve()
				.body(GooglePlace.AutocompleteResponse.class);
		if (response == null || response.suggestions() == null) {
			return List.of();
		}
		return response.suggestions().stream()
				.map(GooglePlace.Suggestion::placePrediction)
				.filter(p -> p != null)
				.toList();
	}

	/**
	 * Restaurants matching a text like "Myanmar food restaurant", near a point (the trip's city). A paid Enterprise
	 * Text Search (1,000 free a month), so callers cap and remember these. Restaurant searches don't pause AI plans.
	 */
	public List<GooglePlace> searchRestaurants(String text, double latitude, double longitude, int radiusMeters) {
		count(UsageStats.GOOGLE_RESTAURANT_SEARCH); // Text Search Enterprise (ratings), shared with place checks
		Map<String, Object> circle = Map.of("center", Map.of("latitude", latitude, "longitude", longitude),
				"radius", radiusMeters);
		GooglePlace.SearchResponse response = restClient.post()
				.uri("/v1/places:searchText")
				.header("X-Goog-Api-Key", apiKey)
				.header("X-Goog-FieldMask", FOOD_FIELD_MASK)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("textQuery", text, "languageCode", "en", "pageSize", 10, "includedType", "restaurant",
						"locationBias", Map.of("circle", circle)))
				.retrieve()
				.body(GooglePlace.SearchResponse.class);
		return response == null || response.places() == null ? List.of() : response.places();
	}

	private GooglePlace.SearchResponse search(String query, String fieldMask) {
		return noting(() -> restClient.post()
				.uri("/v1/places:searchText")
				.header("X-Goog-Api-Key", apiKey)
				.header("X-Goog-FieldMask", fieldMask)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("textQuery", query, "languageCode", "en", "pageSize", 1))
				.retrieve()
				.body(GooglePlace.SearchResponse.class));
	}

	/** Runs one Google call and remembers whether it worked. */
	private <T> T noting(java.util.function.Supplier<T> call) {
		try {
			T result = call.get();
			lastFailure = null;
			return result;
		}
		catch (RestClientException e) {
			if (lastFailure == null) {
				log.warn("Google Places failed; AI plans pause until it works again: {}", e.getMessage());
			}
			lastFailure = clock.instant();
			throw e;
		}
	}
}
