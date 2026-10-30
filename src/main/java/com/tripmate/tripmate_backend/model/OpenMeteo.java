package com.tripmate.tripmate_backend.model;

import java.util.List;

/** The parts of Open-Meteo's geocoding reply that TripMate uses. */
public final class OpenMeteo {

	public record GeocodingResponse(List<Place> results) {
	}

	public record Place(String name, String country, double latitude, double longitude) {
	}

	private OpenMeteo() {
	}
}
