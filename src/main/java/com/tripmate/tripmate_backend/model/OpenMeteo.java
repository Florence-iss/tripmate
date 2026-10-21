package com.tripmate.tripmate_backend.model;

import java.util.List;

/** The parts of Open-Meteo's geocoding and forecast replies that TripMate uses. */
public final class OpenMeteo {

	public record GeocodingResponse(List<Place> results) {
	}

	public record Place(String name, String country, double latitude, double longitude) {
	}

	/** Field names match Open-Meteo's JSON. Lists are one entry per day, in date order. */
	public record ForecastResponse(Daily daily) {
	}

	public record Daily(List<String> time, List<Integer> weather_code, List<Double> temperature_2m_max,
			List<Double> temperature_2m_min) {
	}

	private OpenMeteo() {
	}
}
