package com.tripmate.tripmate_backend.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The day-by-day plan returned to the phone app. notice, when set, tells the traveller something about how
 * the plan was made, e.g. that it is a free sample because today's AI plans are used up.
 * tripCost is worked out from the days whenever the plan is sent, so it is never stored or read back.
 * prices are the local unit prices the day budgets were worked out from, kept so a day can be worked out again
 * when the traveller adds or removes a stop; null in plans made before they were kept.
 */
@JsonIgnoreProperties(value = "tripCost", allowGetters = true)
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
		String notice,
		PriceList prices) {

	public TripPlan(String country, String city, LocalDate startDate, LocalDate endDate, int travelers,
			TravelStyle style, TransportMode transport, Stay stay, String localCurrency, List<String> thingsToBring,
			List<Food> mustTryFood, List<CarRental> carRental, List<Day> days) {
		this(country, city, startDate, endDate, travelers, style, transport, stay, localCurrency, thingsToBring,
				mustTryFood, carRental, days, null, null);
	}

	public TripPlan withNotice(String newNotice) {
		return new TripPlan(country, city, startDate, endDate, travelers, style, transport, stay, localCurrency,
				thingsToBring, mustTryFood, carRental, days, newNotice, prices);
	}

	public TripPlan withPrices(PriceList newPrices) {
		return new TripPlan(country, city, startDate, endDate, travelers, style, transport, stay, localCurrency,
				thingsToBring, mustTryFood, carRental, days, notice, newPrices);
	}

	public TripPlan withDays(List<Day> newDays) {
		return new TripPlan(country, city, startDate, endDate, travelers, style, transport, stay, localCurrency,
				thingsToBring, mustTryFood, carRental, newDays, notice, prices);
	}

	/**
	 * The whole trip's rough cost for the group: every day's budget added up, and the total per traveller.
	 * Null if no day has a budget. sgd parts are null if any day has no SGD amount (rate unavailable).
	 * Flights, the hotel and shopping are not included.
	 */
	@JsonProperty("tripCost")
	public TripCost tripCost() {
		List<Budget> budgets = days == null ? List.of()
				: days.stream().map(Day::budget).filter(Objects::nonNull).toList();
		if (budgets.isEmpty()) {
			return null;
		}
		Money total = sum(budgets, Budget::total);
		int people = Math.max(1, travelers);
		Money perPerson = new Money(
				total.local().divide(BigDecimal.valueOf(people), total.local().scale(), RoundingMode.HALF_UP),
				total.sgd() == null ? null
						: total.sgd().divide(BigDecimal.valueOf(people), 2, RoundingMode.HALF_UP));
		return new TripCost(sum(budgets, Budget::entry), sum(budgets, Budget::food), sum(budgets, Budget::transport),
				total, perPerson);
	}

	private static Money sum(List<Budget> budgets, Function<Budget, Money> part) {
		List<Money> amounts = budgets.stream().map(part).toList();
		BigDecimal local = amounts.stream().map(Money::local).reduce(BigDecimal.ZERO, BigDecimal::add);
		boolean allSgd = amounts.stream().allMatch(m -> m.sgd() != null);
		BigDecimal sgd = allSgd ? amounts.stream().map(Money::sgd).reduce(BigDecimal.ZERO, BigDecimal::add) : null;
		return new Money(local, sgd);
	}

	/** See {@link TripPlan#tripCost()}. */
	public record TripCost(Money entry, Money food, Money transport, Money total, Money perPerson) {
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
	 * names the photographer and must be shown with the photo. addedByYou marks a stop the traveller added
	 * themselves: it was checked on Google, but its entry fee isn't known (0, not counted), so the app says so.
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
			String photoCredit,
			boolean addedByYou) {

		public Stop(int order, String name, LocalTime arriveAt, String openingHours, Money entryFee,
				List<String> limits) {
			this(order, name, arriveAt, openingHours, entryFee, limits, null, null, null, null, false);
		}

		public Stop(int order, String name, LocalTime arriveAt, String openingHours, Money entryFee,
				List<String> limits, Double latitude, Double longitude) {
			this(order, name, arriveAt, openingHours, entryFee, limits, latitude, longitude, null, null, false);
		}

		public Stop(int order, String name, LocalTime arriveAt, String openingHours, Money entryFee,
				List<String> limits, Double latitude, Double longitude, String photoPlaceId, String photoCredit) {
			this(order, name, arriveAt, openingHours, entryFee, limits, latitude, longitude, photoPlaceId,
					photoCredit, false);
		}

		/** The same stop at another place in the day. */
		public Stop withOrder(int newOrder) {
			return new Stop(newOrder, name, arriveAt, openingHours, entryFee, limits, latitude, longitude,
					photoPlaceId, photoCredit, addedByYou);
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
