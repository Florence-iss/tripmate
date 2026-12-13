package com.tripmate.tripmate_backend.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Today's exchange rates for the money converter. Each rate is how many units of the currency 1 SGD buys
 * (e.g. JPY 113.2); the app does the maths, so typing an amount needs no further calls.
 */
public record MoneyRates(Instant updatedAt, String source, String sourceUrl, List<Currency> currencies) {

	/** A currency, its English name and the countries that use it (so "Japan" finds the yen). */
	public record Currency(String code, String name, List<String> countries, BigDecimal perSgd) {
	}
}
