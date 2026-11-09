package com.tripmate.tripmate_backend.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.model.CitySuggestion;
import com.tripmate.tripmate_backend.service.impl.CitySuggester;

@WebMvcTest(CityController.class)
@Import(SecurityConfig.class)
class CityControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CitySuggester suggester;

	@Test
	void suggestsCitiesWithoutLogin() throws Exception {
		when(suggester.suggest("chiang ma")).thenReturn(List.of(new CitySuggestion("Chiang Mai", "Thailand", null)));

		mockMvc.perform(get("/cities").param("q", "chiang ma"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].city").value("Chiang Mai"))
				.andExpect(jsonPath("$[0].country").value("Thailand"));
	}

	@Test
	void noTextGivesAnEmptyList() throws Exception {
		when(suggester.suggest("")).thenReturn(List.of());

		mockMvc.perform(get("/cities")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
	}
}
