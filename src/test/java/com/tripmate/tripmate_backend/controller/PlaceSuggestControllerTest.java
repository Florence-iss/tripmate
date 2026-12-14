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
import com.tripmate.tripmate_backend.model.PlaceSuggestion;
import com.tripmate.tripmate_backend.service.impl.PlaceSuggester;

@WebMvcTest(PlaceSuggestController.class)
@Import(SecurityConfig.class)
class PlaceSuggestControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PlaceSuggester suggester;

	@Test
	void suggestsPlacesInTheCityWithoutLogin() throws Exception {
		when(suggester.suggest("hilton", "Kuala Lumpur", "Malaysia"))
				.thenReturn(List.of(new PlaceSuggestion("Hilton Kuala Lumpur", "Jalan Stesen Sentral, Kuala Lumpur")));

		mockMvc.perform(get("/places/suggest").param("q", "hilton").param("city", "Kuala Lumpur")
						.param("country", "Malaysia"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].name").value("Hilton Kuala Lumpur"))
				.andExpect(jsonPath("$[0].address").value("Jalan Stesen Sentral, Kuala Lumpur"));
	}

	@Test
	void missingPartsGiveAnEmptyList() throws Exception {
		when(suggester.suggest("", "", "")).thenReturn(List.of());

		mockMvc.perform(get("/places/suggest")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
	}
}
