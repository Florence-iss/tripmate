package com.tripmate.tripmate_backend.controller;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
import com.tripmate.tripmate_backend.model.HomeFood;
import com.tripmate.tripmate_backend.service.impl.HomeFoodFinder;

@WebMvcTest(HomeFoodController.class)
@Import(SecurityConfig.class)
class HomeFoodControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private HomeFoodFinder finder;

	@Test
	void findsHomeFoodWithoutLogin() throws Exception {
		when(finder.find("Myanmar", "Kuala Lumpur", "Malaysia")).thenReturn(new HomeFood("Myanmar", "Kuala Lumpur",
				List.of(new HomeFood.Restaurant("Yangon Kitchen", "Jalan Test", 4.6, 120, 3.15, 101.69, "id-1")), null));

		mockMvc.perform(get("/food/home").param("cuisine", " Myanmar ").param("city", "Kuala Lumpur")
						.param("country", "Malaysia"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.restaurants[0].name").value("Yangon Kitchen"))
				.andExpect(jsonPath("$.restaurants[0].rating").value(4.6));
	}

	@Test
	void oddCuisineOrMissingCityIsABadRequest() throws Exception {
		mockMvc.perform(get("/food/home").param("cuisine", "<script>").param("city", "KL").param("country", "MY"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get("/food/home").param("cuisine", "Myanmar").param("country", "Malaysia"))
				.andExpect(status().isBadRequest());
		verify(finder, never()).find(anyString(), anyString(), anyString());
	}
}
