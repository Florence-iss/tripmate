package com.tripmate.tripmate_backend.service.impl;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.GooglePlace;

/** Calls Google Places API (New) Text Search. The API key comes from GOOGLE_PLACES_API_KEY. */
@Component
public class GooglePlacesClient {

	static final String FIELD_MASK = "places.id,places.displayName,places.formattedAddress,"
			+ "places.businessStatus,places.regularOpeningHours,places.googleMapsUri,places.location,places.photos";

	private final RestClient restClient;
	private final String apiKey;

	public GooglePlacesClient(RestClient.Builder builder,
			@Value("${tripmate.places.api-key:}") String apiKey,
			@Value("${tripmate.places.base-url:https://places.googleapis.com}") String baseUrl) {
		this.restClient = builder.baseUrl(baseUrl).build();
		this.apiKey = apiKey;
	}

	public boolean isConfigured() {
		return apiKey != null && !apiKey.isBlank();
	}

	/** Best match for a text like "Kiyomizu-dera, Kyoto, Japan", or empty if Google finds nothing. */
	public Optional<GooglePlace> searchText(String query) {
		GooglePlace.SearchResponse response = restClient.post()
				.uri("/v1/places:searchText")
				.header("X-Goog-Api-Key", apiKey)
				.header("X-Goog-FieldMask", FIELD_MASK)
				.contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("textQuery", query, "languageCode", "en", "pageSize", 1))
				.retrieve()
				.body(GooglePlace.SearchResponse.class);
		List<GooglePlace> places = response == null || response.places() == null ? List.of() : response.places();
		return places.stream().findFirst();
	}

	/**
	 * A temporary image link for a photo reference, sized to maxWidthPx. Uses skipHttpRedirect so Google
	 * returns the link instead of the image, and the link works without our API key (safe to send to the app).
	 */
	public Optional<String> photoUrl(String photoName, int maxWidthPx) {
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
}
