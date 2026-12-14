package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;

/** Talks to a fake Google server; no real API call. */
class GooglePlacesClientTest {

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
	private final GooglePlacesClient client = new GooglePlacesClient(builder, "test-key", "https://places.example");

	@Test
	void paidCallsAreCountedByKindAndFreeOnesAreNot() {
		UsageStats stats = org.mockito.Mockito.mock(UsageStats.class);
		client.setUsageStats(stats);
		server.expect(requestTo("https://places.example/v1/places:searchText"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
		server.expect(requestTo("https://places.example/v1/places:autocomplete"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
		server.expect(requestTo("https://places.example/v1/places:searchText"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
		server.expect(requestTo("https://places.example/v1/places/abc"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

		client.searchText("Kiyomizu-dera");
		client.autocomplete("Hil", 3.1, 101.7, 50_000);
		client.searchRestaurants("Myanmar food restaurant", 3.1, 101.7, 40_000);
		client.currentPhoto("abc"); // free IDs-only Place Details: not counted

		org.mockito.Mockito.verify(stats).add(UsageStats.GOOGLE_PLACE_CHECK);
		org.mockito.Mockito.verify(stats).add(UsageStats.GOOGLE_AUTOCOMPLETE);
		org.mockito.Mockito.verify(stats).add(UsageStats.GOOGLE_RESTAURANT_SEARCH);
		org.mockito.Mockito.verifyNoMoreInteractions(stats);
		server.verify();
	}

	@Test
	void sendsTextSearchAndReadsFirstPlace() {
		server.expect(requestTo("https://places.example/v1/places:searchText"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Goog-Api-Key", "test-key"))
				.andExpect(header("X-Goog-FieldMask", GooglePlacesClient.FIELD_MASK))
				.andExpect(content().json("""
						{"textQuery": "Kiyomizu-dera, Kyoto, Japan", "languageCode": "en", "pageSize": 1}"""))
				.andRespond(withSuccess("""
						{"places": [{
						  "id": "ChIJB_vchdMIAWARujTEUIZlr2I",
						  "displayName": {"text": "Kiyomizu-dera", "languageCode": "en"},
						  "formattedAddress": "1 Chome-294 Kiyomizu, Higashiyama Ward, Kyoto",
						  "businessStatus": "OPERATIONAL",
						  "googleMapsUri": "https://maps.google.com/?cid=1",
						  "regularOpeningHours": {
						    "periods": [{"open": {"day": 1, "hour": 6, "minute": 0}, "close": {"day": 1, "hour": 18, "minute": 0}}],
						    "weekdayDescriptions": ["Monday: 6:00 AM – 6:00 PM"]
						  },
						  "location": {"latitude": 34.9949, "longitude": 135.785},
						  "photos": [{"name": "places/ChIJB/photos/AUc1", "widthPx": 4032, "heightPx": 3024,
						    "authorAttributions": [{"displayName": "Jane Doe", "uri": "https://maps.google.com/contrib/1"}]}],
						  "rating": 4.6
						}]}""", MediaType.APPLICATION_JSON));

		Optional<GooglePlace> place = client.searchText("Kiyomizu-dera, Kyoto, Japan");

		server.verify();
		assertThat(place).hasValueSatisfying(p -> {
			assertThat(p.displayName().text()).isEqualTo("Kiyomizu-dera");
			assertThat(p.businessStatus()).isEqualTo("OPERATIONAL");
			assertThat(p.regularOpeningHours().periods().get(0).open().day()).isEqualTo(1);
			assertThat(p.location().latitude()).isEqualTo(34.9949);
			assertThat(p.photos().get(0).name()).isEqualTo("places/ChIJB/photos/AUc1");
			assertThat(p.photos().get(0).authorAttributions().get(0).displayName()).isEqualTo("Jane Doe");
		});
	}

	@Test
	void photoLinkIsFetchedWithoutRedirectAndWithoutKeyInTheLink() {
		server.expect(requestTo("https://places.example/v1/places/ChIJB/photos/AUc1/media?maxWidthPx=800&skipHttpRedirect=true"))
				.andExpect(method(HttpMethod.GET))
				.andExpect(header("X-Goog-Api-Key", "test-key"))
				.andRespond(withSuccess("""
						{"name": "places/ChIJB/photos/AUc1/media", "photoUri": "https://lh3.googleusercontent.com/abc=w800"}""",
						MediaType.APPLICATION_JSON));

		Optional<String> link = client.photoUrl("places/ChIJB/photos/AUc1", 800);

		server.verify();
		assertThat(link).contains("https://lh3.googleusercontent.com/abc=w800");
		assertThat(link.get()).doesNotContain("test-key");
	}

	@Test
	void currentPhotoAsksOnlyForPhotos() {
		server.expect(requestTo("https://places.example/v1/places/ChIJB"))
				.andExpect(method(HttpMethod.GET))
				.andExpect(header("X-Goog-Api-Key", "test-key"))
				.andExpect(header("X-Goog-FieldMask", GooglePlacesClient.PHOTOS_FIELD_MASK))
				.andRespond(withSuccess("""
						{"photos": [{"name": "places/ChIJB/photos/Fresh1", "widthPx": 4032, "heightPx": 3024,
						  "authorAttributions": [{"displayName": "Jane Doe", "uri": "https://maps.google.com/x"}]}]}""",
						MediaType.APPLICATION_JSON));

		Optional<GooglePlace.Photo> photo = client.currentPhoto("ChIJB");

		server.verify();
		assertThat(photo).map(GooglePlace.Photo::name).contains("places/ChIJB/photos/Fresh1");
	}

	@Test
	void placeWithoutPhotosHasNoCurrentPhoto() {
		server.expect(requestTo("https://places.example/v1/places/ChIJB"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

		assertThat(client.currentPhoto("ChIJB")).isEmpty();
	}

	@Test
	void aRefusedPhotoDoesNotPauseAiPlans() {
		// What Render logged on 2026-12-12 for an expired photo reference
		server.expect(requestTo("https://places.example/v1/places/ChIJB/photos/Old1/media?maxWidthPx=800&skipHttpRedirect=true"))
				.andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""
						{"error": {"code": 400, "message": "The photo resource in the request is invalid.",
						  "status": "INVALID_ARGUMENT"}}"""));

		assertThatThrownBy(() -> client.photoUrl("places/ChIJB/photos/Old1", 800))
				.isInstanceOf(RestClientException.class);
		assertThat(client.isWorking()).isTrue();
	}

	@Test
	void emptyResponseMeansNotFound() {
		server.expect(requestTo("https://places.example/v1/places:searchText"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

		assertThat(client.searchText("Atlantis Museum, Kyoto, Japan")).isEmpty();
	}

	@Test
	void afterGoogleRefusesItPausesThenRechecksWithAFreeSearch() {
		MovableClock clock = new MovableClock(Instant.parse("2026-12-12T03:39:00Z"));
		RestClient.Builder b = RestClient.builder();
		MockRestServiceServer google = MockRestServiceServer.bindTo(b).build();
		GooglePlacesClient c = new GooglePlacesClient(b, "test-key", "https://places.example", clock);
		assertThat(c.isWorking()).isTrue();

		// What Render logged on 2026-12-12: 403 "The caller does not have permission"
		google.expect(requestTo("https://places.example/v1/places:searchText"))
				.andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body("""
						{"error": {"code": 403, "message": "The caller does not have permission",
						  "status": "PERMISSION_DENIED"}}"""));
		assertThatThrownBy(() -> c.searchText("Wat Phra Singh, Chiang Mai, Thailand"))
				.isInstanceOf(RestClientException.class);
		google.verify();

		clock.now = clock.now.plusSeconds(60);
		assertThat(c.isWorking()).isFalse(); // answered without calling Google

		clock.now = clock.now.plus(GooglePlacesClient.RECHECK_AFTER);
		google.reset();
		google.expect(requestTo("https://places.example/v1/places:searchText"))
				.andExpect(header("X-Goog-FieldMask", GooglePlacesClient.PROBE_FIELD_MASK))
				.andRespond(withSuccess("{\"places\": [{\"id\": \"ChIJ\"}]}", MediaType.APPLICATION_JSON));
		assertThat(c.isWorking()).isTrue();
		google.verify();
	}

	@Test
	void autocompleteAsksOnlyNearTheCityAndKeepsPlaceHints() {
		server.expect(requestTo("https://places.example/v1/places:autocomplete"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Goog-Api-Key", "test-key"))
				.andExpect(content().json("""
						{"input": "hilton", "languageCode": "en",
						 "locationRestriction": {"circle": {"center": {"latitude": 3.14, "longitude": 101.69}, "radius": 50000}}}"""))
				.andRespond(withSuccess("""
						{"suggestions": [
						  {"placePrediction": {"placeId": "ChIJ1", "text": {"text": "Hilton Kuala Lumpur, Jalan Stesen Sentral"},
						    "structuredFormat": {"mainText": {"text": "Hilton Kuala Lumpur"},
						                         "secondaryText": {"text": "Jalan Stesen Sentral, Kuala Lumpur"}}}},
						  {"queryPrediction": {"text": {"text": "hilton hotels"}}}
						]}""", MediaType.APPLICATION_JSON));

		var found = client.autocomplete("hilton", 3.14, 101.69, 50_000);

		server.verify();
		assertThat(found).hasSize(1); // the search-term suggestion isn't a place
		assertThat(found.get(0).structuredFormat().mainText().text()).isEqualTo("Hilton Kuala Lumpur");
		assertThat(found.get(0).structuredFormat().secondaryText().text()).isEqualTo("Jalan Stesen Sentral, Kuala Lumpur");
	}

	@Test
	void restaurantSearchAsksForRatingsNearTheCity() {
		server.expect(requestTo("https://places.example/v1/places:searchText"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Goog-FieldMask", GooglePlacesClient.FOOD_FIELD_MASK))
				.andExpect(content().json("""
						{"textQuery": "Myanmar food restaurant", "languageCode": "en", "pageSize": 10,
						 "includedType": "restaurant",
						 "locationBias": {"circle": {"center": {"latitude": 3.14, "longitude": 101.69}, "radius": 30000}}}"""))
				.andRespond(withSuccess("""
						{"places": [{"id": "r1", "displayName": {"text": "Yangon Kitchen"}, "rating": 4.6,
						  "userRatingCount": 120, "location": {"latitude": 3.15, "longitude": 101.7}}]}""",
						MediaType.APPLICATION_JSON));

		var found = client.searchRestaurants("Myanmar food restaurant", 3.14, 101.69, 30_000);

		server.verify();
		assertThat(found).singleElement().satisfies(p -> {
			assertThat(p.rating()).isEqualTo(4.6);
			assertThat(p.userRatingCount()).isEqualTo(120);
		});
	}

	@Test
	void noKeyMeansNothingToPause() {
		RestClient.Builder b = RestClient.builder();
		MockRestServiceServer google = MockRestServiceServer.bindTo(b).build();
		google.expect(never(), requestTo("https://places.example/v1/places:searchText"));

		assertThat(new GooglePlacesClient(b, "", "https://places.example").isWorking()).isTrue();
		google.verify();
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
