package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.PlaceCacheEntity;
import com.tripmate.tripmate_backend.repository.PlaceCacheRepository;
import com.tripmate.tripmate_backend.service.impl.PlacePhotos.Status;

/** Fake Google and database: never calls (or pays for) anything real. */
class PlacePhotosTest {

	private final PlaceCacheRepository places = mock(PlaceCacheRepository.class);
	private final GooglePlacesClient google = mock(GooglePlacesClient.class);
	private final MovableClock clock = new MovableClock(Instant.parse("2026-12-08T10:00:00Z"));
	private final PlacePhotos photos = new PlacePhotos(places, google, 2, clock);

	@BeforeEach
	void defaults() {
		PlaceCacheEntity gion = mock(PlaceCacheEntity.class);
		when(gion.getPhotoName()).thenReturn("places/id-Gion/photos/expired");
		when(gion.getPhotoCredit()).thenReturn("Old Credit");
		when(places.findFirstByGooglePlaceIdAndPhotoNameNotNull("id-Gion")).thenReturn(Optional.of(gion));
		when(places.findFirstByGooglePlaceIdAndPhotoNameNotNull("id-Unknown")).thenReturn(Optional.empty());
		when(google.isConfigured()).thenReturn(true);
		when(google.currentPhoto("id-Gion")).thenReturn(Optional.of(new GooglePlace.Photo(
				"places/id-Gion/photos/fresh", 4032, 3024, List.of(new GooglePlace.Author("Jane Doe", null)))));
		when(google.photoUrl("places/id-Gion/photos/fresh", PlacePhotos.PHOTO_WIDTH_PX))
				.thenReturn(Optional.of("https://photos.example/gion.jpg"));
	}

	@Test
	void givesAFreshLinkAndReusesItForAFewMinutes() {
		assertThat(photos.photoFor("id-Gion"))
				.isEqualTo(new PlacePhotos.Result(Status.FOUND, "https://photos.example/gion.jpg", "Jane Doe"));
		clock.now = clock.now.plusSeconds(60);
		photos.photoFor("id-Gion");
		verify(google, times(1)).photoUrl(anyString(), anyInt());

		clock.now = clock.now.plus(PlacePhotos.REUSE_FOR);
		photos.photoFor("id-Gion");
		verify(google, times(2)).photoUrl(anyString(), anyInt());
	}

	@Test
	void usesGooglesCurrentPhotoNotTheStoredExpiredOne() {
		photos.photoFor("id-Gion");
		verify(google).photoUrl("places/id-Gion/photos/fresh", PlacePhotos.PHOTO_WIDTH_PX);
		verify(google, never()).photoUrl(eq("places/id-Gion/photos/expired"), anyInt());
	}

	@Test
	void noPhotoWhenGoogleNoLongerHasOneOrRefuses() {
		when(google.currentPhoto("id-Gion")).thenReturn(Optional.empty());
		assertThat(photos.photoFor("id-Gion").status()).isEqualTo(Status.NO_PHOTO);
		verify(google, never()).photoUrl(anyString(), anyInt());

		when(google.currentPhoto("id-Gion")).thenThrow(new RestClientException("400 Bad Request"));
		assertThat(photos.photoFor("id-Gion").status()).isEqualTo(Status.NO_PHOTO);
	}

	@Test
	void onlyPlacesWeCheckedAreServed() {
		assertThat(photos.photoFor("id-Unknown").status()).isEqualTo(Status.NO_PHOTO);
		verify(google, never()).currentPhoto(anyString());
		verify(google, never()).photoUrl(anyString(), anyInt());
	}

	@Test
	void dailyCapStopsGoogleCallsUntilTomorrow() {
		photos.photoFor("id-Gion");
		clock.now = clock.now.plus(PlacePhotos.REUSE_FOR).plusSeconds(1);
		photos.photoFor("id-Gion");
		clock.now = clock.now.plus(PlacePhotos.REUSE_FOR).plusSeconds(1);
		assertThat(photos.photoFor("id-Gion").status()).isEqualTo(Status.DAILY_LIMIT); // cap is 2 in this test

		clock.now = Instant.parse("2026-12-09T00:00:01Z");
		assertThat(photos.photoFor("id-Gion").status()).isEqualTo(Status.FOUND);
	}

	private static final class MovableClock extends Clock {
		Instant now;

		MovableClock(Instant now) {
			this.now = now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}
}
