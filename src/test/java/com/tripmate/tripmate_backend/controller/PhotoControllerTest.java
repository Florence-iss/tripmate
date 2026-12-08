package com.tripmate.tripmate_backend.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.service.impl.PlacePhotos;
import com.tripmate.tripmate_backend.service.impl.PlacePhotos.Result;
import com.tripmate.tripmate_backend.service.impl.PlacePhotos.Status;

@WebMvcTest(PhotoController.class)
@Import(SecurityConfig.class)
class PhotoControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PlacePhotos photos;

	@Test
	void givesLinkAndCreditWithoutLogin() throws Exception {
		when(photos.photoFor("id-Gion")).thenReturn(new Result(Status.FOUND, "https://photos.example/g.jpg", "Jane"));

		mockMvc.perform(get("/photos/id-Gion"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.photoUrl").value("https://photos.example/g.jpg"))
				.andExpect(jsonPath("$.photoCredit").value("Jane"));
	}

	@Test
	void noPhotoAndDailyCapAndBadIds() throws Exception {
		when(photos.photoFor("id-None")).thenReturn(new Result(Status.NO_PHOTO, null, null));
		when(photos.photoFor("id-Busy")).thenReturn(new Result(Status.DAILY_LIMIT, null, null));

		mockMvc.perform(get("/photos/id-None")).andExpect(status().isNotFound());
		mockMvc.perform(get("/photos/id-Busy")).andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.error").exists());
		mockMvc.perform(get("/photos/bad.id")).andExpect(status().isBadRequest());
	}
}
