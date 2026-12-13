package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ExchangeRateClientTest {

	private static final String RATES = """
			{"result": "success", "base_code": "SGD", "time_last_update_unix": 1792540801,
			 "rates": {"SGD": 1, "JPY": 125, "THB": 25}}""";

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

	/** A clock we can move forward. */
	private static final class MovableClock extends Clock {
		Instant now = Instant.parse("2026-10-21T00:00:00Z");

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public java.time.ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}
	}

	@Test
	void convertsOneUnitToSgdAndCachesForSixHours() {
		MovableClock clock = new MovableClock();
		ExchangeRateClient client = new ExchangeRateClient(builder, "https://rates.example", clock);
		server.expect(once(), requestTo("https://rates.example/v6/latest/SGD"))
				.andRespond(withSuccess(RATES, MediaType.APPLICATION_JSON));

		assertThat(client.toSgd("JPY")).hasValueSatisfying(r -> assertThat(r).isEqualByComparingTo("0.008"));
		assertThat(client.toSgd("THB")).hasValueSatisfying(r -> assertThat(r).isEqualByComparingTo("0.04"));
		server.verify(); // only one call so far: THB came from the cache

		server.reset();
		clock.now = clock.now.plus(Duration.ofHours(7));
		server.expect(once(), requestTo("https://rates.example/v6/latest/SGD"))
				.andRespond(withSuccess(RATES, MediaType.APPLICATION_JSON));
		client.toSgd("JPY");
		server.verify(); // refreshed after 6 hours
	}

	@Test
	void sgdIsOneAndUnknownCurrencyIsEmpty() {
		ExchangeRateClient client = new ExchangeRateClient(builder, "https://rates.example", new MovableClock());
		server.expect(requestTo("https://rates.example/v6/latest/SGD"))
				.andRespond(withSuccess(RATES, MediaType.APPLICATION_JSON));

		assertThat(client.toSgd("SGD")).contains(BigDecimal.ONE);
		assertThat(client.toSgd("XYZ")).isEmpty();
	}

	@Test
	void snapshotHasEveryRateAndWhenTheyWereUpdated() {
		ExchangeRateClient client = new ExchangeRateClient(builder, "https://rates.example", new MovableClock());
		server.expect(requestTo("https://rates.example/v6/latest/SGD"))
				.andRespond(withSuccess(RATES, MediaType.APPLICATION_JSON));

		ExchangeRateClient.Snapshot snapshot = client.latest().orElseThrow();
		assertThat(snapshot.perSgd()).containsOnlyKeys("SGD", "JPY", "THB");
		assertThat(snapshot.updatedAt()).isEqualTo(Instant.ofEpochSecond(1792540801));
	}

	@Test
	void keepsYesterdaysRatesWhenARefreshFails() {
		MovableClock clock = new MovableClock();
		ExchangeRateClient client = new ExchangeRateClient(builder, "https://rates.example", clock);
		server.expect(once(), requestTo("https://rates.example/v6/latest/SGD"))
				.andRespond(withSuccess(RATES, MediaType.APPLICATION_JSON));
		client.latest();

		server.reset();
		clock.now = clock.now.plus(Duration.ofHours(7));
		server.expect(once(), requestTo("https://rates.example/v6/latest/SGD")).andRespond(withServerError());

		assertThat(client.toSgd("JPY")).hasValueSatisfying(r -> assertThat(r).isEqualByComparingTo("0.008"));
		server.verify();
	}
}
