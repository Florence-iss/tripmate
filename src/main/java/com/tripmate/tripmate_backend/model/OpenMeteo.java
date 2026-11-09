package com.tripmate.tripmate_backend.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** The parts of Open-Meteo's geocoding reply that TripMate uses. */
public final class OpenMeteo {

	public record GeocodingResponse(List<Place> results) {
	}

	public record Place(String name, String country, double latitude, double longitude) {
	}

	/** The same reply, read for city suggestions: what kind of place it is and how many people live there. */
	public record SearchResponse(List<Match> results) {
	}

	/**
	 * @param admin1      state or province, e.g. "Kyoto Prefecture"
	 * @param featureCode GeoNames kind of place; cities, towns and villages start with "PPL"
	 */
	public record Match(String name, String country, String admin1, @JsonProperty("feature_code") String featureCode,
			Long population) {
	}

	private OpenMeteo() {
	}
}
