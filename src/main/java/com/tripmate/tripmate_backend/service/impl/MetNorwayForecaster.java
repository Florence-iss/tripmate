package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.service.WeatherForecaster;

/**
 * Daily forecasts from MET Norway's Locationforecast (free, no key, no per-address daily limit; about
 * 9 days ahead). Their terms ask for an identifying User-Agent with contact details and for caching,
 * so each place's forecast is kept for a few hours.
 */
@Component
public class MetNorwayForecaster implements WeatherForecaster {

	static final Duration CACHE_FOR = Duration.ofHours(3);

	record Response(Properties properties) {
	}

	record Properties(List<Step> timeseries) {
	}

	record Step(OffsetDateTime time, StepData data) {
	}

	record StepData(InstantData instant, Period next_1_hours, Period next_6_hours, Period next_12_hours) {
	}

	record InstantData(Details details) {
	}

	record Details(Double air_temperature) {
	}

	record Period(Summary summary) {
	}

	record Summary(String symbol_code) {
	}

	private record Cached(Map<LocalDate, Weather> days, Instant fetchedAt) {
	}

	private final RestClient restClient;
	private final CityLocator cities;
	private final Clock clock;
	private final Map<String, Cached> cache = new ConcurrentHashMap<>();

	@Autowired
	public MetNorwayForecaster(RestClient.Builder builder, CityLocator cities,
			@Value("${tripmate.weather.met-url:https://api.met.no}") String baseUrl,
			@Value("${tripmate.weather.contact:https://tripmate-app.expo.app}") String contact) {
		this(builder.clone().baseUrl(baseUrl).defaultHeader("User-Agent", "TripMate/1.0 " + contact).build(), cities,
				Clock.systemUTC());
	}

	MetNorwayForecaster(RestClient restClient, CityLocator cities, Clock clock) {
		this.restClient = restClient;
		this.cities = cities;
		this.clock = clock;
	}

	@Override
	public int forecastDays() {
		return 9;
	}

	@Override
	public Map<LocalDate, Weather> dailyForecast(String city, String country) {
		Optional<CityLocator.LatLng> place = cities.locate(city, country);
		if (place.isEmpty()) {
			return Map.of();
		}
		// MET asks for at most 4 decimals; 2 (about 1 km) also makes nearby requests share the cache
		double lat = Math.round(place.get().latitude() * 100) / 100.0;
		double lon = Math.round(place.get().longitude() * 100) / 100.0;
		String key = String.format(Locale.ROOT, "%.2f,%.2f", lat, lon);
		Cached cached = cache.get(key);
		if (cached != null && cached.fetchedAt().plus(CACHE_FOR).isAfter(clock.instant())) {
			return cached.days();
		}
		Response response = restClient.get()
				.uri(u -> u.path("/weatherapi/locationforecast/2.0/compact").queryParam("lat", lat)
						.queryParam("lon", lon).build())
				.retrieve()
				.body(Response.class);
		Map<LocalDate, Weather> days = toDaily(response, lon);
		cache.put(key, new Cached(days, clock.instant()));
		return days;
	}

	/**
	 * Groups MET's steps (times in UTC) into local days. The local offset is estimated from the longitude
	 * (15° per hour), which is close enough to pick the right day for a daily low/high and summary.
	 */
	static Map<LocalDate, Weather> toDaily(Response response, double longitude) {
		if (response == null || response.properties() == null || response.properties().timeseries() == null) {
			return Map.of();
		}
		ZoneOffset offset = ZoneOffset.ofHours((int) Math.max(-12, Math.min(14, Math.round(longitude / 15))));
		Map<LocalDate, List<Step>> byDay = new TreeMap<>();
		for (Step step : response.properties().timeseries()) {
			if (step == null || step.time() == null || step.data() == null) {
				continue;
			}
			byDay.computeIfAbsent(step.time().withOffsetSameInstant(offset).toLocalDate(), d -> new ArrayList<>())
					.add(step);
		}
		Map<LocalDate, Weather> result = new HashMap<>();
		byDay.forEach((date, steps) -> {
			List<Double> temps = steps.stream()
					.map(s -> s.data().instant() == null || s.data().instant().details() == null ? null
							: s.data().instant().details().air_temperature())
					.filter(t -> t != null)
					.toList();
			String symbol = middaySymbol(steps, offset);
			if (temps.size() < 3 || symbol == null) {
				return; // not enough of the day covered (start or end of the forecast)
			}
			int min = (int) Math.round(temps.stream().mapToDouble(Double::doubleValue).min().orElseThrow());
			int max = (int) Math.round(temps.stream().mapToDouble(Double::doubleValue).max().orElseThrow());
			result.put(date, new Weather(describe(symbol), min, max));
		});
		return result;
	}

	/** The weather symbol for the step closest to local 09:00 that has one (covers the daytime). */
	private static String middaySymbol(List<Step> steps, ZoneOffset offset) {
		return steps.stream()
				.filter(s -> symbol(s) != null)
				.min(Comparator.comparingInt(s -> Math.abs(s.time().withOffsetSameInstant(offset).getHour() - 9)))
				.map(MetNorwayForecaster::symbol)
				.orElse(null);
	}

	private static String symbol(Step s) {
		StepData d = s.data();
		for (Period p : new Period[] { d.next_6_hours(), d.next_12_hours(), d.next_1_hours() }) {
			if (p != null && p.summary() != null && p.summary().symbol_code() != null) {
				return p.summary().symbol_code();
			}
		}
		return null;
	}

	/** MET Norway symbol codes (e.g. "lightrainshowers_day") in plain words. */
	static String describe(String symbolCode) {
		String s = symbolCode.replaceAll("_(day|night|polartwilight)$", "");
		if (s.contains("thunder")) {
			return "Thunderstorm";
		}
		if (s.contains("snow")) {
			return s.contains("showers") ? "Snow showers" : "Snow";
		}
		if (s.contains("sleet")) {
			return "Sleet";
		}
		if (s.contains("rain")) {
			String kind = s.contains("showers") ? "rain showers" : "rain";
			if (s.startsWith("heavy")) {
				return "Heavy " + kind;
			}
			if (s.startsWith("light")) {
				return "Light " + kind;
			}
			return Character.toUpperCase(kind.charAt(0)) + kind.substring(1);
		}
		return switch (s) {
			case "clearsky" -> "Clear sky";
			case "fair" -> "Mainly clear";
			case "partlycloudy" -> "Partly cloudy";
			case "cloudy" -> "Cloudy";
			case "fog" -> "Fog";
			default -> "Mixed weather";
		};
	}
}
