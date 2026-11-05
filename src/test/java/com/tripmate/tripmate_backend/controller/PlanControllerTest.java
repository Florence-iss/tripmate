package com.tripmate.tripmate_backend.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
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

	// Trips must start today or later, so test dates are counted from today
	private static final LocalDate DAY_1 = LocalDate.now().plusDays(30);

	/** Swaps DAY1, DAY3 and DAY5 in a request body for real dates a month ahead. */
	private static String dated(String body) {
		return body.replace("DAY1", DAY_1.toString()).replace("DAY3", DAY_1.plusDays(2).toString())
				.replace("DAY5", DAY_1.plusDays(4).toString());
	}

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
				.content(dated("""
						{"country": "Japan", "city": "Kyoto",
						 "startDate": "DAY1", "endDate": "DAY3"}
						""")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.city").value("Kyoto"))
				.andExpect(jsonPath("$.days.length()").value(3))
				.andExpect(jsonPath("$.days[0].date").value(DAY_1.toString()))
				.andExpect(jsonPath("$.days[0].stops[0].order").value(1))
				.andExpect(jsonPath("$.days[0].budget.total.local").value(7034))
				.andExpect(jsonPath("$.days[0].budget.total.sgd").value(63.31));
	}

	@Test
	void acceptsTravellersStyleAndTransport() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "city": "Kyoto", "startDate": "DAY1", "endDate": "DAY1",
						 "travelers": 2, "style": "COMFORT", "transport": "TAXI"}
						""")))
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
				.content(dated("""
						{"country": "Japan", "city": "Kyoto", "startDate": "DAY1", "endDate": "DAY1",
						 "travelers": 20}
						""")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("travelers must be 1 to 12"));
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "city": "Kyoto", "startDate": "DAY1", "endDate": "DAY1",
						 "transport": "HELICOPTER"}
						""")))
				.andExpect(status().isBadRequest());
	}

	@Test
	void echoesStayAndRejectsOverlongStay() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "city": "Kyoto", "startDate": "DAY1", "endDate": "DAY1",
						 "stayAt": "Hotel Granvia"}
						""")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.stay.requested").value("Hotel Granvia"));
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "city": "Kyoto", "startDate": "DAY1", "endDate": "DAY1",
						 "stayAt": "%s"}
						""".formatted("x".repeat(201)))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("stayAt must be at most 200 characters"));
	}

	@Test
	void rejectsMissingCity() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "startDate": "DAY1", "endDate": "DAY3"}
						""")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error").value("Invalid trip request"));
	}

	@Test
	void rejectsEndDateBeforeStartDate() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "city": "Kyoto",
						 "startDate": "DAY5", "endDate": "DAY1"}
						""")))
				.andExpect(status().isBadRequest());
	}

	@Test
	void rejectsTripStartingInThePast() throws Exception {
		String lastWeek = LocalDate.now().minusDays(7).toString();
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"country": "Japan", "city": "Kyoto", "startDate": "%s", "endDate": "%s"}
						""".formatted(lastWeek, lastWeek)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("startDate must be today or later"));
	}

	@Test
	void rejectsOverlongCity() throws Exception {
		mockMvc.perform(post("/plan")
				.contentType(MediaType.APPLICATION_JSON)
				.content(dated("""
						{"country": "Japan", "city": "%s", "startDate": "DAY1", "endDate": "DAY1"}
						""".formatted("x".repeat(101)))))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("city must be at most 100 characters"));
	}
}
