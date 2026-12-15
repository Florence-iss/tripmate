package com.tripmate.tripmate_backend.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.tripmate.tripmate_backend.controller.AccountController;
import com.tripmate.tripmate_backend.service.AccountService;
import com.tripmate.tripmate_backend.service.impl.AiUsageLimiter;
import com.tripmate.tripmate_backend.service.impl.UsageStats;

/** The browser's "may I call you?" check (preflight): only the TripMate website and local dev get a yes. */
@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
class CorsTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AccountService accounts;

	@MockitoBean
	private UsageStats stats;

	@MockitoBean
	private AiUsageLimiter limiter;

	private ResultActions preflight(String origin) throws Exception {
		return mockMvc.perform(options("/account")
				.header("Origin", origin)
				.header("Access-Control-Request-Method", "DELETE")
				.header("Access-Control-Request-Headers", "authorization"));
	}

	@Test
	void allowsTheTripMateWebsite() throws Exception {
		preflight("https://tripmate-app.expo.app")
				.andExpect(status().isOk())
				.andExpect(header().string("Access-Control-Allow-Origin", "https://tripmate-app.expo.app"));
	}

	@Test
	void allowsPreviewLinksAndLocalDev() throws Exception {
		preflight("https://tripmate-app--abc123.expo.app").andExpect(status().isOk());
		preflight("http://localhost:8081").andExpect(status().isOk());
	}

	@Test
	void allowsSavingChangesToASavedTrip() throws Exception {
		mockMvc.perform(options("/trips/1")
				.header("Origin", "https://tripmate-app.expo.app")
				.header("Access-Control-Request-Method", "PUT")
				.header("Access-Control-Request-Headers", "authorization,content-type"))
				.andExpect(status().isOk())
				.andExpect(header().string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("PUT")));
	}

	@Test
	void refusesOtherWebsites() throws Exception {
		preflight("https://evil.example").andExpect(status().isForbidden());
		preflight("https://tripmate.expo.app").andExpect(status().isForbidden());
	}
}
