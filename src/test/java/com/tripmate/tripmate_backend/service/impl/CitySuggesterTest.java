package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.model.CitySuggestion;
import com.tripmate.tripmate_backend.model.OpenMeteo;

class CitySuggesterTest {

	private static OpenMeteo.Match match(String name, String country, String code, Long population) {
		return new OpenMeteo.Match(name, country, "Region", code, population);
	}

	@Test
	void keepsOnlyCitiesBiggestFirstWithoutRepeats() {
		List<CitySuggestion> best = CitySuggester.best(List.of(
				match("Chiang Mai", "Thailand", "PPLA", 127_240L),
				match("Chiang Mai International Airport", "Thailand", "AIRP", null),
				match("Chiang Mai", "Thailand", "PPL", 500L),
				match("Chiang Mai", "Laos", "PPL", null),
				match("Chiang Mai River", "Thailand", "STM", null)), "Chiang");

		assertThat(best).extracting(CitySuggestion::city, CitySuggestion::country).containsExactly(
				org.assertj.core.groups.Tuple.tuple("Chiang Mai", "Thailand"),
				org.assertj.core.groups.Tuple.tuple("Chiang Mai", "Laos"));
	}

	@Test
	void namesStartingWithTheTypedTextComeFirst() {
		List<CitySuggestion> best = CitySuggester.best(List.of(
				match("Taiyuan", "China", "PPLA", 3_400_000L), // matched through another-language name
				match("Yangon", "Myanmar", "PPLA", 4_477_638L),
				match("Yangzhou", "China", "PPLA2", 539_715L)), "yang");

		assertThat(best).extracting(CitySuggestion::city).containsExactly("Yangon", "Yangzhou", "Taiyuan");
	}

	@Test
	void givesAtMostFive() {
		List<OpenMeteo.Match> many = java.util.stream.IntStream.range(0, 12)
				.mapToObj(i -> match("Town" + i, "Japan", "PPL", (long) i)).toList();

		assertThat(CitySuggester.best(many, "Town")).hasSize(CitySuggester.MAX_SUGGESTIONS)
				.first().extracting(CitySuggestion::city).isEqualTo("Town11");
	}

	@Test
	void ignoresTooShortTextAndRemembersAnswers() {
		OpenMeteoClient openMeteo = mock(OpenMeteoClient.class);
		when(openMeteo.search("Kyot")).thenReturn(List.of(match("Kyoto", "Japan", "PPLA", 1_463_723L)));
		CitySuggester suggester = new CitySuggester(openMeteo);

		assertThat(suggester.suggest(" k ")).isEmpty();
		assertThat(suggester.suggest("Kyot")).containsExactly(new CitySuggestion("Kyoto", "Japan", "Region"));
		assertThat(suggester.suggest("  kyot ")).hasSize(1); // same text, different case and spaces: remembered
		verify(openMeteo, times(1)).search(anyString());
		verify(openMeteo, never()).search("k");
	}

	@Test
	void anEmptyListWhenOpenMeteoIsDown() {
		OpenMeteoClient openMeteo = mock(OpenMeteoClient.class);
		when(openMeteo.search(anyString())).thenThrow(new ResourceAccessException("timed out"));

		assertThat(new CitySuggester(openMeteo).suggest("Bangkok")).isEmpty();
	}

	@Test
	void readsOpenMeteosReply() {
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://geo.example/v1/search")))
				.andExpect(queryParam("name", "Yang"))
				.andRespond(withSuccess("""
						{"results": [{"name": "Yangon", "country": "Myanmar", "admin1": "Yangon Region",
						  "feature_code": "PPLA", "population": 4477638, "latitude": 16.8, "longitude": 96.2}]}""",
						MediaType.APPLICATION_JSON));

		List<CitySuggestion> suggestions = new CitySuggester(new OpenMeteoClient(builder, "https://geo.example"))
				.suggest("Yang");

		assertThat(suggestions).containsExactly(new CitySuggestion("Yangon", "Myanmar", "Yangon Region"));
	}
}
