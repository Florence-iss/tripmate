package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;

import com.tripmate.tripmate_backend.model.TravelStyle;

/** Local unit prices (already rounded) that DailyCostCalculator works from. */
record PriceList(
		Meals budgetMeals,
		Meals midrangeMeals,
		Meals comfortMeals,
		BigDecimal transitFarePerRide,
		BigDecimal taxiBaseFare,
		BigDecimal taxiPerKm,
		BigDecimal carWithDriverPerDay,
		BigDecimal selfDrivePerDay,
		BigDecimal fuelPerKm) {

	record Meals(BigDecimal breakfast, BigDecimal lunch, BigDecimal dinner) {

		BigDecimal perDay() {
			return breakfast.add(lunch).add(dinner);
		}
	}

	Meals meals(TravelStyle style) {
		return switch (style) {
			case BUDGET -> budgetMeals;
			case MIDRANGE -> midrangeMeals;
			case COMFORT -> comfortMeals;
		};
	}
}
