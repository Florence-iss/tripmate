package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

import org.springframework.stereotype.Component;

import com.tripmate.tripmate_backend.model.PriceList;
import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Food;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;

/**
 * Checks an AI draft against the request and basic sanity rules, then builds the TripPlan.
 * Claude's price list must fall within sensible ranges; every cost, total and SGD amount is
 * then worked out here (DailyCostCalculator), never taken from the AI.
 */
@Component
public class PlanDraftValidator {

	static final int MAX_STOPS_PER_DAY = 6;

	private final DailyCostCalculator costs;

	public PlanDraftValidator(DailyCostCalculator costs) {
		this.costs = costs;
	}

	public TripPlan toTripPlan(PlanRequest request, AiPlanDraft draft) {
		return toTripPlan(request, draft, null);
	}

	/** stay: where the traveller starts and ends each day (null if not given). */
	public TripPlan toTripPlan(PlanRequest request, AiPlanDraft draft, Stay stay) {
		List<String> problems = new ArrayList<>();
		if (draft == null) {
			throw new InvalidPlanException(List.of("no plan returned"));
		}

		String currency = checkCurrency(draft.localCurrency(), problems);
		BigDecimal rate = BigDecimal.valueOf(draft.approxRateToSgd());
		if (rate.signum() <= 0) {
			problems.add("approxRateToSgd must be greater than 0");
		}

		LocalMoney pricing = LocalMoney.of(currency, rate.signum() > 0 ? rate : BigDecimal.ONE);
		PriceList prices = checkPrices(draft.prices(), pricing, problems);

		int expectedDays = (int) ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		List<AiPlanDraft.Day> draftDays = orEmpty(draft.days());
		if (draftDays.size() != expectedDays) {
			problems.add("expected " + expectedDays + " days but got " + draftDays.size());
		}

		List<Day> days = new ArrayList<>();
		for (int i = 0; i < draftDays.size(); i++) {
			days.add(checkDay(draftDays.get(i), i + 1, request.startDate().plusDays(i), request, pricing, prices,
					stay, problems));
		}

		List<String> thingsToBring = nonBlank(draft.thingsToBring());
		List<Food> food = orEmpty(draft.mustTryFood()).stream()
				.filter(f -> f != null && !isBlank(f.name()))
				.map(f -> new Food(f.name().trim(), f.description() == null ? "" : f.description().trim()))
				.toList();

		if (!problems.isEmpty()) {
			throw new InvalidPlanException(problems);
		}
		List<CarRental> cars = List.of(
				new CarRental("With driver", pricing.money(prices.carWithDriverPerDay())),
				new CarRental("Self-drive", pricing.money(prices.selfDrivePerDay())));
		return new TripPlan(request.country(), request.city(), request.startDate(), request.endDate(),
				request.travelersOrDefault(), request.styleOrDefault(), request.transportOrDefault(), stay,
				currency, thingsToBring, food, cars, days).withPrices(prices);
	}

	private Day checkDay(AiPlanDraft.Day d, int expectedNumber, LocalDate expectedDate, PlanRequest request,
			LocalMoney pricing, PriceList prices, Stay stay, List<String> problems) {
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

		List<AiPlanDraft.Stop> draftStops = orEmpty(d.stops());
		if (draftStops.isEmpty() || draftStops.size() > MAX_STOPS_PER_DAY) {
			problems.add(where + " must have 1–" + MAX_STOPS_PER_DAY + " stops but has " + draftStops.size());
		}

		List<Stop> stops = new ArrayList<>();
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
			Money fee = pricing.money(stop.entryFeeLocal());
			stops.add(new Stop(s + 1, stop.name().trim(), arriveAt,
					stop.openingHours() == null ? "" : stop.openingHours().trim(), fee, nonBlank(stop.limits()),
					stop.latitude(), stop.longitude(), stop.photoPlaceId(), stop.photoCredit()));
		}

		if (problems.isEmpty()) {
			stops = DayOrder.farthestFirst(stops, stay); // farthest from the hotel first, ending near it
		}
		Budget budget = prices == null ? null : costs.dayBudget(stops, prices, request, pricing, stay);
		Weather weather = new Weather(d.weatherSummary() == null ? "" : d.weatherSummary().trim(),
				d.minTempC(), d.maxTempC());
		return new Day(expectedNumber, expectedDate, weather, stops, budget);
	}

	/** Turns Claude's price list into local amounts, rejecting prices far outside sensible SGD ranges. */
	private static PriceList checkPrices(AiPlanDraft.Prices p, LocalMoney pricing, List<String> problems) {
		if (p == null) {
			problems.add("price list is missing");
			return null;
		}
		int before = problems.size();
		PriceList.Meals budget = meals("budget", p.budgetMeals(), 0.5, 60, pricing, problems);
		PriceList.Meals midrange = meals("midrange", p.midrangeMeals(), 1, 150, pricing, problems);
		PriceList.Meals comfort = meals("comfort", p.comfortMeals(), 2, 400, pricing, problems);
		PriceList list = new PriceList(budget, midrange, comfort,
				price("transitFarePerRide", p.transitFarePerRide(), 0.1, 30, pricing, problems),
				price("taxiBaseFare", p.taxiBaseFare(), 0, 50, pricing, problems),
				price("taxiPerKm", p.taxiPerKm(), 0.05, 15, pricing, problems),
				price("carWithDriverPerDay", p.carWithDriverPerDay(), 10, 1500, pricing, problems),
				price("selfDrivePerDay", p.selfDrivePerDay(), 5, 800, pricing, problems),
				price("fuelPerKm", p.fuelPerKm(), 0.01, 3, pricing, problems));
		return problems.size() == before ? list : null;
	}

	private static PriceList.Meals meals(String style, AiPlanDraft.Meals m, double minSgd, double maxSgd,
			LocalMoney pricing, List<String> problems) {
		if (m == null) {
			problems.add("price list: " + style + " meals are missing");
			return null;
		}
		return new PriceList.Meals(price(style + " breakfast", m.breakfast(), minSgd, maxSgd, pricing, problems),
				price(style + " lunch", m.lunch(), minSgd, maxSgd, pricing, problems),
				price(style + " dinner", m.dinner(), minSgd, maxSgd, pricing, problems));
	}

	/** A local price, if its SGD value is between minSgd and maxSgd. */
	private static BigDecimal price(String name, double local, double minSgd, double maxSgd, LocalMoney pricing,
			List<String> problems) {
		BigDecimal sgd = pricing.money(local).sgd();
		if (sgd.compareTo(BigDecimal.valueOf(minSgd)) < 0 || sgd.compareTo(BigDecimal.valueOf(maxSgd)) > 0) {
			problems.add("price list: " + name + " of " + local + " (S$" + sgd + ") is outside S$" + minSgd + "–"
					+ maxSgd);
		}
		return pricing.round(local);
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
