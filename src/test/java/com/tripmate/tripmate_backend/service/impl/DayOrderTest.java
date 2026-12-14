package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;

/** Days start at the place farthest from the hotel and end nearest it; times keep their slots. */
class DayOrderTest {

	private static final Stay SULE_SHANGRI_LA = new Stay("Sule Shangri-La", true, "Sule Shangri-La, Yangon", 16.7781,
			96.1586);

	private static Stop stop(String name, String time, String hours, double lat, double lng) {
		return new Stop(0, name, LocalTime.parse(time), hours, new Money(BigDecimal.ZERO, BigDecimal.ZERO), List.of(),
				lat, lng, null, null, false);
	}

	// Day 1 of the owner's Yangon plan (2026-12-14), in Claude's order (map points rounded for the test)
	private static final List<Stop> YANGON_DAY = List.of(
			stop("Sule Pagoda", "09:00", "6:00 AM – 7:00 PM", 16.7746, 96.1588),
			stop("Yangon City Hall", "10:15", "10:00 AM – 4:00 PM", 16.7735, 96.1600),
			stop("The Secretariat Yangon", "11:30", "9:00 AM – 5:00 PM", 16.7744, 96.1667),
			stop("Shwedagon Pagoda", "14:00", "4:00 AM – 10:00 PM", 16.7984, 96.1495));

	@Test
	void startsFarthestFromTheHotelAndEndsNearest() {
		List<Stop> ordered = DayOrder.farthestFirst(YANGON_DAY, SULE_SHANGRI_LA);

		assertThat(ordered).extracting(Stop::name).containsExactly("Shwedagon Pagoda", "The Secretariat Yangon",
				"Yangon City Hall", "Sule Pagoda");
		assertThat(ordered).extracting(s -> s.arriveAt().toString()).containsExactly("09:00", "10:15", "11:30",
				"14:00");
		assertThat(ordered).extracting(Stop::order).containsExactly(1, 2, 3, 4);
	}

	@Test
	void keepsTheOrderIfAPlaceWouldBeClosedAtItsNewTime() {
		List<Stop> day = List.of(
				stop("Near, opens late", "09:00", "6:00 AM – 7:00 PM", 16.7746, 96.1588),
				stop("Far, morning only", "10:00", "9:00 AM – 10:30 AM", 16.7984, 96.1495),
				stop("Middle", "13:00", "9:00 AM – 5:00 PM", 16.7744, 96.1667));

		// Farthest first would put "Far, morning only" at 09:00: fine. But "Near" would go to 13:00: fine too…
		assertThat(DayOrder.farthestFirst(day, SULE_SHANGRI_LA)).extracting(Stop::name)
				.containsExactly("Far, morning only", "Middle", "Near, opens late");

		List<Stop> closesEarly = List.of(
				stop("Middle, early only", "09:00", "9:00 AM – 10:00 AM", 16.7744, 96.1667),
				stop("Near", "10:00", "6:00 AM – 7:00 PM", 16.7746, 96.1588),
				stop("Far", "13:00", "9:00 AM – 5:00 PM", 16.7984, 96.1495));
		// …here "Middle, early only" would move to 10:00, when it's about to close: keep Claude's order
		assertThat(DayOrder.farthestFirst(closesEarly, SULE_SHANGRI_LA)).isSameAs(closesEarly);
	}

	@Test
	void withoutAHotelLocationNothingMoves() {
		assertThat(DayOrder.farthestFirst(YANGON_DAY, null)).isSameAs(YANGON_DAY);
		assertThat(DayOrder.farthestFirst(YANGON_DAY, new Stay("Somewhere", false, null, null, null)))
				.isSameAs(YANGON_DAY);
	}

	@Test
	void readsGoogleOpeningHours() {
		assertThat(DayOrder.openAt("9:00 AM – 5:00 PM", LocalTime.of(9, 0))).isTrue();
		assertThat(DayOrder.openAt("9:00 AM – 5:00 PM", LocalTime.of(16, 45))).isFalse(); // only 15 min left
		assertThat(DayOrder.openAt("9:00 AM – 5:00 PM", LocalTime.of(8, 0))).isFalse();
		assertThat(DayOrder.openAt("11:00 AM – 2:30 PM, 5:00 – 10:00 PM", LocalTime.of(18, 0))).isTrue();
		assertThat(DayOrder.openAt("11:00 AM – 2:30 PM, 5:00 – 10:00 PM", LocalTime.of(15, 0))).isFalse();
		assertThat(DayOrder.openAt("6:00 PM – 2:00 AM", LocalTime.of(23, 0))).isTrue(); // past midnight
		assertThat(DayOrder.openAt("09:00-17:00", LocalTime.of(12, 0))).isTrue();
		assertThat(DayOrder.openAt("Open 24 hours", LocalTime.of(3, 0))).isTrue();
		assertThat(DayOrder.openAt("Closed", LocalTime.of(12, 0))).isFalse();
		assertThat(DayOrder.openAt("Varies", LocalTime.of(12, 0))).isNull();
		assertThat(DayOrder.openAt("", LocalTime.of(12, 0))).isNull();
	}
}
