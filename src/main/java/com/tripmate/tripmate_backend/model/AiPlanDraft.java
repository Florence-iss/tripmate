package com.tripmate.tripmate_backend.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * The plan exactly as Claude returns it (structured output). Never sent to the phone directly:
 * PlanDraftValidator checks it and turns it into a TripPlan.
 */
public record AiPlanDraft(
		@JsonPropertyDescription("ISO 4217 code of the local currency, e.g. JPY, THB, EUR") String localCurrency,
		@JsonPropertyDescription("Approximate value of 1 unit of local currency in Singapore dollars") double approxRateToSgd,
		@JsonPropertyDescription("Practical items to pack for this trip") List<String> thingsToBring,
		@JsonPropertyDescription("Local dishes worth trying in this city") List<Food> mustTryFood,
		@JsonPropertyDescription("Car rental options: one 'With driver' and one 'Self-drive'") List<CarRental> carRental,
		@JsonPropertyDescription("One entry per trip day, in date order") List<Day> days) {

	public record Day(
			@JsonPropertyDescription("1 for the first day") int dayNumber,
			@JsonPropertyDescription("Date as YYYY-MM-DD") String date,
			@JsonPropertyDescription("Typical weather for this place and time of year, e.g. 'Usually sunny'") String weatherSummary,
			@JsonPropertyDescription("Typical low in °C") int minTempC,
			@JsonPropertyDescription("Typical high in °C") int maxTempC,
			@JsonPropertyDescription("Places to visit, in visiting order") List<Stop> stops,
			@JsonPropertyDescription("Estimated food cost per person for the day, in local currency") double foodLocal,
			@JsonPropertyDescription("Estimated local transport cost per person for the day, in local currency") double transportLocal) {
	}

	public record Stop(
			@JsonPropertyDescription("Real, existing place name") String name,
			@JsonPropertyDescription("Suggested arrival time, 24-hour HH:mm") String arriveAt,
			@JsonPropertyDescription("Opening hours on this date, e.g. '08:30–17:00'") String openingHours,
			@JsonPropertyDescription("Adult entry fee in local currency; 0 if free") double entryFeeLocal,
			@JsonPropertyDescription("Limits a visitor must know: closed days, dress code, last entry, bookings") List<String> limits) {
	}

	public record Food(String name, String description) {
	}

	public record CarRental(
			@JsonPropertyDescription("'With driver' or 'Self-drive'") String type,
			@JsonPropertyDescription("Typical price per day in local currency") double pricePerDayLocal) {
	}
}
