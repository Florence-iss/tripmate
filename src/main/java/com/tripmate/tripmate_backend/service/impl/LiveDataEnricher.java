package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;
import com.tripmate.tripmate_backend.service.WeatherForecaster;

/**
 * Replaces estimates with live data: the real exchange rate (every SGD amount is recalculated from
 * the local amount) and the weather forecast (WeatherForecaster, about the next 9 days).
 * If a service is down, the plan keeps its estimates rather than failing.
 */
@Service
public class LiveDataEnricher implements TripPlanEnricher {

	private static final Logger log = LoggerFactory.getLogger(LiveDataEnricher.class);

	private final WeatherForecaster weather;
	private final ExchangeRateClient rates;
	private final Clock clock;

	@Autowired
	public LiveDataEnricher(WeatherForecaster weather, ExchangeRateClient rates) {
		this(weather, rates, Clock.systemDefaultZone());
	}

	LiveDataEnricher(WeatherForecaster weather, ExchangeRateClient rates, Clock clock) {
		this.weather = weather;
		this.rates = rates;
		this.clock = clock;
	}

	@Override
	public TripPlan enrich(TripPlan plan) {
		TripPlan result = plan;
		try {
			result = withRealRate(result);
		}
		catch (RestClientException e) {
			log.warn("Exchange rate service failed, keeping estimated SGD amounts: {}", e.getMessage());
		}
		try {
			result = withForecast(result);
		}
		catch (RestClientException e) {
			log.warn("Weather service failed, keeping typical weather: {}", e.getMessage());
		}
		return result;
	}

	private TripPlan withRealRate(TripPlan plan) {
		Optional<BigDecimal> rate = rates.toSgd(plan.localCurrency());
		if (rate.isEmpty()) {
			log.warn("No exchange rate for {}, keeping estimated SGD amounts", plan.localCurrency());
			return plan;
		}
		BigDecimal r = rate.get();
		List<Day> days = plan.days().stream().map(d -> new Day(d.dayNumber(), d.date(), d.weather(),
				d.stops().stream().map(s -> new Stop(s.order(), s.name(), s.arriveAt(), s.openingHours(),
						convert(s.entryFee(), r), s.limits(), s.latitude(), s.longitude(), s.photoPlaceId(),
						s.photoCredit(), s.addedByYou())).toList(),
				new Budget(convert(d.budget().entry(), r), convert(d.budget().food(), r),
						convert(d.budget().transport(), r), convert(d.budget().total(), r),
						d.budget().transportNote())))
				.toList();
		List<CarRental> cars = plan.carRental().stream()
				.map(c -> new CarRental(c.type(), convert(c.pricePerDay(), r))).toList();
		return rebuild(plan, cars, days);
	}

	private TripPlan withForecast(TripPlan plan) {
		LocalDate today = LocalDate.now(clock);
		LocalDate lastForecastDay = today.plusDays(weather.forecastDays());
		if (plan.endDate().isBefore(today) || plan.startDate().isAfter(lastForecastDay)) {
			return plan; // trip is too far ahead (or over): keep typical weather
		}
		Map<LocalDate, Weather> forecast = weather.dailyForecast(plan.city(), plan.country());
		if (forecast.isEmpty()) {
			log.warn("No forecast for {}, {}; keeping typical weather", plan.city(), plan.country());
			return plan;
		}
		List<Day> days = plan.days().stream()
				.map(d -> forecast.containsKey(d.date())
						? new Day(d.dayNumber(), d.date(), forecasted(forecast.get(d.date())), d.stops(), d.budget())
						: d)
				.toList();
		return rebuild(plan, plan.carRental(), days);
	}

	private static Weather forecasted(Weather w) {
		return new Weather("Forecast: " + w.summary(), w.minTempC(), w.maxTempC());
	}

	private static TripPlan rebuild(TripPlan plan, List<CarRental> cars, List<Day> days) {
		return new TripPlan(plan.country(), plan.city(), plan.startDate(), plan.endDate(), plan.travelers(),
				plan.style(), plan.transport(), plan.stay(), plan.localCurrency(), plan.thingsToBring(), plan.mustTryFood(), cars,
				days, plan.notice(), plan.prices());
	}

	private static Money convert(Money money, BigDecimal rate) {
		return new Money(money.local(), money.local().multiply(rate).setScale(2, RoundingMode.HALF_UP));
	}
}
