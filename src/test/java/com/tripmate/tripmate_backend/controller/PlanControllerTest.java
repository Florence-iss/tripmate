package com.tripmate.tripmate_backend.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.service.PlaceVerifier;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;
import com.tripmate.tripmate_backend.service.impl.PlanDraftValidator;
import com.tripmate.tripmate_backend.service.impl.DailyCostCalculator;
import com.tripmate.tripmate_backend.service.impl.ExchangeRateClient;
import com.tripmate.tripmate_backend.service.impl.PlanServiceImpl;
import com.tripmate.tripmate_backend.service.impl.SamplePlanBuilder;

@WebMvcTest(PlanController.class)
@Import({ PlanServiceImpl.class, PlanDraftValidator.class, SamplePlanBuilder.class, DailyCostCalculator.class,
		SecurityConfig.class })
class PlanControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PlaceVerifier placeVerifier; // AI is off; only the stay lookup is used (its default: not found)

	@MockitoBean
	private ExchangeRateClient rates;

	@MockitoBean
	private com.tripmate.tripmate_backend.service.impl.AiUsageLimiter limiter; // AI is off in these tests

	@BeforeEach
	void fixRate() {
		org.mockito.Mockito.when(rates.toSgd("JPY")).thenReturn(Optional.of(new BigDecimal("0.009")));
		org.mockito.Mockito.when(placeVerifier.locateStay(org.mockito.ArgumentMatchers.any())).thenCallRealMethod();
	}

	@TestConfiguration
	static class NoLiveData {
		@Bean
		TripPlanEnricher noEnrichment() {
			return plan -> plan; // keep the controller test offline
		}
	}

	@Test
	void returnsOneDayPerTripDate() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto",
						 "startDate": "2026-11-01", "endDate": "2026-11-03"}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.city").value("Kyoto"))
				.andExpect(jsonPath("$.days.length()").value(3))
				.andExpect(jsonPath("$.days[0].date").value("2026-11-01"))
				.andExpect(jsonPath("$.days[0].stops[0].order").value(1))
				.andExpect(jsonPath("$.days[0].budget.total.local").value(7034))
				.andExpect(jsonPath("$.days[0].budget.total.sgd").value(63.31));
	}

	@Test
	void acceptsTravellersStyleAndTransport() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-01",
						 "travelers": 2, "style": "COMFORT", "transport": "TAXI"}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.travelers").value(2))
				.andExpect(jsonPath("$.style").value("COMFORT"))
				.andExpect(jsonPath("$.transport").value("TAXI"))
				.andExpect(jsonPath("$.days[0].budget.transportNote").exists());
	}

	@Test
	void rejectsTooManyTravellersAndUnknownOptions() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-01",
						 "travelers": 20}
						"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("travelers must be 1 to 12"));
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-01",
						 "transport": "HELICOPTER"}
						"""))
				.andExpect(status().isBadRequest());
	}

	@Test
	void echoesStayAndRejectsOverlongStay() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-01",
						 "stayAt": "Hotel Granvia"}
						"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.stay.requested").value("Hotel Granvia"));
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "2026-11-01", "endDate": "2026-11-01",
						 "stayAt": "%s"}
						""".formatted("x".repeat(201))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("stayAt must be at most 200 characters"));
	}

	@Test
	void rejectsMissingCity() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "startDate": "2026-11-01", "endDate": "2026-11-03"}
						"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error").value("Invalid trip request"));
	}

	@Test
	void rejectsEndDateBeforeStartDate() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto",
						 "startDate": "2026-11-05", "endDate": "2026-11-01"}
						"""))
				.andExpect(status().isBadRequest());
	}
}
