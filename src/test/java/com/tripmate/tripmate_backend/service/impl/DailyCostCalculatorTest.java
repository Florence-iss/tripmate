package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.PriceList;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TransportMode;
import com.tripmate.tripmate_backend.model.TravelStyle;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;

class DailyCostCalculatorTest {

	private static final LocalMoney YEN = LocalMoney.of("JPY", new BigDecimal("0.009"));

	/** Kyoto prices in yen: mid-range meals 4500/day, transit 200/ride, taxi 500 + 400/km. */
	private static final PriceList PRICES = new PriceList(
			meals(300, 600, 800), meals(800, 1500, 2200), meals(2000, 4000, 7000),
			bd(200), bd(500), bd(400), bd(25000), bd(8000), bd(20));

	// Real map locations: Kiyomizu-dera and Yasaka Shrine are close (walk); Fushimi Inari is ~4 km away
	private static final Stop FUSHIMI_INARI = stop("Fushimi Inari Taisha", 0, 34.9671, 135.7727);
	private static final Stop KIYOMIZU = stop("Kiyomizu-dera", 500, 34.9949, 135.7850);
	private static final Stop YASAKA = stop("Yasaka Shrine", 0, 35.0037, 135.7788);

	private final DailyCostCalculator calculator = new DailyCostCalculator();

	private static BigDecimal bd(double v) {
		return BigDecimal.valueOf(v);
	}

	private static PriceList.Meals meals(double b, double l, double d) {
		return new PriceList.Meals(bd(b), bd(l), bd(d));
	}

	private static Stop stop(String name, double fee, Double lat, Double lng) {
		return new Stop(1, name, LocalTime.NOON, "", YEN.money(fee), List.of(), lat, lng);
	}

	private static PlanRequest trip(int travelers, TravelStyle style, TransportMode transport) {
		return new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 2), travelers,
				style, transport);
	}

	private static int local(Money m) {
		return m.local().intValueExact();
	}

	@Test
	void measuresRoadDistanceBetweenStops() {
		assertThat(DailyCostCalculator.legKm(KIYOMIZU, YASAKA)).isCloseTo(1.4, within(0.2));
		assertThat(DailyCostCalculator.legKm(FUSHIMI_INARI, KIYOMIZU)).isCloseTo(4.2, within(0.3));
		assertThat(DailyCostCalculator.legKm(KIYOMIZU, stop("No location", 0, null, null))).isNull();
	}

	@Test
	void transitMultipliesFaresMealsAndEntryPerPerson() {
		Budget b = calculator.dayBudget(List.of(FUSHIMI_INARI, KIYOMIZU, YASAKA),
				PRICES, trip(2, TravelStyle.MIDRANGE, TransportMode.TRANSIT), YEN);

		assertThat(local(b.entry())).isEqualTo(1000); // 500 × 2 people
		assertThat(local(b.food())).isEqualTo(9000); // 4500 × 2
		assertThat(local(b.transport())).isEqualTo(800); // 2 rides × 200 × 2 people
		assertThat(local(b.total())).isEqualTo(10800);
		assertThat(b.total().sgd()).isEqualByComparingTo("97.20");
		assertThat(b.transportNote()).isEqualTo("2 public transport rides, about 6 km");
	}

	@Test
	void shortLegsAreWalked() {
		Budget b = calculator.dayBudget(List.of(KIYOMIZU, stop("Kiyomizu Gojozaka", 0, 34.9958, 135.7800)),
				PRICES, trip(1, TravelStyle.MIDRANGE, TransportMode.TRANSIT), YEN);

		assertThat(local(b.transport())).isZero();
		assertThat(b.transportNote()).isEqualTo("0 public transport rides, 1 short walk, about 1 km");
	}

	@Test
	void taxiIsSharedFourPeoplePerCar() {
		Budget one = calculator.dayBudget(List.of(FUSHIMI_INARI, KIYOMIZU), PRICES,
				trip(1, TravelStyle.MIDRANGE, TransportMode.TAXI), YEN);
		Budget five = calculator.dayBudget(List.of(FUSHIMI_INARI, KIYOMIZU), PRICES,
				trip(5, TravelStyle.MIDRANGE, TransportMode.TAXI), YEN);

		double km = DailyCostCalculator.legKm(FUSHIMI_INARI, KIYOMIZU);
		assertThat(local(one.transport())).isEqualTo((int) Math.round(500 + 400 * km));
		assertThat(local(five.transport())).isEqualTo(2 * local(one.transport())); // 2 taxis
		assertThat(five.transportNote()).endsWith(", 2 taxis");
	}

	@Test
	void carsArePricedPerDay() {
		Budget withDriver = calculator.dayBudget(List.of(FUSHIMI_INARI, KIYOMIZU, YASAKA), PRICES,
				trip(5, TravelStyle.MIDRANGE, TransportMode.CAR_WITH_DRIVER), YEN);
		Budget selfDrive = calculator.dayBudget(List.of(FUSHIMI_INARI, KIYOMIZU, YASAKA), PRICES,
				trip(2, TravelStyle.MIDRANGE, TransportMode.SELF_DRIVE), YEN);

		assertThat(local(withDriver.transport())).isEqualTo(50000); // 2 cars × 25000
		assertThat(withDriver.transportNote()).startsWith("Car with driver for the day (2 cars)");
		double km = DailyCostCalculator.legKm(FUSHIMI_INARI, KIYOMIZU) + DailyCostCalculator.legKm(KIYOMIZU, YASAKA);
		assertThat(local(selfDrive.transport())).isEqualTo((int) Math.round(8000 + 20 * km)); // 1 car + fuel
	}

	@Test
	void styleChangesMealPrices() {
		Budget budget = calculator.dayBudget(List.of(KIYOMIZU), PRICES,
				trip(1, TravelStyle.BUDGET, TransportMode.TRANSIT), YEN);
		Budget comfort = calculator.dayBudget(List.of(KIYOMIZU), PRICES,
				trip(1, TravelStyle.COMFORT, TransportMode.TRANSIT), YEN);

		assertThat(local(budget.food())).isEqualTo(1700);
		assertThat(local(comfort.food())).isEqualTo(13000);
	}

	@Test
	void hotelTripsAreAddedWhenTheStayIsFound() {
		// Hotel Granvia at Kyoto Station: ~3.5 km by road to Kiyomizu-dera and back from Yasaka Shrine
		TripPlan.Stay hotel = new TripPlan.Stay("Hotel Granvia", true, "Hotel Granvia Kyoto", 34.9858, 135.7588);
		Budget withHotel = calculator.dayBudget(List.of(KIYOMIZU, YASAKA), PRICES,
				trip(1, TravelStyle.MIDRANGE, TransportMode.TRANSIT), YEN, hotel);
		Budget withoutHotel = calculator.dayBudget(List.of(KIYOMIZU, YASAKA), PRICES,
				trip(1, TravelStyle.MIDRANGE, TransportMode.TRANSIT), YEN);

		assertThat(local(withoutHotel.transport())).isEqualTo(200); // 1 ride between the two stops
		assertThat(local(withHotel.transport())).isEqualTo(600); // + hotel → first, last → hotel
		assertThat(withHotel.transportNote()).startsWith("3 public transport rides")
				.endsWith(", from and back to Hotel Granvia Kyoto");
	}

	@Test
	void stayNotFoundMeansNoHotelTrips() {
		TripPlan.Stay unknown = new TripPlan.Stay("Somewhere", false, null, null, null);
		Budget b = calculator.dayBudget(List.of(KIYOMIZU, YASAKA), PRICES,
				trip(1, TravelStyle.MIDRANGE, TransportMode.TRANSIT), YEN, unknown);

		assertThat(local(b.transport())).isEqualTo(200);
		assertThat(b.transportNote()).doesNotContain("hotel", "back to");
	}

	@Test
	void unknownLocationsUseEstimatedDistance() {
		Budget b = calculator.dayBudget(List.of(stop("A", 0, null, null), stop("B", 0, null, null)), PRICES,
				trip(1, TravelStyle.MIDRANGE, TransportMode.TRANSIT), YEN);

		assertThat(local(b.transport())).isEqualTo(200);
		assertThat(b.transportNote()).isEqualTo("1 public transport ride, about 3 km (estimated)");
	}
}
