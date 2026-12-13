package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.tripmate.tripmate_backend.model.MoneyRates;

/** The money converter's rates: the same free, cached rates plans use, with currency and country names added. */
@Component
public class CurrencyRates {

	static final String SOURCE = "Rates by ExchangeRate-API";
	static final String SOURCE_URL = "https://www.exchangerate-api.com";

	private final ExchangeRateClient rates;

	public CurrencyRates(ExchangeRateClient rates) {
		this.rates = rates;
	}

	/** Every currency with a usable rate, sorted by name; empty if the rate service can't be reached. */
	public Optional<MoneyRates> today() {
		return rates.latest().map(snapshot -> new MoneyRates(snapshot.updatedAt(), SOURCE, SOURCE_URL,
				snapshot.perSgd().entrySet().stream()
						.filter(e -> e.getValue() != null && e.getValue().signum() > 0)
						.map(e -> currency(e.getKey(), e.getValue()))
						.sorted(Comparator.comparing(MoneyRates.Currency::name, String.CASE_INSENSITIVE_ORDER))
						.toList()));
	}

	private static MoneyRates.Currency currency(String code, BigDecimal perSgd) {
		return new MoneyRates.Currency(code, nameOf(code), CountryCurrency.countriesUsing(code), perSgd);
	}

	/** English name, e.g. "Japanese Yen"; the code itself if Java doesn't know it. */
	static String nameOf(String code) {
		try {
			return Currency.getInstance(code).getDisplayName(Locale.ENGLISH);
		}
		catch (IllegalArgumentException e) {
			return code;
		}
	}
}
