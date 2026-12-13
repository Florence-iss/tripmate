package com.tripmate.tripmate_backend.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.model.MoneyRates;
import com.tripmate.tripmate_backend.service.impl.CurrencyRates;

@WebMvcTest(RateController.class)
@Import(SecurityConfig.class)
class RateControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CurrencyRates rates;

	@Test
	void ratesAreOpenWithoutLogin() throws Exception {
		when(rates.today()).thenReturn(Optional.of(new MoneyRates(Instant.parse("2026-12-13T00:00:01Z"),
				"Rates by ExchangeRate-API", "https://www.exchangerate-api.com",
				List.of(new MoneyRates.Currency("JPY", "Japanese Yen", List.of("Japan"), new BigDecimal("113.2"))))));

		mockMvc.perform(get("/rates"))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "max-age=3600, public"))
				.andExpect(jsonPath("$.currencies[0].code").value("JPY"))
				.andExpect(jsonPath("$.currencies[0].countries[0]").value("Japan"))
				.andExpect(jsonPath("$.currencies[0].perSgd").value(113.2))
				.andExpect(jsonPath("$.source").value("Rates by ExchangeRate-API"));
	}

	@Test
	void rateServiceDownIs503WithAPlainMessage() throws Exception {
		when(rates.today()).thenThrow(new ResourceAccessException("timeout"));

		mockMvc.perform(get("/rates"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.error").value(
						"Exchange rates aren't available right now. Please try again in a few minutes."));
	}

	@Test
	void noRatesYetIs503() throws Exception {
		when(rates.today()).thenReturn(Optional.empty());

		mockMvc.perform(get("/rates")).andExpect(status().isServiceUnavailable());
	}
}
