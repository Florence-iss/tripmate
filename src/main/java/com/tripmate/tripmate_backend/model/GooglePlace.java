package com.tripmate.tripmate_backend.model;

import java.util.List;

/** The parts of a Google Places (New) result that TripMate uses. */
public record GooglePlace(
		String id,
		DisplayName displayName,
		String formattedAddress,
		String businessStatus, // OPERATIONAL, CLOSED_TEMPORARILY or CLOSED_PERMANENTLY
		OpeningHours regularOpeningHours,
		String googleMapsUri,
		LatLng location,
		List<Photo> photos,
		Double rating, // 1–5 stars; only asked for in restaurant searches
		Integer userRatingCount) {

	public GooglePlace(String id, DisplayName displayName, String formattedAddress, String businessStatus,
			OpeningHours regularOpeningHours, String googleMapsUri, LatLng location, List<Photo> photos) {
		this(id, displayName, formattedAddress, businessStatus, regularOpeningHours, googleMapsUri, location, photos,
				null, null);
	}

	/** name is a photo reference like "places/ABC/photos/XYZ"; authorAttributions credits the photographer. */
	public record Photo(String name, int widthPx, int heightPx, List<Author> authorAttributions) {
	}

	public record Author(String displayName, String uri) {
	}

	/** Reply from the photo endpoint with skipHttpRedirect=true: a temporary image link without our key. */
	public record PhotoMedia(String name, String photoUri) {
	}

	public record LatLng(double latitude, double longitude) {
	}

	public record DisplayName(String text) {
	}

	/** periods: when it opens (day 0 = Sunday); weekdayDescriptions: 7 lines, Monday first. */
	public record OpeningHours(List<Period> periods, List<String> weekdayDescriptions) {
	}

	/** close is missing for places open 24 hours. */
	public record Period(Point open, Point close) {
	}

	public record Point(int day, int hour, int minute) {
	}

	public record SearchResponse(List<GooglePlace> places) {
	}

	/** Reply from Autocomplete (New): places matching half-typed text. */
	public record AutocompleteResponse(List<Suggestion> suggestions) {
	}

	/** placePrediction is null for typed-text predictions (search terms), which TripMate doesn't use. */
	public record Suggestion(PlacePrediction placePrediction) {
	}

	/** mainText is the place's name; secondaryText where it is (street, area, city). */
	public record PlacePrediction(String placeId, Text text, StructuredFormat structuredFormat) {
	}

	public record StructuredFormat(Text mainText, Text secondaryText) {
	}

	public record Text(String text) {
	}
}
