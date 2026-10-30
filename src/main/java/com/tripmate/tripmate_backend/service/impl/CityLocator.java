package com.tripmate.tripmate_backend.service.impl;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.OpenMeteo;

/**
 * Finds a city's map location: Google Places first (not affected by shared-address limits on the host),
 * Open-Meteo geocoding as a fallback when no Google key is set. Results are kept in memory.
 */
@Component
public class CityLocator {

	private static final Logger log = LoggerFactory.getLogger(CityLocator.class);

	public record LatLng(double latitude, double longitude) {
	}

	private final GooglePlacesClient google;
	private final OpenMeteoClient openMeteo;
	private final Map<String, LatLng> found = new ConcurrentHashMap<>();

	public CityLocator(GooglePlacesClient google, OpenMeteoClient openMeteo) {
		this.google = google;
		this.openMeteo = openMeteo;
	}

	public Optional<LatLng> locate(String city, String country) {
		String key = (city.trim() + ", " + country.trim()).toLowerCase(Locale.ROOT);
		LatLng cached = found.get(key);
		if (cached != null) {
			return Optional.of(cached);
		}
		Optional<LatLng> result = fromGoogle(city, country).or(() -> fromOpenMeteo(city, country));
		result.ifPresent(r -> found.put(key, r));
		return result;
	}

	private Optional<LatLng> fromGoogle(String city, String country) {
		if (!google.isConfigured()) {
			return Optional.empty();
		}
		try {
			return google.searchText(city.trim() + ", " + country.trim())
					.map(GooglePlace::location)
					.map(l -> new LatLng(l.latitude(), l.longitude()));
		}
		catch (RestClientException e) {
			log.warn("Google could not locate {}, {}: {}", city, country, e.getMessage());
			return Optional.empty();
		}
	}

	private Optional<LatLng> fromOpenMeteo(String city, String country) {
		try {
			return openMeteo.findCity(city, country).map((OpenMeteo.Place p) -> new LatLng(p.latitude(), p.longitude()));
		}
		catch (RestClientException e) {
			log.warn("Open-Meteo could not locate {}, {}: {}", city, country, e.getMessage());
			return Optional.empty();
		}
	}
}
