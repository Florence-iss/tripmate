package com.tripmate.tripmate_backend.model;

import java.math.BigDecimal;

/**
 * Local unit prices (already rounded) that DailyCostCalculator works from. Sent with the plan (and saved with it),
 * so a day's cost can be worked out again when the traveller adds or removes a stop.
 */
public record PriceList(
		Meals budgetMeals,
		Meals midrangeMeals,
		Meals comfortMeals,
		BigDecimal transitFarePerRide,
		BigDecimal taxiBaseFare,
		BigDecimal taxiPerKm,
		BigDecimal carWithDriverPerDay,
		BigDecimal selfDrivePerDay,
		BigDecimal fuelPerKm) {

	public record Meals(BigDecimal breakfast, BigDecimal lunch, BigDecimal dinner) {

		public BigDecimal perDay() {
			return breakfast.add(lunch).add(dinner);
		}
	}

	public Meals meals(TravelStyle style) {
		return switch (style) {
			case BUDGET -> budgetMeals;
			case MIDRANGE -> midrangeMeals;
			case COMFORT -> comfortMeals;
		};
	}
}
