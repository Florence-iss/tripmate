package com.tripmate.tripmate_backend.service.impl;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.PlaceCacheEntity;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.repository.PlaceCacheRepository;
import com.tripmate.tripmate_backend.service.PlaceVerifier;
import com.tripmate.tripmate_backend.service.PlanGenerationException;

/**
 * Checks every AI stop against Google Places (cached in PostgreSQL):
 * drops places Google can't find, that are closed for good or for now, or that are closed
 * on the planned day; replaces the AI's name and hours with Google's.
 * Entry fees are not in Google's data and stay as AI estimates.
 * If no Google API key is set, the draft is returned unchanged.
 */
@Service
public class GooglePlaceVerifier implements PlaceVerifier {

	private static final Logger log = LoggerFactory.getLogger(GooglePlaceVerifier.class);

	/**
	 * How many Google lookups run at the same time. Each one mostly waits for Google; it only borrows a database
	 * connection for a moment (cache read and save), so more lookups than the pool (5) just take turns briefly.
	 */
	static final int PARALLEL_LOOKUPS = 8;

	private final GooglePlacesClient google;
	private final PlaceCacheRepository cache;
	private final int cacheDays;

	public GooglePlaceVerifier(GooglePlacesClient google, PlaceCacheRepository cache,
			@Value("${tripmate.places.cache-days:30}") int cacheDays) {
		this.google = google;
		this.cache = cache;
		this.cacheDays = cacheDays;
		if (!google.isConfigured()) {
			log.warn("GOOGLE_PLACES_API_KEY is not set: AI places will NOT be checked against Google Places");
		}
	}

	@Override
	public AiPlanDraft verify(PlanRequest request, AiPlanDraft draft) {
		if (!google.isConfigured() || draft == null || draft.days() == null) {
			return draft;
		}
		Map<String, PlaceCacheEntity> places = lookupAll(request, draft);
		Set<String> used = new HashSet<>(); // Google IDs already in the trip
		List<AiPlanDraft.Day> days = new ArrayList<>();
		for (AiPlanDraft.Day day : draft.days()) {
			days.add(day == null || day.stops() == null ? day : verifyDay(day, places, used));
		}
		return new AiPlanDraft(draft.localCurrency(), draft.approxRateToSgd(), draft.thingsToBring(),
				draft.mustTryFood(), draft.prices(), days);
	}

	/**
	 * Looks up every distinct stop name at the same time (a few at once), instead of one after another: each
	 * Google search takes a moment, and a plan has 10-20 stops. Each name is looked up once, so the same place
	 * on two days never races to be saved twice.
	 */
	private Map<String, PlaceCacheEntity> lookupAll(PlanRequest request, AiPlanDraft draft) {
		Set<String> names = new LinkedHashSet<>();
		for (AiPlanDraft.Day day : draft.days()) {
			if (day != null && day.stops() != null) {
				day.stops().stream()
						.filter(stop -> stop != null && stop.name() != null && !stop.name().isBlank())
						.forEach(stop -> names.add(stop.name()));
			}
		}
		Map<String, PlaceCacheEntity> found = new HashMap<>();
		if (names.isEmpty()) {
			return found;
		}
		try (ExecutorService pool = Executors.newFixedThreadPool(Math.min(PARALLEL_LOOKUPS, names.size()))) {
			Map<String, Future<PlaceCacheEntity>> pending = new LinkedHashMap<>();
			for (String name : names) {
				pending.put(name, pool.submit(() -> lookup(name, request)));
			}
			for (Map.Entry<String, Future<PlaceCacheEntity>> e : pending.entrySet()) {
				found.put(e.getKey(), e.getValue().get());
			}
		}
		catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw new PlanGenerationException("Google Places lookup failed", e.getCause());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new PlanGenerationException("Google Places lookup was interrupted", e);
		}
		return found;
	}

	/**
	 * Keeps the day's real, open places. A place already used earlier in the trip is dropped, even under another
	 * name (Google gives both the same ID), unless it is the only place left that day.
	 */
	private AiPlanDraft.Day verifyDay(AiPlanDraft.Day day, Map<String, PlaceCacheEntity> places, Set<String> used) {
		LocalDate date = parseDate(day.date());
		List<AiPlanDraft.Stop> kept = new ArrayList<>();
		AiPlanDraft.Stop firstRepeat = null;
		for (AiPlanDraft.Stop stop : day.stops()) {
			if (stop == null || stop.name() == null || stop.name().isBlank()) {
				kept.add(stop); // the validator reports these
				continue;
			}
			PlaceCacheEntity place = places.get(stop.name());
			String dropReason = dropReason(place, date);
			if (dropReason != null) {
				log.info("Dropped '{}' on {}: {}", stop.name(), day.date(), dropReason);
				continue;
			}
			String hours = date == null ? null : hoursOn(place, date.getDayOfWeek());
			AiPlanDraft.Stop checked = new AiPlanDraft.Stop(place.getName(), stop.arriveAt(),
					hours != null ? hours : stop.openingHours(), stop.entryFeeLocal(), stop.limits(),
					place.getLatitude(), place.getLongitude(),
					place.getPhotoName() == null ? null : place.getGooglePlaceId(), place.getPhotoCredit());
			if (place.getGooglePlaceId() != null && !used.add(place.getGooglePlaceId())) {
				log.info("Dropped '{}' on {}: already in the plan", stop.name(), day.date());
				firstRepeat = firstRepeat == null ? checked : firstRepeat;
				continue;
			}
			kept.add(checked);
		}
		if (kept.isEmpty() && firstRepeat != null) {
			kept.add(firstRepeat); // a day needs at least one place
		}
		return new AiPlanDraft.Day(day.dayNumber(), day.date(), day.weatherSummary(), day.minTempC(),
				day.maxTempC(), kept);
	}

	@Override
	public boolean canVerify() {
		return google.isWorking();
	}

	@Override
	public Stay locateStay(PlanRequest request) {
		if (!request.hasStay()) {
			return null;
		}
		String requested = request.stayAt().trim();
		if (!google.isConfigured()) {
			return new Stay(requested, false, null, null, null);
		}
		PlaceCacheEntity place = lookup(requested, request);
		if (!place.isFound() || place.getLatitude() == null) {
			log.info("Could not find stay '{}' in {}", requested, request.city());
			return new Stay(requested, false, null, null, null);
		}
		return new Stay(requested, true, place.getName(), place.getLatitude(), place.getLongitude());
	}

	/** Why a place must be dropped, or null to keep it. */
	static String dropReason(PlaceCacheEntity place, LocalDate date) {
		if (!place.isFound()) {
			return "not found on Google Places";
		}
		if ("CLOSED_PERMANENTLY".equals(place.getBusinessStatus())) {
			return "permanently closed";
		}
		if ("CLOSED_TEMPORARILY".equals(place.getBusinessStatus())) {
			return "temporarily closed";
		}
		if (date != null && place.getOpenDays() != null
				&& !openDayNumbers(place.getOpenDays()).contains(googleDay(date.getDayOfWeek()))) {
			return "closed on " + date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
		}
		return null;
	}

	/** Thrown when a place isn't cached and today's Google calls for it are used up. */
	public static class GoogleCapReached extends RuntimeException {
		GoogleCapReached() {
			super("Today's Google lookups of this kind are used up");
		}
	}

	/**
	 * One place the traveller typed (e.g. a stop they add), looked up the same way as plan stops and with the same
	 * cache. mayAskGoogle is asked only when Google really has to be called (a paid lookup); if it says no,
	 * {@link GoogleCapReached} is thrown. Throws PlanGenerationException if Google fails.
	 */
	public PlaceCacheEntity findOne(String name, PlanRequest request, BooleanSupplier mayAskGoogle) {
		return lookup(name, request, mayAskGoogle);
	}

	public boolean isConfigured() {
		return google.isConfigured();
	}

	private PlaceCacheEntity lookup(String name, PlanRequest request) {
		return lookup(name, request, () -> true);
	}

	private PlaceCacheEntity lookup(String name, PlanRequest request, BooleanSupplier mayAskGoogle) {
		String query = name.trim() + ", " + request.city().trim() + ", " + request.country().trim();
		String key = query.toLowerCase(Locale.ROOT);
		Optional<PlaceCacheEntity> cached = cache.findByQueryKey(key);
		// entries saved before we stored map locations or photos are refreshed once
		boolean outdated = cached.isPresent() && cached.get().isFound()
				&& (cached.get().getLatitude() == null || !cached.get().isPhotoChecked());
		if (cached.isPresent() && !outdated
				&& cached.get().getFetchedAt().isAfter(OffsetDateTime.now().minusDays(cacheDays))) {
			return cached.get();
		}

		if (!mayAskGoogle.getAsBoolean()) {
			throw new GoogleCapReached();
		}
		Optional<GooglePlace> result;
		try {
			result = google.searchText(query);
		}
		catch (RestClientException e) {
			throw new PlanGenerationException("Google Places lookup failed for '" + query + "'", e);
		}

		PlaceCacheEntity entry = cached.orElseGet(() -> new PlaceCacheEntity(key));
		OffsetDateTime now = OffsetDateTime.now();
		if (result.isEmpty()) {
			entry.update(false, null, null, null, null, null, null, null, null, null, null, null, now);
		}
		else {
			GooglePlace p = result.get();
			GooglePlace.OpeningHours hours = p.regularOpeningHours();
			entry.update(true, p.id(),
					p.displayName() != null && p.displayName().text() != null ? p.displayName().text() : name.trim(),
					p.formattedAddress(), p.businessStatus(), openDays(hours),
					hours == null || hours.weekdayDescriptions() == null ? null
							: String.join("\n", hours.weekdayDescriptions()),
					p.googleMapsUri(),
					p.location() == null ? null : p.location().latitude(),
					p.location() == null ? null : p.location().longitude(),
					firstPhoto(p).map(GooglePlace.Photo::name).orElse(null),
					firstPhoto(p).map(GooglePlaceVerifier::credit).orElse(null), now);
		}
		return cache.save(entry);
	}

	private static Optional<GooglePlace.Photo> firstPhoto(GooglePlace place) {
		return place.photos() == null ? Optional.empty()
				: place.photos().stream().filter(p -> p != null && p.name() != null).findFirst();
	}

	/** "Photo: Jane Doe" style credit from Google's author list, or "Google Maps" if none is given. */
	static String credit(GooglePlace.Photo photo) {
		if (photo.authorAttributions() == null) {
			return "Google Maps";
		}
		String names = photo.authorAttributions().stream()
				.map(GooglePlace.Author::displayName)
				.filter(n -> n != null && !n.isBlank())
				.collect(Collectors.joining(", "));
		return names.isBlank() ? "Google Maps" : names;
	}

	/** Google day numbers (0 = Sunday) the place opens, "0,1,2,3,4,5,6" if open 24/7, null if unknown. */
	static String openDays(GooglePlace.OpeningHours hours) {
		if (hours == null || hours.periods() == null || hours.periods().isEmpty()) {
			return null;
		}
		if (hours.periods().stream().anyMatch(p -> p.open() != null && p.close() == null)) {
			return "0,1,2,3,4,5,6";
		}
		return hours.periods().stream()
				.filter(p -> p.open() != null)
				.map(p -> p.open().day())
				.collect(Collectors.toCollection(TreeSet::new))
				.stream().map(String::valueOf).collect(Collectors.joining(","));
	}

	/** Google's hours text for that weekday, without the "Monday: " prefix, or null if unknown. */
	static String hoursOn(PlaceCacheEntity place, DayOfWeek day) {
		if (place.getWeekdayHours() == null) {
			return null;
		}
		String[] lines = place.getWeekdayHours().split("\n");
		if (lines.length != 7) {
			return null;
		}
		String line = lines[day.getValue() - 1]; // Google lists Monday first
		int colon = line.indexOf(": ");
		return colon >= 0 ? line.substring(colon + 2).trim() : line.trim();
	}

	static int googleDay(DayOfWeek day) {
		return day.getValue() % 7; // Java: Monday=1..Sunday=7, Google: Sunday=0..Saturday=6
	}

	private static List<Integer> openDayNumbers(String openDays) {
		return Arrays.stream(openDays.split(",")).map(String::trim).filter(s -> !s.isEmpty())
				.map(Integer::valueOf).toList();
	}

	private static LocalDate parseDate(String date) {
		try {
			return date == null ? null : LocalDate.parse(date);
		}
		catch (DateTimeParseException e) {
			return null; // the validator reports bad dates
		}
	}
}
