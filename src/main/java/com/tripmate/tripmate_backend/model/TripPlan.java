package com.tripmate.tripmate_backend.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** The day-by-day plan returned to the phone app. */
public record TripPlan(
		String country,
		String city,
		LocalDate startDate,
		LocalDate endDate,
		String localCurrency,
		List<String> thingsToBring,
		List<Food> mustTryFood,
		List<CarRental> carRental,
		List<Day> days) {

	public record Day(
			int dayNumber,
			LocalDate date,
			Weather weather,
			List<Stop> stops,
			Budget budget) {
	}

	public record Stop(
			int order,
			String name,
			LocalTime arriveAt,
			String openingHours,
			Money entryFee,
			List<String> limits) {
	}

	public record Weather(String summary, int minTempC, int maxTempC) {
	}

	public record Food(String name, String description) {
	}

	public record CarRental(String type, Money pricePerDay) {
	}

	public record Budget(Money entry, Money food, Money transport, Money total) {
	}

	/** An amount in local money plus the same amount in SGD. */
	public record Money(BigDecimal local, BigDecimal sgd) {
	}
}
