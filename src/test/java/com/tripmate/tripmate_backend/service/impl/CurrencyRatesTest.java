package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.MoneyRates;

class CurrencyRatesTest {

	private final ExchangeRateClient client = mock(ExchangeRateClient.class);
	private final CurrencyRates rates = new CurrencyRates(client);

	@Test
	void namesEachCurrencyAndTheCountriesUsingItSortedByName() {
		Instant updated = Instant.parse("2026-12-13T00:00:01Z");
		when(client.latest()).thenReturn(Optional.of(new ExchangeRateClient.Snapshot(Map.of(
				"THB", new BigDecimal("25.1"), "JPY", new BigDecimal("113.2"), "EUR", new BigDecimal("0.69"),
				"XYZ", BigDecimal.ZERO), updated)));

		MoneyRates today = rates.today().orElseThrow();

		assertThat(today.updatedAt()).isEqualTo(updated);
		assertThat(today.source()).isEqualTo("Rates by ExchangeRate-API");
		assertThat(today.currencies()).extracting(MoneyRates.Currency::code).containsExactly("EUR", "JPY", "THB");
		MoneyRates.Currency yen = today.currencies().get(1);
		assertThat(yen.name()).isEqualTo("Japanese Yen");
		assertThat(yen.countries()).containsExactly("Japan");
		assertThat(yen.perSgd()).isEqualByComparingTo("113.2");
		assertThat(today.currencies().get(0).countries()).contains("France", "Germany");
	}

	@Test
	void unknownCodeKeepsItsCodeAsName() {
		assertThat(CurrencyRates.nameOf("ZZZ")).isEqualTo("ZZZ");
	}

	@Test
	void noRatesNoConverter() {
		when(client.latest()).thenReturn(Optional.empty());

		assertThat(rates.today()).isEmpty();
	}
}
