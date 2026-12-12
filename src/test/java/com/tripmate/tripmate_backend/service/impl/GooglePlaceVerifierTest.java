package com.tripmate.tripmate_backend.service.impl;

import static com.tripmate.tripmate_backend.service.impl.TestDrafts.KYOTO_2_DAYS;
import static com.tripmate.tripmate_backend.service.impl.TestDrafts.day;
import static com.tripmate.tripmate_backend.service.impl.TestDrafts.draft;
import static com.tripmate.tripmate_backend.service.impl.TestDrafts.stop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.PlaceCacheEntity;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.repository.PlaceCacheRepository;

class GooglePlaceVerifierTest {

	// 2026-11-02 is a Monday (Google day 1), 2026-11-03 a Tuesday (Google day 2)
	private static final List<String> HOURS = List.of("Monday: 6:00 AM – 6:00 PM", "Tuesday: 6:00 AM – 6:00 PM",
			"Wednesday: 6:00 AM – 6:00 PM", "Thursday: 6:00 AM – 6:00 PM", "Friday: 6:00 AM – 6:00 PM",
			"Saturday: 6:00 AM – 6:00 PM", "Sunday: 6:00 AM – 6:00 PM");

	private final GooglePlacesClient google = mock(GooglePlacesClient.class);
	private final PlaceCacheRepository cache = mock(PlaceCacheRepository.class);
	private GooglePlaceVerifier verifier;

	@BeforeEach
	void setUp() {
		when(google.isConfigured()).thenReturn(true);
		when(cache.findByQueryKey(anyString())).thenReturn(Optional.empty());
		when(cache.save(any())).thenAnswer(call -> call.getArgument(0));
		verifier = new GooglePlaceVerifier(google, cache, 30);
	}

	private static GooglePlace place(String name, String status, int... openDays) {
		List<GooglePlace.Period> periods = java.util.Arrays.stream(openDays)
				.mapToObj(d -> new GooglePlace.Period(new GooglePlace.Point(d, 6, 0), new GooglePlace.Point(d, 18, 0)))
				.toList();
		return new GooglePlace("id-" + name, new GooglePlace.DisplayName(name), "Kyoto", status,
				new GooglePlace.OpeningHours(periods, HOURS), "https://maps.google.com/?q=" + name,
				new GooglePlace.LatLng(34.99, 135.78),
				List.of(new GooglePlace.Photo("places/id-" + name + "/photos/p1", 4000, 3000,
						List.of(new GooglePlace.Author("Jane Doe", "https://maps.google.com/contrib/1")))));
	}

	private void google(String query, GooglePlace result) {
		when(google.searchText(query)).thenReturn(Optional.ofNullable(result));
	}

	private List<String> stopNames(AiPlanDraft draft, int day) {
		return draft.days().get(day).stops().stream().map(AiPlanDraft.Stop::name).toList();
	}

	@Test
	void keepsRealOpenPlacesWithGoogleNameAndHours() {
		google("kiyomizu temple, Kyoto, Japan", place("Kiyomizu-dera", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("kiyomizu temple", "08:30", 500)))));

		AiPlanDraft out = verifier.verify(KYOTO_2_DAYS, in);

		AiPlanDraft.Stop kept = out.days().get(0).stops().get(0);
		assertThat(kept.name()).isEqualTo("Kiyomizu-dera");
		assertThat(kept.openingHours()).isEqualTo("6:00 AM – 6:00 PM");
		assertThat(kept.entryFeeLocal()).isEqualTo(500); // fees stay AI estimates
		assertThat(kept.arriveAt()).isEqualTo("08:30");
		assertThat(kept.latitude()).isEqualTo(34.99); // map location from Google, for distances
		assertThat(kept.longitude()).isEqualTo(135.78);
		assertThat(kept.photoPlaceId()).isEqualTo("id-Kiyomizu-dera"); // the photo itself is fetched only on a tap
		assertThat(kept.photoCredit()).isEqualTo("Jane Doe");
	}

	@Test
	void dropsPlacesNotFoundClosedForGoodOrClosedThatDay() {
		google("Gion, Kyoto, Japan", place("Gion", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		google("Made Up Museum, Kyoto, Japan", null);
		google("Old Cafe, Kyoto, Japan", place("Old Cafe", "CLOSED_PERMANENTLY", 1));
		google("Kyoto National Museum, Kyoto, Japan", place("Kyoto National Museum", "OPERATIONAL", 2, 3, 4, 5, 6, 0)); // closed Mondays
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(
				stop("Gion", "09:00", 0), stop("Made Up Museum", "10:00", 100),
				stop("Old Cafe", "11:00", 0), stop("Kyoto National Museum", "13:00", 700)))));

		AiPlanDraft out = verifier.verify(KYOTO_2_DAYS, in);

		assertThat(stopNames(out, 0)).containsExactly("Gion");
	}

	@Test
	void looksUpPlacesAtTheSameTime() {
		// Each fake search waits until 3 searches are running at once; one-by-one lookups would never get there
		java.util.concurrent.CountDownLatch allStarted = new java.util.concurrent.CountDownLatch(3);
		when(google.searchText(anyString())).thenAnswer(call -> {
			allStarted.countDown();
			if (!allStarted.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
				throw new AssertionError("lookups ran one after another");
			}
			return Optional.of(place(call.getArgument(0, String.class).split(",")[0], "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		});
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(
				stop("Gion", "09:00", 0), stop("Nishiki Market", "11:00", 0), stop("Kinkaku-ji", "14:00", 500)))));

		assertThat(stopNames(verifier.verify(KYOTO_2_DAYS, in), 0))
				.containsExactly("Gion", "Nishiki Market", "Kinkaku-ji"); // order kept
	}

	@Test
	void samePlaceTwiceIsLookedUpOnceAndKeptOnlyWhereItIsTheDaysOnlyPlace() {
		google("Gion, Kyoto, Japan", place("Gion", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("Gion", "09:00", 0))),
				day(2, "2026-11-03", List.of(stop("Gion", "18:00", 0)))));

		AiPlanDraft out = verifier.verify(KYOTO_2_DAYS, in);

		assertThat(stopNames(out, 0)).containsExactly("Gion");
		assertThat(stopNames(out, 1)).containsExactly("Gion"); // a day needs at least one place
		verify(google, org.mockito.Mockito.times(1)).searchText("Gion, Kyoto, Japan");
		verify(cache, org.mockito.Mockito.times(1)).save(any());
	}

	@Test
	void placeAlreadyInTheTripIsDroppedEvenUnderAnotherName() {
		// From a real low-effort Phuket plan: Promthep Cape on day 1, "Laem Phromthep sunset area" on day 2,
		// and Naka Market twice on one day. Google gives each pair the same place.
		GooglePlace cape = place("Promthep Cape", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6);
		google("Promthep Cape, Kyoto, Japan", cape);
		google("Laem Phromthep sunset area, Kyoto, Japan", cape);
		google("Naka Market, Kyoto, Japan", place("Naka Market", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		google("Rawai Beach, Kyoto, Japan", place("Rawai Beach", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("Promthep Cape", "17:30", 0))),
				day(2, "2026-11-03", List.of(stop("Naka Market", "09:00", 0), stop("Rawai Beach", "11:00", 0),
						stop("Laem Phromthep sunset area", "17:30", 0), stop("Naka Market", "16:00", 0)))));

		AiPlanDraft out = verifier.verify(KYOTO_2_DAYS, in);

		assertThat(stopNames(out, 0)).containsExactly("Promthep Cape");
		assertThat(stopNames(out, 1)).containsExactly("Naka Market", "Rawai Beach");
	}

	@Test
	void googleFailureStillStopsThePlan() {
		when(google.searchText(anyString())).thenThrow(new org.springframework.web.client.RestClientException("403"));
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("Gion", "09:00", 0), stop("Nishiki", "11:00", 0)))));

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> verifier.verify(KYOTO_2_DAYS, in))
				.isInstanceOf(com.tripmate.tripmate_backend.service.PlanGenerationException.class)
				.hasMessageContaining("Google Places lookup failed");
	}

	@Test
	void usesFreshCacheInsteadOfCallingGoogle() {
		PlaceCacheEntity cached = new PlaceCacheEntity("gion, kyoto, japan");
		cached.update(true, "id", "Gion", "Kyoto", "OPERATIONAL", null, null, null, 35.0, 135.77, null, null,
				OffsetDateTime.now().minusDays(1));
		when(cache.findByQueryKey("gion, kyoto, japan")).thenReturn(Optional.of(cached));
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("Gion", "09:00", 0)))));

		AiPlanDraft out = verifier.verify(KYOTO_2_DAYS, in);

		assertThat(stopNames(out, 0)).containsExactly("Gion");
		assertThat(out.days().get(0).stops().get(0).openingHours()).isEqualTo("09:00–17:00"); // hours unknown: AI's kept
		verify(google, never()).searchText(anyString());
	}

	@Test
	void refreshesCacheOlderThanLimit() {
		PlaceCacheEntity old = new PlaceCacheEntity("gion, kyoto, japan");
		old.update(true, "id", "Gion", "Kyoto", "OPERATIONAL", null, null, null, 35.0, 135.77, null, null,
				OffsetDateTime.now().minusDays(31));
		when(cache.findByQueryKey("gion, kyoto, japan")).thenReturn(Optional.of(old));
		google("Gion, Kyoto, Japan", null);
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("Gion", "09:00", 0)))));

		AiPlanDraft out = verifier.verify(KYOTO_2_DAYS, in);

		assertThat(stopNames(out, 0)).isEmpty();
	}

	@Test
	void withoutApiKeyReturnsDraftUnchanged() {
		when(google.isConfigured()).thenReturn(false);
		AiPlanDraft in = TestDrafts.validKyoto();

		assertThat(new GooglePlaceVerifier(google, cache, 30).verify(KYOTO_2_DAYS, in)).isSameAs(in);
		verify(google, never()).searchText(anyString());
	}

	@Test
	void plansNeverAskGoogleForPhotoLinks() {
		google("Gion, Kyoto, Japan", place("Gion", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		AiPlanDraft in = draft(List.of(day(1, "2026-11-02", List.of(stop("Gion", "09:00", 0)))));

		AiPlanDraft.Stop kept = verifier.verify(KYOTO_2_DAYS, in).days().get(0).stops().get(0);

		assertThat(kept.name()).isEqualTo("Gion");
		assertThat(kept.photoPlaceId()).isEqualTo("id-Gion");
		verify(google, never()).photoUrl(anyString(), org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void creditFallsBackToGoogleMaps() {
		assertThat(GooglePlaceVerifier.credit(new GooglePlace.Photo("p", 1, 1, null))).isEqualTo("Google Maps");
		assertThat(GooglePlaceVerifier.credit(new GooglePlace.Photo("p", 1, 1,
				List.of(new GooglePlace.Author("A", null), new GooglePlace.Author("B", null))))).isEqualTo("A, B");
	}

	@Test
	void locatesTheStayOnGoogle() {
		google("Hotel Granvia, Kyoto, Japan", place("Hotel Granvia Kyoto", "OPERATIONAL", 0, 1, 2, 3, 4, 5, 6));
		PlanRequest staying = new PlanRequest("Japan", "Kyoto", KYOTO_2_DAYS.startDate(), KYOTO_2_DAYS.endDate(),
				null, null, null, " Hotel Granvia ");

		TripPlan.Stay stay = verifier.locateStay(staying);

		assertThat(stay.found()).isTrue();
		assertThat(stay.requested()).isEqualTo("Hotel Granvia");
		assertThat(stay.name()).isEqualTo("Hotel Granvia Kyoto");
		assertThat(stay.latitude()).isEqualTo(34.99);
	}

	@Test
	void stayNotFoundNoStayAndNoKey() {
		google("Nowhere Inn, Kyoto, Japan", null);
		PlanRequest nowhere = new PlanRequest("Japan", "Kyoto", KYOTO_2_DAYS.startDate(), KYOTO_2_DAYS.endDate(),
				null, null, null, "Nowhere Inn");

		assertThat(verifier.locateStay(nowhere).found()).isFalse();
		assertThat(verifier.locateStay(KYOTO_2_DAYS)).isNull(); // no stay given

		when(google.isConfigured()).thenReturn(false);
		assertThat(new GooglePlaceVerifier(google, cache, 30).locateStay(nowhere).found()).isFalse();
	}

	@Test
	void openDaysAndHoursHelpers() {
		GooglePlace.OpeningHours allDay = new GooglePlace.OpeningHours(
				List.of(new GooglePlace.Period(new GooglePlace.Point(0, 0, 0), null)), null);
		assertThat(GooglePlaceVerifier.openDays(allDay)).isEqualTo("0,1,2,3,4,5,6");
		assertThat(GooglePlaceVerifier.openDays(null)).isNull();
		assertThat(GooglePlaceVerifier.googleDay(DayOfWeek.SUNDAY)).isZero();
		assertThat(GooglePlaceVerifier.googleDay(DayOfWeek.MONDAY)).isEqualTo(1);
	}
}
