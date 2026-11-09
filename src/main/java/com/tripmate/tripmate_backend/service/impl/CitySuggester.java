package com.tripmate.tripmate_backend.service.impl;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.CitySuggestion;
import com.tripmate.tripmate_backend.model.OpenMeteo;

/**
 * Suggests cities while the user types, biggest first, so a half-typed or misspelt name can be picked from a list.
 * Uses Open-Meteo (free, no key). Answers are remembered, because many people type the same first letters.
 * Suggestions are optional: if Open-Meteo can't be reached, the list is just empty.
 */
@Component
public class CitySuggester {

	static final int MAX_SUGGESTIONS = 5;
	private static final int MIN_LETTERS = 2;
	private static final int MAX_LETTERS = 60;
	private static final int CACHE_SIZE = 2000;

	private static final Logger log = LoggerFactory.getLogger(CitySuggester.class);

	private final OpenMeteoClient openMeteo;

	/** Most recently used answers, oldest dropped first. */
	private final Map<String, List<CitySuggestion>> cache = new LinkedHashMap<>(256, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, List<CitySuggestion>> eldest) {
			return size() > CACHE_SIZE;
		}
	};

	public CitySuggester(OpenMeteoClient openMeteo) {
		this.openMeteo = openMeteo;
	}

	public List<CitySuggestion> suggest(String typed) {
		String text = typed == null ? "" : typed.strip().replaceAll("\\s+", " ");
		if (text.length() < MIN_LETTERS || text.length() > MAX_LETTERS) {
			return List.of();
		}
		String key = text.toLowerCase(Locale.ROOT);
		synchronized (cache) {
			List<CitySuggestion> known = cache.get(key);
			if (known != null) {
				return known;
			}
		}
		List<OpenMeteo.Match> matches;
		try {
			matches = openMeteo.search(text);
		} catch (RestClientException e) {
			log.warn("City suggestions unavailable for '{}': {}", text, e.getMessage());
			return List.of(); // not remembered, so the next try asks again
		}
		List<CitySuggestion> suggestions = best(matches, text);
		synchronized (cache) {
			cache.put(key, suggestions);
		}
		return suggestions;
	}

	/**
	 * Cities, towns and villages only (not airports, rivers or regions), no repeats. Names that start with the
	 * typed text come first (Open-Meteo also matches other-language names, e.g. "Yang" finds Taiyuan), then
	 * the biggest.
	 */
	static List<CitySuggestion> best(List<OpenMeteo.Match> matches, String typed) {
		String start = typed.toLowerCase(Locale.ROOT);
		Set<String> seen = new LinkedHashSet<>();
		return matches.stream()
				.filter(m -> m.name() != null && m.country() != null)
				.filter(m -> m.featureCode() != null && m.featureCode().startsWith("PPL"))
				.sorted(Comparator.comparing((OpenMeteo.Match m) -> !m.name().toLowerCase(Locale.ROOT).startsWith(start))
						.thenComparing(Comparator.comparingLong(
								(OpenMeteo.Match m) -> m.population() == null ? 0 : m.population()).reversed()))
				.filter(m -> seen.add((m.name() + "|" + m.country()).toLowerCase(Locale.ROOT)))
				.limit(MAX_SUGGESTIONS)
				.map(m -> new CitySuggestion(m.name(), m.country(), m.admin1()))
				.toList();
	}
}
