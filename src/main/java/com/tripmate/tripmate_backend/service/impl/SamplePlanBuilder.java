package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Food;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;

/**
 * The free placeholder plan used when AI is off. Prices are set in SGD and shown in the
 * country's own currency at today's rate; if the currency or rate is unknown, they stay in SGD.
 */
@Component
public class SamplePlanBuilder {

	private static final Logger log = LoggerFactory.getLogger(SamplePlanBuilder.class);

	// Sample prices in SGD
	private static final BigDecimal TEMPLE_FEE = new BigDecimal("4.50");
	private static final BigDecimal MUSEUM_FEE = new BigDecimal("10.80");
	private static final BigDecimal FOOD_PER_DAY = new BigDecimal("40.50");
	private static final BigDecimal TRANSPORT_PER_DAY = new BigDecimal("13.50");
	private static final BigDecimal CAR_WITH_DRIVER = new BigDecimal("225.00");
	private static final BigDecimal CAR_SELF_DRIVE = new BigDecimal("72.00");

	private final ExchangeRateClient rates;

	public SamplePlanBuilder(ExchangeRateClient rates) {
		this.rates = rates;
	}

	public TripPlan build(PlanRequest request) {
		Pricing pricing = pricingFor(request.country());
		int dayCount = (int) ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		String city = request.city();

		List<Day> days = new ArrayList<>();
		for (int i = 0; i < dayCount; i++) {
			Money temple = pricing.money(TEMPLE_FEE);
			Money market = pricing.money(BigDecimal.ZERO);
			Money museum = pricing.money(MUSEUM_FEE);
			List<Stop> stops = List.of(
					new Stop(1, city + " Old Town Temple", LocalTime.of(9, 0), "08:00–17:00",
							temple, List.of("Closed Mondays", "Cover shoulders and knees")),
					new Stop(2, city + " Central Market", LocalTime.of(12, 0), "10:00–20:00",
							market, List.of()),
					new Stop(3, city + " City Museum", LocalTime.of(14, 30), "09:30–18:00",
							museum, List.of("Last entry 17:30")));
			Money entry = pricing.sum(temple, market, museum);
			Money food = pricing.money(FOOD_PER_DAY);
			Money transport = pricing.money(TRANSPORT_PER_DAY);
			days.add(new Day(i + 1, request.startDate().plusDays(i), new Weather("Partly cloudy", 18, 26), stops,
					new Budget(entry, food, transport, pricing.sum(entry, food, transport))));
		}

		return new TripPlan(request.country(), city, request.startDate(), request.endDate(), pricing.currency(),
				List.of("Comfortable walking shoes", "Umbrella", "Power adapter", "Some cash"),
				List.of(new Food("Local noodle soup", "A warm bowl sold at most street stalls"),
						new Food("Grilled skewers", "Best at the evening market")),
				List.of(new CarRental("With driver", pricing.money(CAR_WITH_DRIVER)),
						new CarRental("Self-drive", pricing.money(CAR_SELF_DRIVE))),
				days);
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
	private record Pricing(String currency, BigDecimal rateToSgd) {

		/** Small-value currencies (one unit under 1 SGD cent, e.g. MMK, VND) are priced in whole units. */
		private static final BigDecimal ONE_CENT = new BigDecimal("0.01");

		Money money(BigDecimal sgd) {
			int digits = rateToSgd.compareTo(ONE_CENT) < 0 ? 0
					: Math.max(0, Currency.getInstance(currency).getDefaultFractionDigits());
			BigDecimal local = sgd.divide(rateToSgd, digits, RoundingMode.HALF_UP);
			return toMoney(local);
		}

		Money sum(Money... parts) {
			BigDecimal local = BigDecimal.ZERO;
			for (Money part : parts) {
				local = local.add(part.local());
			}
			return toMoney(local);
		}

		private Money toMoney(BigDecimal local) {
			return new Money(local, local.multiply(rateToSgd).setScale(2, RoundingMode.HALF_UP));
		}
	}
}
