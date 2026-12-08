package com.tripmate.tripmate_backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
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
import com.tripmate.tripmate_backend.model.PackingList;
import com.tripmate.tripmate_backend.model.PackingList.Item;
import com.tripmate.tripmate_backend.service.PackingService;

@WebMvcTest(PackingController.class)
@Import(SecurityConfig.class)
class PackingControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PackingService packing;

	private static final LocalDate DAY_1 = LocalDate.now().plusDays(30);

	@Test
	void openWithoutLogin() throws Exception {
		when(packing.packingList(any(), isNull())).thenReturn(new PackingList("Japan", "Kyoto", "January", 2,
				List.of(), List.of(), List.of(new Item("Passport", "Valid 6 months.")), "Log in to get…", null));

		mockMvc.perform(post("/packing").contentType(MediaType.APPLICATION_JSON).content("""
				{"country":"Japan","city":"Kyoto","startDate":"%s","endDate":"%s"}"""
				.formatted(DAY_1, DAY_1.plusDays(1))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.essentials[0].name").value("Passport"))
				.andExpect(jsonPath("$.mustPackNote").value("Log in to get…"));
	}

	@Test
	void rejectsMissingCityAndPastDates() throws Exception {
		mockMvc.perform(post("/packing").contentType(MediaType.APPLICATION_JSON).content("""
				{"country":"Japan","startDate":"2020-01-01","endDate":"2020-01-02"}"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error").exists());
	}

	@Test
	void rejectsTripsLongerThan14Days() throws Exception {
		mockMvc.perform(post("/packing").contentType(MediaType.APPLICATION_JSON).content("""
				{"country":"Japan","city":"Kyoto","startDate":"%s","endDate":"%s"}"""
				.formatted(DAY_1, DAY_1.plusDays(14))))
				.andExpect(status().isBadRequest());
	}
}
