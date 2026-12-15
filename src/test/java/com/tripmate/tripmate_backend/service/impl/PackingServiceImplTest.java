package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.tripmate.tripmate_backend.model.AiPackingDraft;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.model.PackingList;
import com.tripmate.tripmate_backend.model.PackingList.Item;
import com.tripmate.tripmate_backend.model.PackingListEntity;
import com.tripmate.tripmate_backend.model.PackingRequest;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.repository.PackingListRepository;
import com.tripmate.tripmate_backend.service.AiUnavailableException;
import com.tripmate.tripmate_backend.service.PackingAi;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.WeatherForecaster;

import tools.jackson.databind.json.JsonMapper;

/** Fake AI, database, city lookup and weather: never calls (or pays for) anything real. */
class PackingServiceImplTest {

	private static final LocalDate START = LocalDate.now().plusDays(2);
	private static final PackingRequest KYOTO_3_DAYS = new PackingRequest("Japan", "Kyoto", START, START.plusDays(2));
	private static final AiPackingDraft DRAFT = new AiPackingDraft(List.of(
			new AiPackingDraft.Item("Plug adapter (type A)", "Japan uses type A plugs."),
			new AiPackingDraft.Item("Slip-on shoes", "Shoes come off at temples and ryokan.")));

	private final PackingAi packingAi = mock(PackingAi.class);
	private final PackingListRepository saved = mock(PackingListRepository.class);
	private final CityLocator cityLocator = mock(CityLocator.class);
	private final WeatherForecaster forecaster = mock(WeatherForecaster.class);
	private final AiUsageLimiter limiter = mock(AiUsageLimiter.class);
	private final JsonMapper json = JsonMapper.builder().build();
	private final PackingServiceImpl service = new PackingServiceImpl(Optional.of(packingAi), saved, cityLocator,
			forecaster, limiter, json);

	@BeforeEach
	void defaults() {
		when(saved.findByCacheKey(anyString())).thenReturn(Optional.empty());
		when(cityLocator.locate("Kyoto", "Japan")).thenReturn(Optional.of(new CityLocator.LatLng(35.0, 135.8)));
		when(forecaster.dailyForecast("Kyoto", "Japan")).thenReturn(Map.of());
		when(forecaster.forecastDays()).thenReturn(9);
		when(limiter.tryUse(Kind.PACKING, "user-1")).thenReturn(AiUsageLimiter.Decision.ALLOWED);
		when(limiter.perUser(Kind.PACKING)).thenReturn(10);
		when(packingAi.draftPackingList("Kyoto", "Japan", START.getMonth())).thenReturn(DRAFT);
	}

	@Test
	void newCityAsksClaudeOnceThenSavesTheList() {
		PackingList list = service.packingList(KYOTO_3_DAYS, "user-1");

		assertThat(list.mustPack()).extracting(Item::name).containsExactly("Plug adapter (type A)", "Slip-on shoes");
		assertThat(list.mustPackNote()).isNull();
		ArgumentCaptor<PackingListEntity> stored = ArgumentCaptor.forClass(PackingListEntity.class);
		verify(saved).save(stored.capture());
		assertThat(stored.getValue().getItemsJson()).contains("Slip-on shoes");
	}

	@Test
	void savedListIsFreeForEveryoneEvenWithoutLogin() {
		when(saved.findByCacheKey("japan|kyoto|" + START.getMonthValue())).thenReturn(Optional.of(
				new PackingListEntity("k", "[{\"name\":\"Plug adapter (type A)\",\"reason\":\"Type A.\"}]", null)));

		PackingList list = service.packingList(new PackingRequest(" japan ", "KYOTO", START, START), null);

		assertThat(list.mustPack()).extracting(Item::name).containsExactly("Plug adapter (type A)");
		verify(packingAi, never()).draftPackingList(any(), any(), any());
		verify(limiter, never()).tryUse(any(), any());
	}

	@Test
	void newCityNeedsLogin() {
		PackingList list = service.packingList(KYOTO_3_DAYS, null);

		assertThat(list.mustPack()).isEmpty();
		assertThat(list.mustPackNote()).contains("Log in");
		assertThat(list.essentials()).isNotEmpty();
		verify(packingAi, never()).draftPackingList(any(), any(), any());
	}

	@Test
	void unknownCityIsNotSentToClaude() {
		when(cityLocator.locate("Kyoto", "Japan")).thenReturn(Optional.empty());

		PackingList list = service.packingList(KYOTO_3_DAYS, "user-1");

		assertThat(list.mustPackNote()).contains("couldn't find Kyoto, Japan");
		verify(limiter, never()).tryUse(any(), any());
		verify(packingAi, never()).draftPackingList(any(), any(), any());
	}

	@Test
	void dailyCapStopsNewLists() {
		when(limiter.tryUse(Kind.PACKING, "user-1")).thenReturn(AiUsageLimiter.Decision.USER_LIMIT);

		PackingList list = service.packingList(KYOTO_3_DAYS, "user-1");

		assertThat(list.mustPackNote()).contains("your 10 new AI packing lists for the last 24 hours");
		verify(packingAi, never()).draftPackingList(any(), any(), any());
	}

	@Test
	void countIsGivenBackWhenClaudeTurnsTheRequestAway() {
		when(packingAi.draftPackingList("Kyoto", "Japan", START.getMonth()))
				.thenThrow(new AiUnavailableException("429", null));

		PackingList list = service.packingList(KYOTO_3_DAYS, "user-1");

		assertThat(list.mustPackNote()).contains("couldn't get must-pack items");
		verify(limiter).giveBack(Kind.PACKING, "user-1");
		verify(saved, never()).save(any());
	}

	@Test
	void countIsKeptWhenClaudeAnsweredButFailed() {
		when(packingAi.draftPackingList("Kyoto", "Japan", START.getMonth()))
				.thenThrow(new PlanGenerationException("cut off"));

		service.packingList(KYOTO_3_DAYS, "user-1");

		verify(limiter, never()).giveBack(any(), any());
		verify(saved, never()).save(any());
	}

	@Test
	void aiOffStillGivesWeatherAndEssentials() {
		PackingServiceImpl noAi = new PackingServiceImpl(Optional.empty(), saved, cityLocator, forecaster, limiter,
				json);

		PackingList list = noAi.packingList(KYOTO_3_DAYS, "user-1");

		assertThat(list.mustPackNote()).contains("switched off");
		assertThat(list.essentials()).extracting(Item::name).contains("Passport", "Bank card and some cash (JPY)",
				"Clothes for 3 days");
	}

	@Test
	void powerBankNoteHasFlightRulesAndChinaNeedsA3cMark() {
		Item japan = PackingServiceImpl.powerBank("Japan");
		assertThat(japan.name()).isEqualTo("Power bank (20,000 mAh or less)");
		assertThat(japan.reason()).contains("Cabin bag only").contains("use it on the plane").doesNotContain("3C");

		assertThat(PackingServiceImpl.powerBank("China").reason()).contains("Flights inside China: it needs a 3C mark.");
		assertThat(PackingServiceImpl.powerBank("Hong Kong").reason()).doesNotContain("3C");
	}

	@Test
	void cleanDropsBlankLongAndRepeatedItems() {
		AiPackingDraft messy = new AiPackingDraft(List.of(
				new AiPackingDraft.Item("  Plug adapter  ", " Type A. "),
				new AiPackingDraft.Item("plug adapter", "Again"),
				new AiPackingDraft.Item(" ", "No name"),
				new AiPackingDraft.Item("x".repeat(81), "Too long")));

		assertThat(PackingServiceImpl.clean(messy)).containsExactly(new Item("Plug adapter", "Type A."));
		assertThat(PackingServiceImpl.clean(new AiPackingDraft(null))).isEmpty();
	}

	@Test
	void forecastAddsWeatherItems() {
		when(forecaster.dailyForecast("Kyoto", "Japan")).thenReturn(Map.of(
				START, new Weather("Light rain", 3, 9),
				START.plusDays(1), new Weather("Cloudy", 2, 8)));

		PackingList list = service.packingList(KYOTO_3_DAYS, "user-1");

		assertThat(list.weather()).extracting(Item::name)
				.containsExactly("Umbrella or rain jacket", "Warm coat, hat and gloves");
		assertThat(list.weather().get(0).reason()).isEqualTo("Rain is forecast on 1 of your 2 forecast days.");
		assertThat(list.weatherNote()).isEqualTo("The forecast covers 2 of your 3 days so far.");
	}

	@Test
	void hotWeatherAndNoForecastYet() {
		assertThat(PackingServiceImpl.fromForecast(List.of(new Weather("Clear sky", 26, 33))))
				.extracting(Item::name).containsExactly("Sunscreen, sunglasses and a hat", "Refillable water bottle");

		PackingList list = service.packingList(KYOTO_3_DAYS, "user-1");
		assertThat(list.weather()).isEmpty();
		assertThat(list.weatherNote()).contains("9 days ahead");
	}

	@Test
	void sameCityInAnotherMonthIsADifferentList() {
		PackingRequest january = new PackingRequest("Japan", "Kyoto", LocalDate.of(2030, Month.JANUARY, 5),
				LocalDate.of(2030, Month.JANUARY, 6));
		PackingRequest july = new PackingRequest("Japan", "Kyoto", LocalDate.of(2030, Month.JULY, 5),
				LocalDate.of(2030, Month.JULY, 6));

		assertThat(PackingServiceImpl.cacheKey(january)).isEqualTo("japan|kyoto|1");
		assertThat(PackingServiceImpl.cacheKey(july)).isEqualTo("japan|kyoto|7");
	}
}
