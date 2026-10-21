package com.tripmate.tripmate_backend.service.impl;

import java.util.Currency;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Finds a country's currency from its English name, e.g. "Myanmar" → MMK, "Japan" → JPY. */
final class CountryCurrency {

	/** Everyday names that differ from Java's official country names. */
	private static final Map<String, String> ALIASES = Map.of(
			"usa", "US", "us", "US", "america", "US",
			"uk", "GB", "england", "GB", "scotland", "GB",
			"korea", "KR", "burma", "MM", "uae", "AE", "holland", "NL");

	private static final Map<String, String> BY_NAME = new HashMap<>();

	static {
		for (String code : Locale.getISOCountries()) {
			String name = Locale.of("", code).getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT);
			BY_NAME.put(name, code);
			int bracket = name.indexOf(" (");
			if (bracket > 0) {
				BY_NAME.putIfAbsent(name.substring(0, bracket), code); // "myanmar (burma)" → "myanmar"
			}
		}
	}

	static Optional<String> forCountry(String country) {
		if (country == null) {
			return Optional.empty();
		}
		String key = country.trim().toLowerCase(Locale.ROOT);
		String code = ALIASES.getOrDefault(key, BY_NAME.get(key));
		if (code == null) {
			return Optional.empty();
		}
		try {
			Currency currency = Currency.getInstance(Locale.of("", code));
			return Optional.ofNullable(currency).map(Currency::getCurrencyCode);
		}
		catch (IllegalArgumentException e) {
			return Optional.empty(); // e.g. Antarctica has no currency
		}
	}

	private CountryCurrency() {
	}
}
