package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.PlaceCacheEntity;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.PriceList;
import com.tripmate.tripmate_backend.model.TransportMode;
import com.tripmate.tripmate_backend.model.TravelStyle;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.StopEditException;

/** Fake Google, rates and daily counter: never calls (or pays for) anything real. */
class StopEditorTest {

	private static final LocalMoney YEN = LocalMoney.of("JPY", new BigDecimal("0.009"));
	private static final LocalDate MONDAY = LocalDate.of(2027, 1, 4);
	private static final PriceList PRICES = new PriceList(meals(), meals(), meals(), bd(230), bd(500), bd(400),
			bd(30000), bd(8000), bd(20));
	/** A budget that no real calculation gives, to see whether the day was worked out again. */
	private static final Budget OLD = new Budget(YEN.money(1), YEN.money(1), YEN.money(1), YEN.money(3), "old");

	private final GooglePlaceVerifier places = mock(GooglePlaceVerifier.class);
	private final GoogleDailyUsage usage = mock(GoogleDailyUsage.class);
	private final ExchangeRateClient rates = mock(ExchangeRateClient.class);
	private final StopEditor editor = new StopEditor(places, usage, rates, new DailyCostCalculator(), 50);

	private static BigDecimal bd(double v) {
		return BigDecimal.valueOf(v);
	}

	private static PriceList.Meals meals() {
		return new PriceList.Meals(bd(800), bd(1200), bd(2500));
	}

	private static Stop stop(int order, String name, int hour, double lat, boolean added) {
		return new Stop(order, name, LocalTime.of(hour, 0), "9:00 AM – 5:00 PM", YEN.money(500), List.of(), lat,
				135.77, null, null, added);
	}

	private static TripPlan plan(PriceList prices, Stop... dayOneStops) {
		List<Day> days = List.of(
				new Day(1, MONDAY, new Weather("Sunny", 2, 9), List.of(dayOneStops), OLD),
				new Day(2, MONDAY.plusDays(1), new Weather("Sunny", 2, 9),
						List.of(stop(1, "Nijo Castle", 10, 35.014, false)), OLD));
		return new TripPlan("Japan", "Kyoto", MONDAY, MONDAY.plusDays(1), 2, TravelStyle.MIDRANGE,
				TransportMode.TRANSIT, null, "JPY", List.of(), List.of(), List.of(), days, null, prices);
	}

	private static TripPlan usualPlan() {
		return plan(PRICES, stop(1, "Kinkaku-ji", 9, 35.00, false), stop(2, "Ryoan-ji", 13, 35.02, false),
				stop(3, "Arashiyama", 16, 35.04, false));
	}

	/** A cached Google place as GooglePlaceVerifier returns it. */
	private static PlaceCacheEntity google(String name, double lat, String openDays) {
		PlaceCacheEntity p = new PlaceCacheEntity("key-" + name);
		p.update(true, "id-" + name, name, "Kyoto", "OPERATIONAL", openDays,
				"Monday: 10:00 AM – 6:00 PM\nTuesday: 10:00 AM – 6:00 PM\nWednesday: 10:00 AM – 6:00 PM\n"
						+ "Thursday: 10:00 AM – 6:00 PM\nFriday: 10:00 AM – 6:00 PM\nSaturday: 10:00 AM – 6:00 PM\n"
						+ "Sunday: Closed",
				null, lat, 135.77, "places/id/photos/1", "Jane Doe", OffsetDateTime.now());
		return p;
	}

	@BeforeEach
	void defaults() {
		when(places.isConfigured()).thenReturn(true);
		when(rates.toSgd("JPY")).thenReturn(Optional.of(new BigDecimal("0.009")));
		when(usage.countOne(StopEditor.USAGE_KIND, 50)).thenReturn(true);
	}

	private void googleFinds(String typed, PlaceCacheEntity place) {
		when(places.findOne(eq(typed), any(PlanRequest.class), any(BooleanSupplier.class))).thenReturn(place);
	}

	@Test
	void addedStopGoesWhereItAddsLeastTravelAtATimeBetweenItsNeighbours() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, "1,2,3,4,5,6"));

		TripPlan changed = editor.addStop(usualPlan(), 1, " nishiki ");

		List<Stop> stops = changed.days().get(0).stops();
		assertThat(stops).extracting(Stop::name)
				.containsExactly("Kinkaku-ji", "Nishiki Market", "Ryoan-ji", "Arashiyama");
		assertThat(stops).extracting(Stop::order).containsExactly(1, 2, 3, 4);
		Stop added = stops.get(1);
		assertThat(added.arriveAt()).isEqualTo(LocalTime.of(11, 0));
		assertThat(added.addedByYou()).isTrue();
		assertThat(added.openingHours()).isEqualTo("10:00 AM – 6:00 PM"); // Monday's hours
		assertThat(added.entryFee().local()).isZero(); // unknown: not counted
		assertThat(added.photoPlaceId()).isEqualTo("id-Nishiki Market");
		assertThat(stops.get(0).addedByYou()).isFalse();
	}

	@Test
	void theDaysCostIsWorkedOutAgainAndOtherDaysStay() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, null));
		TripPlan before = usualPlan();

		TripPlan changed = editor.addStop(before, 1, "nishiki");

		Budget budget = changed.days().get(0).budget();
		assertThat(budget).isNotEqualTo(OLD);
		// 2 travellers × (800 + 1200 + 2500); entry 3 × 500 × 2 (the new stop's fee isn't known)
		assertThat(budget.food().local()).isEqualByComparingTo("9000");
		assertThat(budget.entry().local()).isEqualByComparingTo("3000");
		assertThat(budget.transportNote()).contains("public transport ride");
		assertThat(changed.days().get(1)).isEqualTo(before.days().get(1));
		assertThat(changed.prices()).isEqualTo(PRICES);
	}

	@Test
	void aPlaceFarOutGoesLastAndNearTheStartGoesFirst() {
		googleFinds("far", google("Far Shrine", 35.10, null));
		googleFinds("south", google("Fushimi Inari", 34.95, null));

		List<Stop> last = editor.addStop(usualPlan(), 1, "far").days().get(0).stops();
		List<Stop> first = editor.addStop(usualPlan(), 1, "south").days().get(0).stops();

		assertThat(last.get(3).name()).isEqualTo("Far Shrine");
		assertThat(last.get(3).arriveAt()).isEqualTo(LocalTime.of(17, 30));
		assertThat(first.get(0).name()).isEqualTo("Fushimi Inari");
		assertThat(first.get(0).arriveAt()).isEqualTo(LocalTime.of(7, 30));
	}

	private static TripPlan nearHotel(Stop... dayOneStops) {
		TripPlan p = plan(PRICES, dayOneStops);
		return new TripPlan(p.country(), p.city(), p.startDate(), p.endDate(), p.travelers(), p.style(), p.transport(),
				new TripPlan.Stay("Hotel", true, "Hotel Kyoto", 34.99, 135.77), p.localCurrency(), p.thingsToBring(),
				p.mustTryFood(), p.carRental(), p.days(), null, PRICES);
	}

	private static Stop allDay(int order, String name, int hour, double lat) {
		return new Stop(order, name, LocalTime.of(hour, 0), "Open 24 hours", YEN.money(500), List.of(), lat, 135.77,
				null, null, false);
	}

	@Test
	void withAKnownHotelTheDayStartsFarthestFromItAndEndsNearest() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, "1,2,3,4,5,6"));
		TripPlan plan = nearHotel(allDay(1, "Kinkaku-ji", 9, 35.00), allDay(2, "Ryoan-ji", 13, 35.02),
				allDay(3, "Arashiyama", 16, 35.04));

		List<Stop> stops = editor.addStop(plan, 1, "nishiki").days().get(0).stops();

		// farthest (Arashiyama, 35.04) first, nearest (Kinkaku-ji, 35.00) last; the day's times stay in place
		assertThat(stops).extracting(Stop::name)
				.containsExactly("Arashiyama", "Ryoan-ji", "Nishiki Market", "Kinkaku-ji");
		assertThat(stops).extracting(s -> s.arriveAt().toString()).containsExactly("09:00", "13:00", "16:00", "17:30");
		assertThat(stops).extracting(Stop::order).containsExactly(1, 2, 3, 4);
		assertThat(stops.get(2).addedByYou()).isTrue();
	}

	@Test
	void theDayKeepsItsOrderIfThatWouldSendSomeoneToAClosedPlace() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, "1,2,3,4,5,6"));
		// Kinkaku-ji closes at 5 PM, and the nearest place would get the day's last time (17:30)
		TripPlan plan = nearHotel(stop(1, "Kinkaku-ji", 9, 35.00, false), stop(2, "Ryoan-ji", 13, 35.02, false),
				stop(3, "Arashiyama", 16, 35.04, false));

		List<Stop> stops = editor.addStop(plan, 1, "nishiki").days().get(0).stops();

		assertThat(stops).extracting(Stop::name)
				.containsExactly("Kinkaku-ji", "Ryoan-ji", "Arashiyama", "Nishiki Market");
	}

	@Test
	void placesGoogleCantFindOrThatAreClosedThatDayAreRefused() {
		PlaceCacheEntity missing = new PlaceCacheEntity("key-x");
		missing.update(false, null, null, null, null, null, null, null, null, null, null, null, OffsetDateTime.now());
		googleFinds("nowhere", missing);
		googleFinds("sunday only", google("Sunday Market", 35.01, "0")); // day 1 is a Monday

		assertThatThrownBy(() -> editor.addStop(usualPlan(), 1, "nowhere"))
				.isInstanceOf(StopEditException.class).hasMessageContaining("couldn't find “nowhere” in Kyoto");
		assertThatThrownBy(() -> editor.addStop(usualPlan(), 1, "sunday only"))
				.isInstanceOf(StopEditException.class).hasMessageContaining("closed on Mondays");
	}

	@Test
	void aPlaceAlreadyInTheTripIsRefused() {
		googleFinds("nijo", google("Nijo Castle", 35.03, null));

		assertThatThrownBy(() -> editor.addStop(usualPlan(), 1, "nijo"))
				.isInstanceOf(StopEditException.class).hasMessageContaining("already in your plan on day 2");
	}

	@Test
	void dailyCapOrGoogleDownSaysTryLater() {
		when(places.findOne(eq("capped"), any(), any())).thenThrow(new GooglePlaceVerifier.GoogleCapReached());
		when(places.findOne(eq("down"), any(), any())).thenThrow(new PlanGenerationException("down", null));

		assertThatThrownBy(() -> editor.addStop(usualPlan(), 1, "capped"))
				.isInstanceOfSatisfying(StopEditException.class, e -> assertThat(e.isUnavailable()).isTrue())
				.hasMessageContaining("used up");
		assertThatThrownBy(() -> editor.addStop(usualPlan(), 1, "down"))
				.isInstanceOfSatisfying(StopEditException.class, e -> assertThat(e.isUnavailable()).isTrue());
	}

	@Test
	void theCountIsOnlyAskedForWhenGoogleIsReallyCalled() {
		when(places.findOne(eq("nishiki"), any(), any())).thenAnswer(call -> {
			assertThat(((BooleanSupplier) call.getArgument(2)).getAsBoolean()).isTrue();
			return google("Nishiki Market", 35.01, null);
		});

		editor.addStop(usualPlan(), 1, "nishiki");

		verify(usage).countOne(StopEditor.USAGE_KIND, 50);
	}

	@Test
	void aFullDayOrAMissingDayIsRefusedBeforeAskingGoogle() {
		List<Stop> eight = new ArrayList<>();
		for (int i = 0; i < StopEditor.MAX_STOPS_PER_DAY; i++) {
			eight.add(stop(i + 1, "Place " + i, 8 + i, 35.0 + i / 100.0, false));
		}
		TripPlan full = plan(PRICES, eight.toArray(Stop[]::new));

		assertThatThrownBy(() -> editor.addStop(full, 1, "nishiki")).hasMessageContaining("already has 8 stops");
		assertThatThrownBy(() -> editor.addStop(usualPlan(), 9, "nishiki")).hasMessageContaining("no day 9");
		assertThatThrownBy(() -> editor.addStop(usualPlan(), 1, " ")).hasMessageContaining("Type the name");
		verify(places, never()).findOne(anyString(), any(), any());
	}

	@Test
	void noTimeLeftInTheDayIsRefused() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, null));
		TripPlan packed = plan(PRICES, new Stop(1, "Early", LocalTime.of(7, 10), "", YEN.money(0), List.of(), 35.0,
				135.77, null, null, false), new Stop(2, "Late", LocalTime.of(7, 40), "", YEN.money(0), List.of(), 35.02,
				135.77, null, null, false), new Stop(3, "Night", LocalTime.of(21, 50), "", YEN.money(0), List.of(), 35.04,
				135.77, null, null, false));

		// 07:40–21:50 has room, so it goes there; the full-day case is covered by timeAt below
		assertThat(editor.addStop(packed, 1, "nishiki").days().get(0).stops()).hasSize(4);
		assertThat(StopEditor.timeAt(List.of(new Stop(1, "A", LocalTime.of(7, 20), "", YEN.money(0), List.of())), 0))
				.isNull();
		assertThat(StopEditor.timeAt(List.of(new Stop(1, "A", LocalTime.of(21, 45), "", YEN.money(0), List.of())), 1))
				.isNull();
	}

	@Test
	void anyStopCanBeRemovedAndTheDayIsWorkedOutAgain() {
		TripPlan withMine = plan(PRICES, stop(1, "Kinkaku-ji", 9, 35.00, false), stop(2, "My Cafe", 11, 35.01, true),
				stop(3, "Ryoan-ji", 13, 35.02, false));

		TripPlan changed = editor.removeStop(withMine, 1, 2);
		TripPlan noClaude = editor.removeStop(withMine, 1, 1); // one of Claude's

		assertThat(changed.days().get(0).stops()).extracting(Stop::name).containsExactly("Kinkaku-ji", "Ryoan-ji");
		assertThat(changed.days().get(0).stops()).extracting(Stop::order).containsExactly(1, 2);
		assertThat(changed.days().get(0).budget()).isNotEqualTo(OLD);
		assertThat(noClaude.days().get(0).stops()).extracting(Stop::name).containsExactly("My Cafe", "Ryoan-ji");
		// 2 travellers × 500 for each stop left: My Cafe was added (its 500 is only test data) and Ryoan-ji
		assertThat(noClaude.days().get(0).budget().entry().local()).isEqualByComparingTo("2000");
		assertThatThrownBy(() -> editor.removeStop(withMine, 1, 9)).hasMessageContaining("isn't in day 1");
	}

	@Test
	void removingTheLastStopLeavesAnEmptyDayThatOnlyCountsMeals() {
		TripPlan one = plan(PRICES, stop(1, "Kinkaku-ji", 9, 35.00, false));

		Day empty = editor.removeStop(one, 1, 1).days().get(0);

		assertThat(empty.stops()).isEmpty();
		assertThat(empty.budget().transport().local()).isZero();
		assertThat(empty.budget().food().local()).isEqualByComparingTo("9000");
		assertThat(empty.budget().transportNote()).isEqualTo(StopEditor.NO_PLACES);
	}

	@Test
	void aPlaceCanBeAddedToAnEmptyDay() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, null));
		TripPlan emptied = editor.removeStop(plan(PRICES, stop(1, "Kinkaku-ji", 9, 35.00, false)), 1, 1);

		List<Stop> stops = editor.addStop(emptied, 1, "nishiki").days().get(0).stops();

		assertThat(stops).singleElement().satisfies(s -> {
			assertThat(s.name()).isEqualTo("Nishiki Market");
			assertThat(s.arriveAt()).isEqualTo(LocalTime.of(10, 0));
		});
	}

	@Test
	void olderPlansWithoutPricesKeepTheirBudgetWithANote() {
		googleFinds("nishiki", google("Nishiki Market", 35.01, null));
		TripPlan old = plan(null, stop(1, "Kinkaku-ji", 9, 35.00, false));

		Budget budget = editor.addStop(old, 1, "nishiki").days().get(0).budget();

		assertThat(budget.total()).isEqualTo(OLD.total());
		assertThat(budget.transportNote()).isEqualTo("old" + StopEditor.NOT_UPDATED);
	}

	@Test
	void aBrokenPlanIsRefused() {
		TripPlan noDays = new TripPlan("Japan", "Kyoto", MONDAY, MONDAY, 1, null, null, null, "JPY", List.of(),
				List.of(), List.of(), List.of());

		assertThatThrownBy(() -> editor.addStop(noDays, 1, "nishiki")).hasMessageContaining("can't be changed");
		assertThatThrownBy(() -> editor.addStop(null, 1, "nishiki")).isInstanceOf(StopEditException.class);
		verify(usage, never()).countOne(anyString(), anyInt());
	}
}
