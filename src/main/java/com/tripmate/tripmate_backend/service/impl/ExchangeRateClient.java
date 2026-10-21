package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Daily exchange rates to SGD from open.er-api.com (free, no key; rates by ExchangeRate-API).
 * Rates are kept in memory for 6 hours.
 */
@Component
public class ExchangeRateClient {

	static final Duration CACHE_FOR = Duration.ofHours(6);

	record RatesResponse(String result, Map<String, BigDecimal> rates) {
	}

	private final RestClient restClient;
	private final Clock clock;
	private Map<String, BigDecimal> perSgd; // units of each currency per 1 SGD
	private Instant fetchedAt;

	@Autowired
	public ExchangeRateClient(RestClient.Builder builder,
			@Value("${tripmate.rates.url:https://open.er-api.com}") String baseUrl) {
		this(builder, baseUrl, Clock.systemUTC());
	}

	ExchangeRateClient(RestClient.Builder builder, String baseUrl, Clock clock) {
		this.restClient = builder.clone().baseUrl(baseUrl).build();
		this.clock = clock;
	}

	/** How many SGD one unit of the currency is worth, e.g. JPY → 0.0081. */
	public synchronized Optional<BigDecimal> toSgd(String currency) {
		if ("SGD".equals(currency)) {
			return Optional.of(BigDecimal.ONE);
		}
		if (perSgd == null || fetchedAt.plus(CACHE_FOR).isBefore(clock.instant())) {
			RatesResponse response = restClient.get().uri("/v6/latest/SGD").retrieve().body(RatesResponse.class);
			if (response == null || !"success".equals(response.result()) || response.rates() == null) {
				return Optional.empty();
			}
			perSgd = Map.copyOf(response.rates());
			fetchedAt = clock.instant();
		}
		BigDecimal units = perSgd.get(currency);
		if (units == null || units.signum() <= 0) {
			return Optional.empty();
		}
		return Optional.of(BigDecimal.ONE.divide(units, MathContext.DECIMAL64));
	}
}
