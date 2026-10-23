package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.OpenMeteo;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;

/**
 * Replaces estimates with live data: the real exchange rate (every SGD amount is recalculated from
 * the local amount) and the Open-Meteo forecast for days within the next 16 days.
 * If a service is down, the plan keeps its estimates rather than failing.
 */
@Service
public class LiveDataEnricher implements TripPlanEnricher {

	private static final Logger log = LoggerFactory.getLogger(LiveDataEnricher.class);

	private final OpenMeteoClient weather;
	private final ExchangeRateClient rates;
	private final Clock clock;

	@Autowired
	public LiveDataEnricher(OpenMeteoClient weather, ExchangeRateClient rates) {
		this(weather, rates, Clock.systemDefaultZone());
	}

	LiveDataEnricher(OpenMeteoClient weather, ExchangeRateClient rates, Clock clock) {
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
						convert(s.entryFee(), r), s.limits(), s.latitude(), s.longitude(), s.photoUrl(),
						s.photoCredit())).toList(),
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
		LocalDate lastForecastDay = today.plusDays(OpenMeteoClient.FORECAST_DAYS - 1);
		LocalDate from = plan.startDate().isBefore(today) ? today : plan.startDate();
		LocalDate to = plan.endDate().isAfter(lastForecastDay) ? lastForecastDay : plan.endDate();
		if (from.isAfter(to)) {
			return plan; // trip is too far ahead (or over): keep typical weather
		}
		Optional<OpenMeteo.Place> place = weather.findCity(plan.city(), plan.country());
		if (place.isEmpty()) {
			log.warn("Open-Meteo could not find {}, {}", plan.city(), plan.country());
			return plan;
		}
		Map<LocalDate, Weather> forecast = toWeather(weather.dailyForecast(place.get(), from, to));
		List<Day> days = plan.days().stream()
				.map(d -> forecast.containsKey(d.date())
						? new Day(d.dayNumber(), d.date(), forecast.get(d.date()), d.stops(), d.budget())
						: d)
				.toList();
		return rebuild(plan, plan.carRental(), days);
	}

	private static TripPlan rebuild(TripPlan plan, List<CarRental> cars, List<Day> days) {
		return new TripPlan(plan.country(), plan.city(), plan.startDate(), plan.endDate(), plan.travelers(),
				plan.style(), plan.transport(), plan.stay(), plan.localCurrency(), plan.thingsToBring(), plan.mustTryFood(), cars,
				days, plan.notice());
	}

	private static Map<LocalDate, Weather> toWeather(OpenMeteo.Daily daily) {
		Map<LocalDate, Weather> result = new HashMap<>();
		if (daily == null || daily.time() == null) {
			return result;
		}
		for (int i = 0; i < daily.time().size(); i++) {
			Integer code = at(daily.weather_code(), i);
			Double max = at(daily.temperature_2m_max(), i);
			Double min = at(daily.temperature_2m_min(), i);
			if (code == null || max == null || min == null) {
				continue; // Open-Meteo leaves gaps as null
			}
			result.put(LocalDate.parse(daily.time().get(i)),
					new Weather("Forecast: " + describe(code), (int) Math.round(min), (int) Math.round(max)));
		}
		return result;
	}

	/** WMO weather codes used by Open-Meteo, in plain words. */
	static String describe(int code) {
		return switch (code) {
			case 0 -> "Clear sky";
			case 1 -> "Mainly clear";
			case 2 -> "Partly cloudy";
			case 3 -> "Cloudy";
			case 45, 48 -> "Fog";
			case 51, 53, 55 -> "Drizzle";
			case 56, 57 -> "Freezing drizzle";
			case 61 -> "Light rain";
			case 63 -> "Rain";
			case 65 -> "Heavy rain";
			case 66, 67 -> "Freezing rain";
			case 71, 73, 75, 77 -> "Snow";
			case 80, 81 -> "Rain showers";
			case 82 -> "Heavy rain showers";
			case 85, 86 -> "Snow showers";
			case 95 -> "Thunderstorm";
			case 96, 99 -> "Thunderstorm with hail";
			default -> "Mixed weather";
		};
	}

	private static Money convert(Money money, BigDecimal rate) {
		return new Money(money.local(), money.local().multiply(rate).setScale(2, RoundingMode.HALF_UP));
	}

	private static <T> T at(List<T> list, int i) {
		return list == null || i >= list.size() ? null : list.get(i);
	}
}
