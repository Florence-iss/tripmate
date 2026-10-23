package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

import com.tripmate.tripmate_backend.model.TripPlan.Money;

/**
 * How amounts in one currency are rounded and turned into SGD.
 * Uses the currency's usual decimals (JPY 0, THB 2), and whole units for small-value
 * currencies where one unit is worth under 1 SGD cent (e.g. MMK, VND, IDR).
 */
record LocalMoney(int digits, BigDecimal rateToSgd) {

	private static final BigDecimal ONE_CENT = new BigDecimal("0.01");

	static LocalMoney of(String currency, BigDecimal rateToSgd) {
		int digits = 2;
		try {
			int usual = Currency.getInstance(currency).getDefaultFractionDigits();
			if (usual >= 0) {
				digits = usual;
			}
		}
		catch (IllegalArgumentException | NullPointerException e) {
			// unknown currency: keep 2 decimals (the validator reports it)
		}
		if (rateToSgd.signum() > 0 && rateToSgd.compareTo(ONE_CENT) < 0) {
			digits = 0;
		}
		return new LocalMoney(digits, rateToSgd);
	}

	BigDecimal round(BigDecimal local) {
		return local.setScale(digits, RoundingMode.HALF_UP);
	}

	BigDecimal round(double local) {
		return round(BigDecimal.valueOf(local));
	}

	/** A local amount (rounded) with its SGD value. */
	Money money(BigDecimal local) {
		BigDecimal rounded = round(local);
		return new Money(rounded, rounded.multiply(rateToSgd).setScale(2, RoundingMode.HALF_UP));
	}

	Money money(double local) {
		return money(BigDecimal.valueOf(local));
	}

	/** The local amount worth this many SGD. */
	Money fromSgd(BigDecimal sgd) {
		return money(sgd.divide(rateToSgd, digits, RoundingMode.HALF_UP));
	}
}
