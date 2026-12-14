package com.tripmate.tripmate_backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.service.StopEditException;
import com.tripmate.tripmate_backend.service.impl.StopEditor;

@WebMvcTest(StopController.class)
@Import(SecurityConfig.class)
class StopControllerTest {

	private static final String ADD = """
			{"plan": {"country": "Japan", "city": "Kyoto", "startDate": "2027-01-04", "endDate": "2027-01-04",
			          "travelers": 1, "localCurrency": "JPY", "days": []},
			 "dayNumber": 1, "name": "Nishiki Market"}""";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private StopEditor editor;

	@Test
	void addingStopsNeedsALogin() throws Exception {
		mockMvc.perform(post("/plan/stops").contentType(MediaType.APPLICATION_JSON).content(ADD))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/plan/stops/remove").contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnauthorized());
		verify(editor, never()).addStop(any(), anyInt(), any());
	}

	@Test
	void addsAStopAndReturnsTheChangedPlan() throws Exception {
		TripPlan changed = new TripPlan("Japan", "Kyoto", LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 4), 1, null,
				null, null, "JPY", List.of(), List.of(), List.of(), List.of());
		when(editor.addStop(any(), eq(1), eq("Nishiki Market"))).thenReturn(changed);

		mockMvc.perform(post("/plan/stops").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(ADD))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.city").value("Kyoto"));
	}

	@Test
	void problemsComeBackAsAShortMessage() throws Exception {
		when(editor.addStop(any(), eq(1), eq("Nishiki Market")))
				.thenThrow(new StopEditException("“Nishiki Market” is closed on Sundays"))
				.thenThrow(StopEditException.unavailable("Today's place checks are used up."));

		mockMvc.perform(post("/plan/stops").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(ADD))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error").value("“Nishiki Market” is closed on Sundays"));
		mockMvc.perform(post("/plan/stops").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(ADD))
				.andExpect(status().isServiceUnavailable());
	}
}
