package com.tripmate.tripmate_backend.service.impl;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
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
		List<AiPlanDraft.Day> days = new ArrayList<>();
		for (AiPlanDraft.Day day : draft.days()) {
			days.add(day == null || day.stops() == null ? day : verifyDay(request, day));
		}
		return new AiPlanDraft(draft.localCurrency(), draft.approxRateToSgd(), draft.thingsToBring(),
				draft.mustTryFood(), draft.prices(), days);
	}

	private AiPlanDraft.Day verifyDay(PlanRequest request, AiPlanDraft.Day day) {
		LocalDate date = parseDate(day.date());
		List<AiPlanDraft.Stop> kept = new ArrayList<>();
		for (AiPlanDraft.Stop stop : day.stops()) {
			if (stop == null || stop.name() == null || stop.name().isBlank()) {
				kept.add(stop); // the validator reports these
				continue;
			}
			PlaceCacheEntity place = lookup(stop.name(), request);
			String dropReason = dropReason(place, date);
			if (dropReason != null) {
				log.info("Dropped '{}' on {}: {}", stop.name(), day.date(), dropReason);
				continue;
			}
			String hours = date == null ? null : hoursOn(place, date.getDayOfWeek());
			kept.add(new AiPlanDraft.Stop(place.getName(), stop.arriveAt(),
					hours != null ? hours : stop.openingHours(), stop.entryFeeLocal(), stop.limits(),
					place.getLatitude(), place.getLongitude(), photoUrl(place), place.getPhotoCredit()));
		}
		return new AiPlanDraft.Day(day.dayNumber(), day.date(), day.weatherSummary(), day.minTempC(),
				day.maxTempC(), kept);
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

	private PlaceCacheEntity lookup(String name, PlanRequest request) {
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

	/** Width of the photo the app shows (Google scales it down to this). */
	static final int PHOTO_WIDTH_PX = 800;

	/** A fresh temporary link for the place's photo, or null if it has none or Google fails (the plan still works). */
	private String photoUrl(PlaceCacheEntity place) {
		if (place.getPhotoName() == null) {
			return null;
		}
		try {
			return google.photoUrl(place.getPhotoName(), PHOTO_WIDTH_PX).orElse(null);
		}
		catch (RestClientException e) {
			log.warn("Photo for '{}' unavailable: {}", place.getName(), e.getMessage());
			return null;
		}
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
