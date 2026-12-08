package com.tripmate.tripmate_backend.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * The day-by-day plan returned to the phone app. notice, when set, tells the traveller something about how
 * the plan was made, e.g. that it is a free sample because today's AI plans are used up.
 */
public record TripPlan(
		String country,
		String city,
		LocalDate startDate,
		LocalDate endDate,
		int travelers,
		TravelStyle style,
		TransportMode transport,
		Stay stay,
		String localCurrency,
		List<String> thingsToBring,
		List<Food> mustTryFood,
		List<CarRental> carRental,
		List<Day> days,
		String notice) {

	public TripPlan(String country, String city, LocalDate startDate, LocalDate endDate, int travelers,
			TravelStyle style, TransportMode transport, Stay stay, String localCurrency, List<String> thingsToBring,
			List<Food> mustTryFood, List<CarRental> carRental, List<Day> days) {
		this(country, city, startDate, endDate, travelers, style, transport, stay, localCurrency, thingsToBring,
				mustTryFood, carRental, days, null);
	}

	public TripPlan withNotice(String newNotice) {
		return new TripPlan(country, city, startDate, endDate, travelers, style, transport, stay, localCurrency,
				thingsToBring, mustTryFood, carRental, days, newNotice);
	}

	public record Day(
			int dayNumber,
			LocalDate date,
			Weather weather,
			List<Stop> stops,
			Budget budget) {
	}

	/**
	 * latitude/longitude and the photo come from Google Places; null when unknown (e.g. sample plan).
	 * photoPlaceId is the Google place whose photo GET /photos/{photoPlaceId} gives (null = no photo); photoCredit
	 * names the photographer and must be shown with the photo.
	 */
	public record Stop(
			int order,
			String name,
			LocalTime arriveAt,
			String openingHours,
			Money entryFee,
			List<String> limits,
			Double latitude,
			Double longitude,
			String photoPlaceId,
			String photoCredit) {

		public Stop(int order, String name, LocalTime arriveAt, String openingHours, Money entryFee,
				List<String> limits) {
			this(order, name, arriveAt, openingHours, entryFee, limits, null, null, null, null);
		}

		public Stop(int order, String name, LocalTime arriveAt, String openingHours, Money entryFee,
				List<String> limits, Double latitude, Double longitude) {
			this(order, name, arriveAt, openingHours, entryFee, limits, latitude, longitude, null, null);
		}
	}

	public record Weather(String summary, int minTempC, int maxTempC) {
	}

	/**
	 * Where the traveller starts and ends each day. requested is what they typed; name and location come
	 * from Google when found. If not found, hotel trips are not counted in transport.
	 */
	public record Stay(String requested, boolean found, String name, Double latitude, Double longitude) {

		public boolean hasLocation() {
			return found && latitude != null && longitude != null;
		}
	}

	public record Food(String name, String description) {
	}

	/** Price per car per day. */
	public record CarRental(String type, Money pricePerDay) {
	}

	/**
	 * The whole group's cost for one day, worked out by the backend.
	 * transportNote explains it, e.g. "3 taxi rides, about 9 km".
	 */
	public record Budget(Money entry, Money food, Money transport, Money total, String transportNote) {
	}

	/** An amount in local money plus the same amount in SGD. */
	public record Money(BigDecimal local, BigDecimal sgd) {
	}
}
