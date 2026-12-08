package com.tripmate.tripmate_backend.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * The plan exactly as Claude returns it (structured output). Never sent to the phone directly:
 * PlanDraftValidator checks it and turns it into a TripPlan. Claude gives places and a local
 * price list; the backend works out every cost from them.
 */
public record AiPlanDraft(
		@JsonPropertyDescription("ISO 4217 code of the local currency, e.g. JPY, THB, EUR") String localCurrency,
		@JsonPropertyDescription("Approximate value of 1 unit of local currency in Singapore dollars") double approxRateToSgd,
		@JsonPropertyDescription("Practical items to pack for this trip") List<String> thingsToBring,
		@JsonPropertyDescription("Local dishes worth trying in this city") List<Food> mustTryFood,
		@JsonPropertyDescription("Typical local prices, used by the backend to work out daily costs") Prices prices,
		@JsonPropertyDescription("One entry per trip day, in date order") List<Day> days) {

	public record Day(
			@JsonPropertyDescription("1 for the first day") int dayNumber,
			@JsonPropertyDescription("Date as YYYY-MM-DD") String date,
			@JsonPropertyDescription("Typical weather for this place and time of year, e.g. 'Usually sunny'") String weatherSummary,
			@JsonPropertyDescription("Typical low in °C") int minTempC,
			@JsonPropertyDescription("Typical high in °C") int maxTempC,
			@JsonPropertyDescription("Places to visit, in visiting order") List<Stop> stops) {
	}

	/** latitude, longitude and the photo are filled in from Google Places, never by the AI (left out of the schema). */
	public record Stop(
			@JsonPropertyDescription("Real, existing place name") String name,
			@JsonPropertyDescription("Suggested arrival time, 24-hour HH:mm") String arriveAt,
			@JsonPropertyDescription("Opening hours on this date, e.g. '08:30–17:00'") String openingHours,
			@JsonPropertyDescription("Adult entry fee in local currency; 0 if free") double entryFeeLocal,
			@JsonPropertyDescription("Limits a visitor must know: closed days, dress code, last entry, bookings") List<String> limits,
			@JsonIgnore Double latitude,
			@JsonIgnore Double longitude,
			@JsonIgnore String photoPlaceId,
			@JsonIgnore String photoCredit) {

		public Stop(String name, String arriveAt, String openingHours, double entryFeeLocal, List<String> limits) {
			this(name, arriveAt, openingHours, entryFeeLocal, limits, null, null, null, null);
		}
	}

	public record Food(String name, String description) {
	}

	/** All amounts in local currency. */
	public record Prices(
			@JsonPropertyDescription("Street food and simple eateries, per person") Meals budgetMeals,
			@JsonPropertyDescription("Casual sit-down restaurants, per person") Meals midrangeMeals,
			@JsonPropertyDescription("Good restaurants, per person") Meals comfortMeals,
			@JsonPropertyDescription("One public transport ride (bus or metro) in the city, per person") double transitFarePerRide,
			@JsonPropertyDescription("Taxi flag-down (starting) fare") double taxiBaseFare,
			@JsonPropertyDescription("Taxi price per km") double taxiPerKm,
			@JsonPropertyDescription("Hiring a car with driver for a full day") double carWithDriverPerDay,
			@JsonPropertyDescription("Renting a self-drive car for a day") double selfDrivePerDay,
			@JsonPropertyDescription("Fuel cost per km for a normal car") double fuelPerKm) {
	}

	public record Meals(double breakfast, double lunch, double dinner) {
	}
}
