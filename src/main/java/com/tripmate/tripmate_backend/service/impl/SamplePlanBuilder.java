package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.PriceList;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Food;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;

/**
 * The free placeholder plan used when AI is off. Prices are set in SGD and shown in the
 * country's own currency at today's rate; if the currency or rate is unknown, they stay in SGD.
 * Daily costs come from DailyCostCalculator, like a real plan (stops have no map location,
 * so distances are estimated).
 */
@Component
public class SamplePlanBuilder {

	private static final Logger log = LoggerFactory.getLogger(SamplePlanBuilder.class);

	// Sample prices in SGD
	private static final BigDecimal TEMPLE_FEE = new BigDecimal("4.50");
	private static final BigDecimal MUSEUM_FEE = new BigDecimal("10.80");
	private static final List<String> BUDGET_MEALS = List.of("3", "6", "8");
	private static final List<String> MIDRANGE_MEALS = List.of("8", "15", "22");
	private static final List<String> COMFORT_MEALS = List.of("20", "40", "70");
	private static final String TRANSIT_FARE = "1.50";
	private static final String TAXI_BASE = "4.00";
	private static final String TAXI_PER_KM = "1.00";
	private static final String CAR_WITH_DRIVER = "225.00";
	private static final String SELF_DRIVE = "72.00";
	private static final String FUEL_PER_KM = "0.20";

	private final ExchangeRateClient rates;
	private final DailyCostCalculator costs;

	public SamplePlanBuilder(ExchangeRateClient rates, DailyCostCalculator costs) {
		this.rates = rates;
		this.costs = costs;
	}

	public TripPlan build(PlanRequest request) {
		return build(request, null);
	}

	/** stay: where the traveller starts and ends each day (null if not given). */
	public TripPlan build(PlanRequest request, Stay stay) {
		Pricing pricing = pricingFor(request.country());
		PriceList prices = pricing.priceList();
		int dayCount = (int) ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		String city = request.city();

		List<Day> days = new ArrayList<>();
		for (int i = 0; i < dayCount; i++) {
			List<Stop> stops = List.of(
					new Stop(1, city + " Old Town Temple", LocalTime.of(9, 0), "08:00–17:00",
							pricing.money(TEMPLE_FEE), List.of("Closed Mondays", "Cover shoulders and knees")),
					new Stop(2, city + " Central Market", LocalTime.of(12, 0), "10:00–20:00",
							pricing.money(BigDecimal.ZERO), List.of()),
					new Stop(3, city + " City Museum", LocalTime.of(14, 30), "09:30–18:00",
							pricing.money(MUSEUM_FEE), List.of("Last entry 17:30")));
			days.add(new Day(i + 1, request.startDate().plusDays(i), new Weather("Partly cloudy", 18, 26), stops,
					costs.dayBudget(stops, prices, request, pricing.rounding(), stay)));
		}

		return new TripPlan(request.country(), city, request.startDate(), request.endDate(),
				request.travelersOrDefault(), request.styleOrDefault(), request.transportOrDefault(), stay,
				pricing.currency(),
				List.of("Comfortable walking shoes", "Umbrella", "Power adapter", "Some cash"),
				List.of(new Food("Local noodle soup", "A warm bowl sold at most street stalls"),
						new Food("Grilled skewers", "Best at the evening market")),
				List.of(new CarRental("With driver", pricing.rounding().money(prices.carWithDriverPerDay())),
						new CarRental("Self-drive", pricing.rounding().money(prices.selfDrivePerDay()))),
				days).withPrices(prices);
	}

	private Pricing pricingFor(String country) {
		Optional<String> currency = CountryCurrency.forCountry(country);
		if (currency.isEmpty()) {
			log.info("Unknown currency for '{}', sample plan uses SGD", country);
			return new Pricing("SGD", BigDecimal.ONE);
		}
		try {
			Optional<BigDecimal> rate = rates.toSgd(currency.get());
			if (rate.isPresent()) {
				return new Pricing(currency.get(), rate.get());
			}
		}
		catch (RestClientException e) {
			log.warn("Exchange rate service failed, sample plan uses SGD: {}", e.getMessage());
		}
		return new Pricing("SGD", BigDecimal.ONE);
	}

	/** Turns SGD sample prices into local amounts, rounded the way that currency is written. */
	private record Pricing(String currency, LocalMoney rounding) {

		Pricing(String currency, BigDecimal rateToSgd) {
			this(currency, LocalMoney.of(currency, rateToSgd));
		}

		Money money(BigDecimal sgd) {
			return rounding.fromSgd(sgd);
		}

		private BigDecimal local(String sgd) {
			return rounding.fromSgd(new BigDecimal(sgd)).local();
		}

		private PriceList.Meals meals(List<String> sgd) {
			return new PriceList.Meals(local(sgd.get(0)), local(sgd.get(1)), local(sgd.get(2)));
		}

		PriceList priceList() {
			return new PriceList(meals(BUDGET_MEALS), meals(MIDRANGE_MEALS), meals(COMFORT_MEALS),
					local(TRANSIT_FARE), local(TAXI_BASE), local(TAXI_PER_KM), local(CAR_WITH_DRIVER),
					local(SELF_DRIVE), local(FUEL_PER_KM));
		}
	}
}
