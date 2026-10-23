package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.GooglePlace;

/** Talks to a fake Google server; no real API call. */
class GooglePlacesClientTest {

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
	private final GooglePlacesClient client = new GooglePlacesClient(builder, "test-key", "https://places.example");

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
	void emptyResponseMeansNotFound() {
		server.expect(requestTo("https://places.example/v1/places:searchText"))
				.andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

		assertThat(client.searchText("Atlantis Museum, Kyoto, Japan")).isEmpty();
	}
}
