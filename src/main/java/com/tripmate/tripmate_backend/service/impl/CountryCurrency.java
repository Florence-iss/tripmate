package com.tripmate.tripmate_backend.service.impl;

import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Finds a country's currency from its English name, e.g. "Myanmar" → MMK, "Japan" → JPY. */
final class CountryCurrency {

	/** Everyday names that differ from Java's official country names. */
	private static final Map<String, String> ALIASES = Map.of(
			"usa", "US", "us", "US", "america", "US",
			"uk", "GB", "england", "GB", "scotland", "GB",
			"korea", "KR", "burma", "MM", "uae", "AE", "holland", "NL");

	private static final Map<String, String> BY_NAME = new HashMap<>();

	/** Currency code → the countries that use it, in English, e.g. "EUR" → [Austria, Belgium, …]. */
	private static final Map<String, List<String>> COUNTRIES_BY_CURRENCY;

	static {
		for (String code : Locale.getISOCountries()) {
			String name = Locale.of("", code).getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT);
			BY_NAME.put(name, code);
			int bracket = name.indexOf(" (");
			if (bracket > 0) {
				BY_NAME.putIfAbsent(name.substring(0, bracket), code); // "myanmar (burma)" → "myanmar"
			}
		}
		Map<String, List<String>> byCurrency = new TreeMap<>();
		for (String code : Locale.getISOCountries()) {
			currencyOf(code).ifPresent(currency -> byCurrency.computeIfAbsent(currency, c -> new ArrayList<>())
					.add(Locale.of("", code).getDisplayCountry(Locale.ENGLISH)));
		}
		byCurrency.values().forEach(names -> names.sort(String.CASE_INSENSITIVE_ORDER));
		Map<String, List<String>> frozen = new HashMap<>();
		byCurrency.forEach((currency, names) -> frozen.put(currency, List.copyOf(names)));
		COUNTRIES_BY_CURRENCY = Map.copyOf(frozen);
	}

	/** The countries that use a currency (empty if none or unknown). */
	static List<String> countriesUsing(String currency) {
		return COUNTRIES_BY_CURRENCY.getOrDefault(currency, List.of());
	}

	static Optional<String> forCountry(String country) {
		if (country == null) {
			return Optional.empty();
		}
		String key = country.trim().toLowerCase(Locale.ROOT);
		String code = ALIASES.getOrDefault(key, BY_NAME.get(key));
		return code == null ? Optional.empty() : currencyOf(code);
	}

	private static Optional<String> currencyOf(String countryCode) {
		try {
			Currency currency = Currency.getInstance(Locale.of("", countryCode));
			return Optional.ofNullable(currency).map(Currency::getCurrencyCode);
		}
		catch (IllegalArgumentException e) {
			return Optional.empty(); // e.g. Antarctica has no currency
		}
	}

	private CountryCurrency() {
	}
}
