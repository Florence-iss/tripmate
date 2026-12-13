package com.tripmate.tripmate_backend.controller;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.service.impl.CurrencyRates;

/** GET /rates: today's exchange rates for the money converter. Open to everyone and free (cached rates). */
@RestController
public class RateController {

	private static final Logger log = LoggerFactory.getLogger(RateController.class);

	private final CurrencyRates rates;

	public RateController(CurrencyRates rates) {
		this.rates = rates;
	}

	@GetMapping("/rates")
	public ResponseEntity<?> rates() {
		try {
			return rates.today()
					.<ResponseEntity<?>>map(today -> ResponseEntity.ok()
							.cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
							.body(today))
					.orElseGet(RateController::unavailable);
		}
		catch (RestClientException e) {
			log.warn("Exchange rate service failed: {}", e.getMessage());
			return unavailable();
		}
	}

	private static ResponseEntity<?> unavailable() {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiErrorHandler.ApiError(
				"Exchange rates aren't available right now. Please try again in a few minutes.", List.of()));
	}
}
