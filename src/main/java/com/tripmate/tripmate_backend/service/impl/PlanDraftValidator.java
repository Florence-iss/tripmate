package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

import org.springframework.stereotype.Component;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Food;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;

/**
 * Checks an AI draft against the request and basic sanity rules, then builds the TripPlan.
 * All totals and SGD amounts are worked out here, never taken from the AI.
 * (Checking places against Google Places comes in week 5.)
 */
@Component
public class PlanDraftValidator {

	static final int MAX_STOPS_PER_DAY = 6;

	public TripPlan toTripPlan(PlanRequest request, AiPlanDraft draft) {
		List<String> problems = new ArrayList<>();
		if (draft == null) {
			throw new InvalidPlanException(List.of("no plan returned"));
		}

		String currency = checkCurrency(draft.localCurrency(), problems);
		BigDecimal rate = BigDecimal.valueOf(draft.approxRateToSgd());
		if (rate.signum() <= 0) {
			problems.add("approxRateToSgd must be greater than 0");
		}

		int expectedDays = (int) ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		List<AiPlanDraft.Day> draftDays = orEmpty(draft.days());
		if (draftDays.size() != expectedDays) {
			problems.add("expected " + expectedDays + " days but got " + draftDays.size());
		}

		List<Day> days = new ArrayList<>();
		for (int i = 0; i < draftDays.size(); i++) {
			days.add(checkDay(draftDays.get(i), i + 1, request.startDate().plusDays(i), rate, problems));
		}

		List<String> thingsToBring = nonBlank(draft.thingsToBring());
		List<Food> food = orEmpty(draft.mustTryFood()).stream()
				.filter(f -> f != null && !isBlank(f.name()))
				.map(f -> new Food(f.name().trim(), f.description() == null ? "" : f.description().trim()))
				.toList();
		List<CarRental> cars = new ArrayList<>();
		for (AiPlanDraft.CarRental car : orEmpty(draft.carRental())) {
			if (car == null || isBlank(car.type())) {
				continue;
			}
			if (car.pricePerDayLocal() < 0) {
				problems.add("car rental '" + car.type() + "' has a negative price");
				continue;
			}
			cars.add(new CarRental(car.type().trim(), money(car.pricePerDayLocal(), rate)));
		}

		if (!problems.isEmpty()) {
			throw new InvalidPlanException(problems);
		}
		return new TripPlan(request.country(), request.city(), request.startDate(), request.endDate(),
				currency, thingsToBring, food, cars, days);
	}

	private Day checkDay(AiPlanDraft.Day d, int expectedNumber, LocalDate expectedDate, BigDecimal rate,
			List<String> problems) {
		String where = "day " + expectedNumber;
		if (d == null) {
			problems.add(where + " is missing");
			return null;
		}
		if (d.dayNumber() != expectedNumber) {
			problems.add(where + " has dayNumber " + d.dayNumber());
		}
		if (!expectedDate.toString().equals(d.date())) {
			problems.add(where + " should be " + expectedDate + " but is " + d.date());
		}
		if (d.minTempC() > d.maxTempC() || d.minTempC() < -60 || d.maxTempC() > 60) {
			problems.add(where + " has impossible temperatures " + d.minTempC() + "–" + d.maxTempC() + "°C");
		}
		if (d.foodLocal() < 0 || d.transportLocal() < 0) {
			problems.add(where + " has a negative food or transport cost");
		}

		List<AiPlanDraft.Stop> draftStops = orEmpty(d.stops());
		if (draftStops.isEmpty() || draftStops.size() > MAX_STOPS_PER_DAY) {
			problems.add(where + " must have 1–" + MAX_STOPS_PER_DAY + " stops but has " + draftStops.size());
		}

		List<Stop> stops = new ArrayList<>();
		BigDecimal entryTotal = BigDecimal.ZERO;
		LocalTime previous = null;
		for (int s = 0; s < draftStops.size(); s++) {
			AiPlanDraft.Stop stop = draftStops.get(s);
			String stopWhere = where + " stop " + (s + 1);
			if (stop == null || isBlank(stop.name())) {
				problems.add(stopWhere + " has no name");
				continue;
			}
			LocalTime arriveAt = parseTime(stop.arriveAt());
			if (arriveAt == null) {
				problems.add(stopWhere + " has an invalid time '" + stop.arriveAt() + "'");
			}
			else if (previous != null && !arriveAt.isAfter(previous)) {
				problems.add(stopWhere + " (" + arriveAt + ") is not after the previous stop (" + previous + ")");
			}
			if (arriveAt != null) {
				previous = arriveAt;
			}
			if (stop.entryFeeLocal() < 0) {
				problems.add(stopWhere + " has a negative entry fee");
			}
			Money fee = money(stop.entryFeeLocal(), rate);
			entryTotal = entryTotal.add(fee.local());
			stops.add(new Stop(s + 1, stop.name().trim(), arriveAt,
					stop.openingHours() == null ? "" : stop.openingHours().trim(), fee, nonBlank(stop.limits())));
		}

		BigDecimal food = local(d.foodLocal());
		BigDecimal transport = local(d.transportLocal());
		Budget budget = new Budget(money(entryTotal, rate), money(food, rate), money(transport, rate),
				money(entryTotal.add(food).add(transport), rate));
		Weather weather = new Weather(d.weatherSummary() == null ? "" : d.weatherSummary().trim(),
				d.minTempC(), d.maxTempC());
		return new Day(expectedNumber, expectedDate, weather, stops, budget);
	}

	private static String checkCurrency(String code, List<String> problems) {
		try {
			return Currency.getInstance(code == null ? "" : code.trim().toUpperCase()).getCurrencyCode();
		}
		catch (IllegalArgumentException e) {
			problems.add("unknown currency '" + code + "'");
			return code;
		}
	}

	private static LocalTime parseTime(String value) {
		try {
			return value == null ? null : LocalTime.parse(value.trim());
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}

	private static Money money(double local, BigDecimal rate) {
		return money(local(local), rate);
	}

	private static Money money(BigDecimal local, BigDecimal rate) {
		return new Money(local, local.multiply(rate).setScale(2, RoundingMode.HALF_UP));
	}

	private static BigDecimal local(double amount) {
		return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
	}

	private static List<String> nonBlank(List<String> values) {
		return orEmpty(values).stream().filter(v -> !isBlank(v)).map(String::trim).toList();
	}

	private static <T> List<T> orEmpty(List<T> list) {
		return list == null ? List.of() : list;
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}
}
