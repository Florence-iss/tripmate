package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.OpenMeteo;
import com.tripmate.tripmate_backend.model.PlaceSuggestion;

/** Fake Google, Open-Meteo and database counter: never calls (or pays for) anything real. */
class PlaceSuggesterTest {

	private final GooglePlacesClient google = mock(GooglePlacesClient.class);
	private final OpenMeteoClient openMeteo = mock(OpenMeteoClient.class);
	private final GoogleDailyUsage usage = mock(GoogleDailyUsage.class);
	private final PlaceSuggester suggester = new PlaceSuggester(google, new CityCentres(openMeteo), usage, 300);

	private static GooglePlace.PlacePrediction prediction(String name, String address) {
		return new GooglePlace.PlacePrediction("id-" + name, new GooglePlace.Text(name + ", " + address),
				new GooglePlace.StructuredFormat(new GooglePlace.Text(name), new GooglePlace.Text(address)));
	}

	@BeforeEach
	void defaults() {
		when(google.isConfigured()).thenReturn(true);
		when(openMeteo.findCity("Kuala Lumpur", "Malaysia"))
				.thenReturn(Optional.of(new OpenMeteo.Place("Kuala Lumpur", "Malaysia", 3.14, 101.69)));
		when(usage.countOne(PlaceSuggester.USAGE_KIND, 300)).thenReturn(true);
		when(google.autocomplete("hilton", 3.14, 101.69, PlaceSuggester.RADIUS_METERS)).thenReturn(List.of(
				prediction("Hilton Kuala Lumpur", "Jalan Stesen Sentral, Kuala Lumpur"),
				prediction("DoubleTree by Hilton", "Jalan Ampang, Kuala Lumpur")));
	}

	@Test
	void suggestsPlacesNearTheCityWithTheirAddress() {
		List<PlaceSuggestion> found = suggester.suggest("  hilton ", "Kuala Lumpur", "Malaysia");

		assertThat(found).containsExactly(
				new PlaceSuggestion("Hilton Kuala Lumpur", "Jalan Stesen Sentral, Kuala Lumpur"),
				new PlaceSuggestion("DoubleTree by Hilton", "Jalan Ampang, Kuala Lumpur"));
		verify(usage).countOne(PlaceSuggester.USAGE_KIND, 300);
	}

	@Test
	void sameLettersInTheSameCityAreOnlyAskedOnce() {
		suggester.suggest("hilton", "Kuala Lumpur", "Malaysia");
		suggester.suggest("Hilton", "kuala lumpur", "malaysia");

		verify(google, times(1)).autocomplete(anyString(), anyDouble(), anyDouble(), anyInt());
		verify(usage, times(1)).countOne(anyString(), anyInt());
		verify(openMeteo, times(1)).findCity(anyString(), anyString());
	}

	@Test
	void atMostFiveHints() {
		when(google.autocomplete(eq("hotel"), anyDouble(), anyDouble(), anyInt())).thenReturn(List.of(
				prediction("A", "x"), prediction("B", "x"), prediction("C", "x"), prediction("D", "x"),
				prediction("E", "x"), prediction("F", "x")));

		assertThat(suggester.suggest("hotel", "Kuala Lumpur", "Malaysia")).hasSize(PlaceSuggester.MAX_SUGGESTIONS);
	}

	@Test
	void tooShortOrMissingCityAsksNobody() {
		assertThat(suggester.suggest("hi", "Kuala Lumpur", "Malaysia")).isEmpty();
		assertThat(suggester.suggest("hilton", "", "Malaysia")).isEmpty();
		assertThat(suggester.suggest("hilton", "Kuala Lumpur", " ")).isEmpty();
		assertThat(suggester.suggest("x".repeat(81), "Kuala Lumpur", "Malaysia")).isEmpty();

		verify(google, never()).autocomplete(anyString(), anyDouble(), anyDouble(), anyInt());
		verify(usage, never()).countOne(anyString(), anyInt());
	}

	@Test
	void dailyLimitReachedMeansNoGoogleCall() {
		when(usage.countOne(PlaceSuggester.USAGE_KIND, 300)).thenReturn(false);

		assertThat(suggester.suggest("hilton", "Kuala Lumpur", "Malaysia")).isEmpty();
		verify(google, never()).autocomplete(anyString(), anyDouble(), anyDouble(), anyInt());
	}

	@Test
	void unknownCityOrOneInAnotherCountryIsNotCountedOrAsked() {
		when(openMeteo.findCity("Nowhere", "Malaysia")).thenReturn(Optional.empty());
		when(openMeteo.findCity("Georgetown", "Malaysia"))
				.thenReturn(Optional.of(new OpenMeteo.Place("Georgetown", "Guyana", 6.8, -58.16)));

		assertThat(suggester.suggest("hilton", "Nowhere", "Malaysia")).isEmpty();
		assertThat(suggester.suggest("hilton", "Georgetown", "Malaysia")).isEmpty();
		verify(usage, never()).countOne(anyString(), anyInt());
		verify(google, never()).autocomplete(anyString(), anyDouble(), anyDouble(), anyInt());
	}

	@Test
	void googleFailingGivesNoHintsAndIsAskedAgainNextTime() {
		when(google.autocomplete(eq("shangri"), anyDouble(), anyDouble(), anyInt()))
				.thenThrow(new RestClientException("down"))
				.thenReturn(List.of(prediction("Shangri-La Kuala Lumpur", "Jalan Sultan Ismail")));

		assertThat(suggester.suggest("shangri", "Kuala Lumpur", "Malaysia")).isEmpty();
		assertThat(suggester.suggest("shangri", "Kuala Lumpur", "Malaysia"))
				.containsExactly(new PlaceSuggestion("Shangri-La Kuala Lumpur", "Jalan Sultan Ismail"));
	}

	@Test
	void theChosenCountryIsLeftOffTheAddress() {
		when(google.autocomplete(eq("petronas"), anyDouble(), anyDouble(), anyInt())).thenReturn(List.of(
				prediction("Petronas Twin Towers", "Kuala Lumpur City Centre, Kuala Lumpur, Malaysia"),
				prediction("Malaysia", "Malaysia")));

		assertThat(suggester.suggest("petronas", "Kuala Lumpur", "Malaysia")).containsExactly(
				new PlaceSuggestion("Petronas Twin Towers", "Kuala Lumpur City Centre, Kuala Lumpur"),
				new PlaceSuggestion("Malaysia", "Malaysia"));
	}

	@Test
	void noGoogleKeyMeansNoHints() {
		when(google.isConfigured()).thenReturn(false);

		assertThat(suggester.suggest("hilton", "Kuala Lumpur", "Malaysia")).isEmpty();
		verify(usage, never()).countOne(anyString(), anyInt());
	}
}
