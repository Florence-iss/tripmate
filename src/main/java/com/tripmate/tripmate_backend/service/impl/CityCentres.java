package com.tripmate.tripmate_backend.service.impl;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.OpenMeteo;

/**
 * Where a city is, found free with Open-Meteo, for searches that must stay near the trip's city (hotel hints,
 * food from home). Only a city in the given country counts. Answers (also "not found") are remembered.
 */
@Component
public class CityCentres {

	private static final int CACHE_SIZE = 2000;
	private static final Logger log = LoggerFactory.getLogger(CityCentres.class);

	private final OpenMeteoClient openMeteo;

	/** City → its centre, or empty if Open-Meteo doesn't know it. Oldest dropped first. */
	private final Map<String, Optional<OpenMeteo.Place>> cities = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Optional<OpenMeteo.Place>> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	public CityCentres(OpenMeteoClient openMeteo) {
		this.openMeteo = openMeteo;
	}

	public Optional<OpenMeteo.Place> centreOf(String city, String country) {
		String key = (city.strip() + "|" + country.strip()).toLowerCase(Locale.ROOT);
		synchronized (cities) {
			Optional<OpenMeteo.Place> known = cities.get(key);
			if (known != null) {
				return known;
			}
		}
		try {
			Optional<OpenMeteo.Place> place = openMeteo.findCity(city.strip(), country.strip())
					.filter(p -> country.strip().equalsIgnoreCase(p.country())); // another country's city would mislead
			synchronized (cities) {
				cities.put(key, place);
			}
			return place;
		}
		catch (RestClientException e) {
			log.warn("Open-Meteo could not locate {}, {}: {}", city, country, e.getMessage());
			return Optional.empty(); // not remembered: try again next time
		}
	}
}
