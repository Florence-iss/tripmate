package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.tripmate.tripmate_backend.model.AiPackingDraft;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.model.PackingList;
import com.tripmate.tripmate_backend.model.PackingList.Item;
import com.tripmate.tripmate_backend.model.PackingListEntity;
import com.tripmate.tripmate_backend.model.PackingRequest;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.repository.PackingListRepository;
import com.tripmate.tripmate_backend.service.AiUnavailableException;
import com.tripmate.tripmate_backend.service.PackingAi;
import com.tripmate.tripmate_backend.service.PackingService;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.WeatherForecaster;

import tools.jackson.databind.json.JsonMapper;

/**
 * Makes the packing list. Must-pack items come from Claude once per city and month, are cleaned up, then saved
 * and shared with everyone (so later lists for that city and month are free). A new list needs a login, a city
 * that really exists, and is capped per user and per app (AiUsageLimiter, kind PACKING). Weather items come
 * from the real forecast and essentials are the same for every trip; neither uses AI.
 */
@Service
public class PackingServiceImpl implements PackingService {

	private static final Logger log = LoggerFactory.getLogger(PackingServiceImpl.class);

	static final int MAX_ITEMS = 10;
	static final int MAX_NAME = 80;
	static final int MAX_REASON = 300;

	private final Optional<PackingAi> ai;
	private final PackingListRepository saved;
	private final CityLocator cityLocator;
	private final WeatherForecaster forecaster;
	private final AiUsageLimiter limiter;
	private final JsonMapper json;
	private final Clock clock;

	@Autowired
	public PackingServiceImpl(Optional<PackingAi> ai, PackingListRepository saved, CityLocator cityLocator,
			WeatherForecaster forecaster, AiUsageLimiter limiter, JsonMapper json) {
		this(ai, saved, cityLocator, forecaster, limiter, json, Clock.systemUTC());
	}

	PackingServiceImpl(Optional<PackingAi> ai, PackingListRepository saved, CityLocator cityLocator,
			WeatherForecaster forecaster, AiUsageLimiter limiter, JsonMapper json, Clock clock) {
		this.ai = ai;
		this.saved = saved;
		this.cityLocator = cityLocator;
		this.forecaster = forecaster;
		this.limiter = limiter;
		this.json = json;
		this.clock = clock;
	}

	@Override
	public PackingList packingList(PackingRequest request, String userId) {
		int days = (int) ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		String month = request.startDate().getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
		MustPack mustPack = mustPack(request, userId);
		WeatherPart weather = weatherItems(request, days);
		return new PackingList(request.country().trim(), request.city().trim(), month, days, mustPack.items(),
				weather.items(), essentials(request.country(), days), mustPack.note(), weather.note());
	}

	private record MustPack(List<Item> items, String note) {
		static MustPack none(String note) {
			return new MustPack(List.of(), note);
		}
	}

	private record WeatherPart(List<Item> items, String note) {
	}

	// ---- Must-pack items (AI, saved per city and month) ----

	/** Lower-case "country|city|month", with spaces tidied, so "Kyoto " and "kyoto" share one saved list. */
	static String cacheKey(PackingRequest request) {
		return tidy(request.country()) + "|" + tidy(request.city()) + "|" + request.startDate().getMonthValue();
	}

	private static String tidy(String s) {
		return s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
	}

	private MustPack mustPack(PackingRequest request, String userId) {
		String key = cacheKey(request);
		Optional<PackingListEntity> found = saved.findByCacheKey(key);
		if (found.isPresent()) {
			return new MustPack(List.of(json.readValue(found.get().getItemsJson(), Item[].class)), null);
		}
		String city = request.city().trim();
		if (ai.isEmpty()) {
			return MustPack.none("Must-pack items for each city are made by AI, which is switched off here.");
		}
		if (userId == null) {
			return MustPack.none("Log in to get must-pack items for " + city + ", made by AI.");
		}
		if (cityLocator.locate(request.city(), request.country()).isEmpty()) {
			return MustPack.none("We couldn't find " + city + ", " + request.country().trim()
					+ ". Check the spelling to get must-pack items.");
		}
		switch (limiter.tryUse(Kind.PACKING, userId)) {
			case USER_LIMIT -> {
				return MustPack.none("You've made today's " + limiter.perUser(Kind.PACKING)
						+ " new AI packing lists. You can make more tomorrow.");
			}
			case APP_LIMIT -> {
				return MustPack.none("TripMate's AI packing lists for today are all used. Please try again tomorrow.");
			}
			case ALLOWED -> {
			}
		}
		List<Item> items;
		try {
			items = clean(ai.get().draftPackingList(request.city(), request.country(), request.startDate().getMonth()));
		}
		catch (AiUnavailableException e) {
			limiter.giveBack(Kind.PACKING, userId); // Claude never answered: nothing was paid for
			log.warn("Packing list for {} not made: {}", key, e.getMessage());
			return MustPack.none("We couldn't get must-pack items right now. Please try again later.");
		}
		catch (PlanGenerationException e) {
			log.warn("Packing list for {} failed: {}", key, e.getMessage());
			return MustPack.none("We couldn't get must-pack items right now. Please try again later.");
		}
		if (items.isEmpty()) {
			log.warn("Packing list for {} had no usable items", key);
			return MustPack.none("We couldn't get must-pack items right now. Please try again later.");
		}
		save(key, items);
		return new MustPack(items, null);
	}

	/** Never trust AI output as-is: drop empty, too long and repeated items, and keep at most MAX_ITEMS. */
	static List<Item> clean(AiPackingDraft draft) {
		List<Item> items = new ArrayList<>();
		if (draft == null || draft.items() == null) {
			return items;
		}
		Set<String> seen = new HashSet<>();
		for (AiPackingDraft.Item raw : draft.items()) {
			if (raw == null || raw.name() == null || raw.name().isBlank()) {
				continue;
			}
			String name = raw.name().trim();
			String reason = raw.reason() == null ? "" : raw.reason().trim();
			if (name.length() > MAX_NAME || reason.length() > MAX_REASON || !seen.add(name.toLowerCase(Locale.ROOT))) {
				continue;
			}
			items.add(new Item(name, reason));
			if (items.size() == MAX_ITEMS) {
				break;
			}
		}
		return items;
	}

	private void save(String key, List<Item> items) {
		try {
			saved.save(new PackingListEntity(key, json.writeValueAsString(items), OffsetDateTime.now(clock)));
		}
		catch (DataIntegrityViolationException e) {
			// Someone else saved this city and month at the same moment; theirs is kept
		}
	}

	// ---- Weather items (real forecast, no AI) ----

	private WeatherPart weatherItems(PackingRequest request, int days) {
		Map<LocalDate, Weather> forecast;
		try {
			forecast = forecaster.dailyForecast(request.city(), request.country());
		}
		catch (RuntimeException e) {
			log.warn("No forecast for packing list of {}: {}", request.city(), e.getMessage());
			forecast = Map.of();
		}
		List<Weather> tripDays = new ArrayList<>();
		for (LocalDate d = request.startDate(); !d.isAfter(request.endDate()); d = d.plusDays(1)) {
			Weather w = forecast.get(d);
			if (w != null) {
				tripDays.add(w);
			}
		}
		String note = null;
		if (tripDays.isEmpty()) {
			note = "The weather forecast only reaches about " + forecaster.forecastDays()
					+ " days ahead. Check back closer to your trip for weather items.";
		}
		else if (tripDays.size() < days) {
			note = "The forecast covers " + tripDays.size() + " of your " + days + " days so far.";
		}
		return new WeatherPart(fromForecast(tripDays), note);
	}

	static List<Item> fromForecast(List<Weather> tripDays) {
		List<Item> items = new ArrayList<>();
		if (tripDays.isEmpty()) {
			return items;
		}
		long wet = tripDays.stream().filter(w -> has(w, "rain", "thunder", "sleet")).count();
		long snowy = tripDays.stream().filter(w -> has(w, "snow")).count();
		int low = tripDays.stream().mapToInt(Weather::minTempC).min().getAsInt();
		int high = tripDays.stream().mapToInt(Weather::maxTempC).max().getAsInt();
		String of = " of your " + tripDays.size() + (tripDays.size() == 1 ? " forecast day." : " forecast days.");

		if (wet > 0) {
			items.add(new Item("Umbrella or rain jacket", "Rain is forecast on " + wet + of));
		}
		if (snowy > 0) {
			items.add(new Item("Warm waterproof boots", "Snow is forecast on " + snowy + of));
		}
		if (low <= 5) {
			items.add(new Item("Warm coat, hat and gloves", "Lows down to " + low + "°C."));
		}
		else if (low <= 15) {
			items.add(new Item("A warm layer (jacket or fleece)", "Mornings and evenings down to " + low + "°C."));
		}
		if (high >= 28) {
			items.add(new Item("Sunscreen, sunglasses and a hat", "Highs up to " + high + "°C."));
			items.add(new Item("Refillable water bottle", "Drink plenty in the heat."));
		}
		if (items.isEmpty()) {
			items.add(new Item("Light, comfortable clothes", "Mild weather forecast: " + low + "–" + high + "°C."));
		}
		return items;
	}

	private static boolean has(Weather w, String... words) {
		String s = w.summary() == null ? "" : w.summary().toLowerCase(Locale.ROOT);
		for (String word : words) {
			if (s.contains(word)) {
				return true;
			}
		}
		return false;
	}

	// ---- Essentials (the same for every trip) ----

	/**
	 * Flight rules as of 2026: up to 100 Wh needs no airline approval (20,000 mAh is about 74 Wh), cabin bag only,
	 * and many airlines ban using it on board. Flights inside mainland China also need a 3C safety mark.
	 */
	static Item powerBank(String country) {
		String reason = "Cabin bag only, never checked in. Most airlines don't let you use it on the plane.";
		if (CountryCurrency.forCountry(country).filter("CNY"::equals).isPresent()) {
			reason += " Flights inside China: it needs a 3C mark.";
		}
		return new Item("Power bank (20,000 mAh or less)", reason);
	}

	static List<Item> essentials(String country, int days) {
		String place = country.trim();
		String cash = CountryCurrency.forCountry(country).map(code -> "Bank card and some cash (" + code + ")")
				.orElse("Bank card and some local cash");
		return List.of(
				new Item("Passport", "Valid for at least 6 months after you get home. Check if " + place
						+ " needs a visa."),
				new Item("Phone and charger", "For maps, tickets and photos all day."),
				powerBank(country),
				new Item(cash, "Small shops and markets often take cash only."),
				new Item("Travel insurance details", "Keep a copy on your phone."),
				new Item("Booking confirmations", "Flights, hotel and tickets, saved for offline use."),
				new Item("Medicines and a small first-aid kit", "Enough for the whole trip, in your hand luggage."),
				new Item(days <= 7 ? "Clothes for " + days + (days == 1 ? " day" : " days") : "Clothes for a week",
						days <= 7 ? "One outfit per day, plus a spare." : "Plan a laundry stop for the rest."),
				new Item("Toiletries", "Liquids in hand luggage: 100 ml bottles in one clear bag."));
	}
}
