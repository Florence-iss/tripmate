package com.tripmate.tripmate_backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.model.SavedTrip;
import com.tripmate.tripmate_backend.service.InvalidTripException;
import com.tripmate.tripmate_backend.service.TripService;

@WebMvcTest(TripController.class)
@Import(SecurityConfig.class)
class TripControllerTest {

	private static final SavedTrip.Summary KYOTO = new SavedTrip.Summary(7L, "Japan", "Kyoto",
			LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 3), 3, OffsetDateTime.parse("2026-10-23T10:00:00Z"));

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private TripService trips;

	@Test
	void updatesOnlyTheUsersOwnTrip() throws Exception {
		String plan = """
				{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-03",
				 "travelers": 1, "localCurrency": "JPY", "days": []}""";
		when(trips.update(eq("user-1"), eq(7L), any())).thenReturn(Optional.of(KYOTO));
		when(trips.update(eq("user-2"), eq(7L), any())).thenReturn(Optional.empty());

		mockMvc.perform(put("/trips/7").with(jwt().jwt(j -> j.subject("user-1")))
				.contentType(MediaType.APPLICATION_JSON).content(plan))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(7));
		mockMvc.perform(put("/trips/7").with(jwt().jwt(j -> j.subject("user-2")))
				.contentType(MediaType.APPLICATION_JSON).content(plan))
				.andExpect(status().isNotFound());
		mockMvc.perform(put("/trips/7").contentType(MediaType.APPLICATION_JSON).content(plan))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void savedTripsNeedALogin() throws Exception {
		mockMvc.perform(get("/trips"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error").value("Please log in"));
		mockMvc.perform(post("/trips").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
		verify(trips, never()).list(any());
	}

	@Test
	void listsOnlyTheLoggedInUsersTrips() throws Exception {
		when(trips.list("user-1")).thenReturn(List.of(KYOTO));

		mockMvc.perform(get("/trips").with(jwt().jwt(j -> j.subject("user-1"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(7))
				.andExpect(jsonPath("$[0].city").value("Kyoto"))
				.andExpect(jsonPath("$[0].days").value(3));
	}

	@Test
	void savesAPlanForTheUser() throws Exception {
		when(trips.save(eq("user-1"), any())).thenReturn(KYOTO);

		mockMvc.perform(post("/trips").with(jwt().jwt(j -> j.subject("user-1")))
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-03",
						 "travelers": 1, "localCurrency": "JPY", "days": []}
						"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(7));
	}

	@Test
	void invalidTripGivesClearError() throws Exception {
		when(trips.save(eq("user-1"), any())).thenThrow(new InvalidTripException("A trip needs at least one day"));

		mockMvc.perform(post("/trips").with(jwt().jwt(j -> j.subject("user-1")))
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-03",
						 "travelers": 1, "localCurrency": "JPY", "days": []}
						"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("A trip needs at least one day"));
	}

	@Test
	void someoneElsesTripIsNotFound() throws Exception {
		when(trips.get("user-2", 7L)).thenReturn(Optional.empty());
		when(trips.delete("user-2", 7L)).thenReturn(false);

		mockMvc.perform(get("/trips/7").with(jwt().jwt(j -> j.subject("user-2")))).andExpect(status().isNotFound());
		mockMvc.perform(delete("/trips/7").with(jwt().jwt(j -> j.subject("user-2")))).andExpect(status().isNotFound());
	}

	@Test
	void deletesOwnTrip() throws Exception {
		when(trips.delete("user-1", 7L)).thenReturn(true);

		mockMvc.perform(delete("/trips/7").with(jwt().jwt(j -> j.subject("user-1")))).andExpect(status().isNoContent());
	}
}
