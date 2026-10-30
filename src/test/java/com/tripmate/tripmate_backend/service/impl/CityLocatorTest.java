package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.GooglePlace;
import com.tripmate.tripmate_backend.model.OpenMeteo;

class CityLocatorTest {

	private final GooglePlacesClient google = mock(GooglePlacesClient.class);
	private final OpenMeteoClient openMeteo = mock(OpenMeteoClient.class);
	private final CityLocator locator = new CityLocator(google, openMeteo);

	@Test
	void usesGoogleFirstAndRemembersTheAnswer() {
		when(google.isConfigured()).thenReturn(true);
		when(google.searchText("Kyoto, Japan")).thenReturn(Optional.of(new GooglePlace("id", null, null, null, null,
				null, new GooglePlace.LatLng(35.0116, 135.7681), null)));

		assertThat(locator.locate("Kyoto", "Japan")).contains(new CityLocator.LatLng(35.0116, 135.7681));
		assertThat(locator.locate(" kyoto ", "japan")).isPresent();
		verify(google, times(1)).searchText(anyString());
		verify(openMeteo, never()).findCity(anyString(), anyString());
	}

	@Test
	void fallsBackToOpenMeteoWithoutGoogleKey() {
		when(google.isConfigured()).thenReturn(false);
		when(openMeteo.findCity("Kyoto", "Japan")).thenReturn(Optional.of(new OpenMeteo.Place("Kyoto", "Japan", 35.02, 135.75)));

		assertThat(locator.locate("Kyoto", "Japan")).contains(new CityLocator.LatLng(35.02, 135.75));
	}
}
