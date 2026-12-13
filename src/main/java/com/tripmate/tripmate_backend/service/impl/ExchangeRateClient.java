package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Daily exchange rates to SGD from open.er-api.com (free, no key; rates by ExchangeRate-API).
 * Rates are kept in memory for 6 hours; if a refresh fails, the last rates are kept.
 */
@Component
public class ExchangeRateClient {

	private static final Logger log = LoggerFactory.getLogger(ExchangeRateClient.class);

	static final Duration CACHE_FOR = Duration.ofHours(6);

	record RatesResponse(String result, Map<String, BigDecimal> rates,
			@JsonProperty("time_last_update_unix") Long updatedUnix) {
	}

	/** Units of each currency per 1 SGD (e.g. JPY → 113.2), and when the provider last updated them. */
	public record Snapshot(Map<String, BigDecimal> perSgd, Instant updatedAt) {
	}

	private final RestClient restClient;
	private final Clock clock;
	private Snapshot snapshot;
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
		Optional<Snapshot> rates = latest();
		if (rates.isEmpty()) {
			return Optional.empty();
		}
		BigDecimal units = rates.get().perSgd().get(currency);
		if (units == null || units.signum() <= 0) {
			return Optional.empty();
		}
		return Optional.of(BigDecimal.ONE.divide(units, MathContext.DECIMAL64));
	}

	/** Today's rates for every currency, or empty if they couldn't be fetched (and none were fetched before). */
	public synchronized Optional<Snapshot> latest() {
		if (snapshot == null || fetchedAt.plus(CACHE_FOR).isBefore(clock.instant())) {
			try {
				refresh();
			}
			catch (RestClientException e) {
				if (snapshot == null) {
					throw e;
				}
				log.warn("Exchange rate refresh failed, keeping rates from {}: {}", snapshot.updatedAt(), e.getMessage());
			}
		}
		return Optional.ofNullable(snapshot);
	}

	private void refresh() {
		RatesResponse response = restClient.get().uri("/v6/latest/SGD").retrieve().body(RatesResponse.class);
		if (response == null || !"success".equals(response.result()) || response.rates() == null) {
			log.warn("Exchange rate service gave no rates");
			return;
		}
		Instant updated = response.updatedUnix() == null ? clock.instant() : Instant.ofEpochSecond(response.updatedUnix());
		snapshot = new Snapshot(Map.copyOf(response.rates()), updated);
		fetchedAt = clock.instant();
	}
}
