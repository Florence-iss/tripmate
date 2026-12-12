package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.PlaceCacheEntity;
import com.tripmate.tripmate_backend.repository.PlaceCacheRepository;

/**
 * Photo links for places, fetched only when someone taps "Show photo" (each Google photo call is paid).
 * Only places we already checked are served (Google is asked for the current photo, since its photo references
 * expire), a link is reused for a few minutes, and the whole app has a daily
 * cap on Google photo calls, so this open endpoint can't be used to run up costs.
 */
@Component
public class PlacePhotos {

	private static final Logger log = LoggerFactory.getLogger(PlacePhotos.class);

	/** Width of the photo the app shows (Google scales it down to this). */
	static final int PHOTO_WIDTH_PX = 800;
	/** How long a fetched link is reused. Google's links are temporary, so keep this short. */
	static final Duration REUSE_FOR = Duration.ofMinutes(10);

	public enum Status {
		FOUND, NO_PHOTO, DAILY_LIMIT
	}

	public record Result(Status status, String photoUrl, String photoCredit) {
	}

	private record Fetched(String url, String credit, Instant at) {
	}

	private final PlaceCacheRepository places;
	private final GooglePlacesClient google;
	private final int perDay;
	private final Clock clock;
	private final Map<String, Fetched> recent = new ConcurrentHashMap<>();
	private LocalDate countDay;
	private int countToday;

	@Autowired
	public PlacePhotos(PlaceCacheRepository places, GooglePlacesClient google,
			@Value("${tripmate.photos.limit-per-day:500}") int perDay) {
		this(places, google, perDay, Clock.systemUTC());
	}

	PlacePhotos(PlaceCacheRepository places, GooglePlacesClient google, int perDay, Clock clock) {
		this.places = places;
		this.google = google;
		this.perDay = perDay;
		this.clock = clock;
	}

	public Result photoFor(String placeId) {
		Instant now = clock.instant();
		Fetched seen = recent.get(placeId);
		if (seen != null && seen.at().plus(REUSE_FOR).isAfter(now)) {
			return new Result(Status.FOUND, seen.url(), seen.credit());
		}
		Optional<PlaceCacheEntity> place = places.findFirstByGooglePlaceIdAndPhotoNameNotNull(placeId);
		if (place.isEmpty() || !google.isConfigured()) {
			return new Result(Status.NO_PHOTO, null, null);
		}
		if (!countOne(now)) {
			return new Result(Status.DAILY_LIMIT, null, null);
		}
		Optional<GooglePlace.Photo> photo;
		Optional<String> url;
		try {
			// Stored photo references expire, so ask Google for the place's current one (free), then its link
			photo = google.currentPhoto(placeId);
			url = photo.isEmpty() ? Optional.empty() : google.photoUrl(photo.get().name(), PHOTO_WIDTH_PX);
		}
		catch (RestClientException e) {
			log.warn("Photo for '{}' unavailable: {}", place.get().getName(), e.getMessage());
			return new Result(Status.NO_PHOTO, null, null);
		}
		if (url.isEmpty()) {
			return new Result(Status.NO_PHOTO, null, null);
		}
		String credit = GooglePlaceVerifier.credit(photo.get());
		if (recent.size() > 2000) {
			recent.clear(); // keep memory small; links are only reused briefly anyway
		}
		recent.put(placeId, new Fetched(url.get(), credit, now));
		return new Result(Status.FOUND, url.get(), credit);
	}

	/** Counts one Google photo call for today (UTC); false once today's cap is reached. */
	private synchronized boolean countOne(Instant now) {
		LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
		if (!today.equals(countDay)) {
			countDay = today;
			countToday = 0;
		}
		if (countToday >= perDay) {
			return false;
		}
		countToday++;
		return true;
	}
}
