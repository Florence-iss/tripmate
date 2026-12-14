package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import com.tripmate.tripmate_backend.model.PlaceCacheEntity;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.StopEditException;

/**
 * Lets the traveller add their own stops to a plan's day, and remove any stop (Claude's too). A new stop is checked
 * on Google like Claude's stops (it must exist, be open for business and open on that weekday, and not already be
 * in the trip), goes where it adds the least travel to the day's route, gets a time between its neighbours, and
 * the day's cost is worked out again. Its entry fee isn't known (Google doesn't have fees), so it counts as 0 and
 * the app says so.
 * <p>
 * Google lookups are cached; only uncached ones are paid and counted, at most ADD_STOP_LIMIT_PER_DAY (50) a day.
 */
@Service
public class StopEditor {

	private static final Logger log = LoggerFactory.getLogger(StopEditor.class);

	static final int MAX_STOPS_PER_DAY = 8;
	static final int MAX_DAYS = 60;
	static final String USAGE_KIND = "ADD_STOP";
	/** Times are kept between these (minutes after midnight): 07:00 to 22:00. */
	static final int EARLIEST = 7 * 60;
	static final int LATEST = 22 * 60;
	/** At least this many minutes between stops; a new last (or first) stop goes this long after (before). */
	static final int MIN_GAP = 30;
	static final int USUAL_GAP = 90;
	static final String NOT_UPDATED = " (not updated for stops you changed)";
	static final String NO_PLACES = "No places planned, so no trips counted";

	private final GooglePlaceVerifier places;
	private final GoogleDailyUsage usage;
	private final ExchangeRateClient rates;
	private final DailyCostCalculator costs;
	private final int perDay;
	private UsageStats stats; // null = not counted (tests)

	public StopEditor(GooglePlaceVerifier places, GoogleDailyUsage usage, ExchangeRateClient rates,
			DailyCostCalculator costs, @Value("${tripmate.stops.add-limit-per-day:50}") int perDay) {
		this.places = places;
		this.usage = usage;
		this.rates = rates;
		this.costs = costs;
		this.perDay = perDay;
	}

	/** Counts places added and removed for the admin page; missing in some tests. */
	@Autowired(required = false)
	void setUsageStats(UsageStats stats) {
		this.stats = stats;
	}

	private void count(String name) {
		if (stats != null) {
			stats.add(name);
		}
	}

	public TripPlan addStop(TripPlan plan, int dayNumber, String typedName) {
		check(plan);
		Day day = dayOf(plan, dayNumber);
		String name = typedName == null ? "" : typedName.strip().replaceAll("\\s+", " ");
		if (name.length() < 2 || name.length() > 200) {
			throw new StopEditException("Type the name of the place to add.");
		}
		if (day.stops().size() >= MAX_STOPS_PER_DAY) {
			throw new StopEditException("Day " + dayNumber + " already has " + MAX_STOPS_PER_DAY
					+ " stops. Remove one you added first.");
		}
		if (!places.isConfigured()) {
			throw StopEditException.unavailable("Adding stops isn't available right now.");
		}

		PlaceCacheEntity place;
		try {
			place = places.findOne(name, requestOf(plan), () -> usage.countOne(USAGE_KIND, perDay));
		}
		catch (GooglePlaceVerifier.GoogleCapReached e) {
			log.info("Stop checks paused until tomorrow (UTC): {} Google lookups used today", perDay);
			throw StopEditException.unavailable("Today's place checks are used up. Please try again tomorrow.");
		}
		catch (PlanGenerationException e) {
			log.warn("Could not check stop '{}': {}", name, e.getMessage());
			throw StopEditException.unavailable("We couldn't reach Google to check this place. "
					+ "Please try again in a minute.");
		}

		String problem = GooglePlaceVerifier.dropReason(place, day.date());
		if (problem == null && place.getLatitude() == null) {
			problem = "not found on Google Places";
		}
		if (problem != null) {
			throw new StopEditException(explain(problem, name, plan.city(), day));
		}
		alreadyInTrip(plan, place).ifPresent(where -> {
			throw new StopEditException(place.getName() + " is already in your plan on day " + where + ".");
		});

		String hours = day.date() == null ? null : GooglePlaceVerifier.hoursOn(place, day.date().getDayOfWeek());
		Stop added = new Stop(0, place.getName(), null, hours == null ? "" : hours, zero(), List.of(),
				place.getLatitude(), place.getLongitude(),
				place.getPhotoName() == null ? null : place.getGooglePlaceId(), place.getPhotoCredit(), true);
		List<Stop> stops = insert(day.stops(), added, plan.stay());
		if (stops == null) {
			throw new StopEditException("Day " + dayNumber + " has no free time left for another stop.");
		}
		stops = DayOrder.farthestFirst(stops, plan.stay()); // the whole day again: farthest from the hotel first
		count(UsageStats.STOP_ADDED);
		return withDay(plan, day, stops);
	}

	/**
	 * Removes a stop the traveller doesn't want, Claude's or their own. A day may end up with no stops (then it only
	 * counts meals); the traveller can add their own places to it.
	 */
	public TripPlan removeStop(TripPlan plan, int dayNumber, int order) {
		check(plan);
		Day day = dayOf(plan, dayNumber);
		Stop stop = day.stops().stream().filter(s -> s.order() == order).findFirst()
				.orElseThrow(() -> new StopEditException("That stop isn't in day " + dayNumber + "."));
		List<Stop> stops = new ArrayList<>(day.stops());
		stops.remove(stop);
		count(UsageStats.STOP_REMOVED);
		return withDay(plan, day, stops);
	}

	private TripPlan withDay(TripPlan plan, Day day, List<Stop> stops) {
		List<Stop> numbered = new ArrayList<>();
		for (int i = 0; i < stops.size(); i++) {
			numbered.add(stops.get(i).withOrder(i + 1));
		}
		Day changed = new Day(day.dayNumber(), day.date(), day.weather(), numbered, budgetFor(plan, day, numbered));
		return plan.withDays(plan.days().stream().map(d -> d == day ? changed : d).toList());
	}

	/** The day's cost worked out again; plans saved before prices were kept just say it wasn't updated. */
	private Budget budgetFor(TripPlan plan, Day day, List<Stop> stops) {
		if (plan.prices() == null || plan.localCurrency() == null) {
			Budget old = day.budget();
			if (old == null || old.transportNote() == null || old.transportNote().endsWith(NOT_UPDATED)) {
				return old;
			}
			return new Budget(old.entry(), old.food(), old.transport(), old.total(), old.transportNote() + NOT_UPDATED);
		}
		Budget budget = costs.dayBudget(stops, plan.prices(), requestOf(plan),
				LocalMoney.of(plan.localCurrency(), rate(plan)), plan.stay());
		return stops.isEmpty()
				? new Budget(budget.entry(), budget.food(), budget.transport(), budget.total(), NO_PLACES)
				: budget;
	}

	/** Today's rate (cached by ExchangeRateClient); if unavailable, the one the plan's amounts were made with. */
	private BigDecimal rate(TripPlan plan) {
		try {
			Optional<BigDecimal> live = rates.toSgd(plan.localCurrency());
			if (live.isPresent()) {
				return live.get();
			}
		}
		catch (RestClientException e) {
			log.warn("Exchange rate unavailable, using the plan's own: {}", e.getMessage());
		}
		return plan.days().stream().map(Day::budget).filter(b -> b != null && b.total() != null)
				.map(Budget::total)
				.filter(m -> m.sgd() != null && m.local() != null && m.local().signum() > 0)
				.map(m -> m.sgd().divide(m.local(), 10, RoundingMode.HALF_UP))
				.findFirst().orElse(BigDecimal.ONE);
	}

	/**
	 * The day's stops with the new one where it adds the least travel (hotel → stops → hotel when the hotel is
	 * known), at a time between its neighbours. Null if no place in the day has room for it.
	 */
	static List<Stop> insert(List<Stop> stops, Stop added, TripPlan.Stay stay) {
		Double[] hotel = stay != null && stay.hasLocation() ? new Double[] { stay.latitude(), stay.longitude() } : null;
		Double[] here = { added.latitude(), added.longitude() };
		int best = -1;
		LocalTime bestTime = null;
		double bestExtra = Double.MAX_VALUE;
		for (int i = stops.size(); i >= 0; i--) { // from the end, so ties go last
			LocalTime time = timeAt(stops, i);
			if (time == null) {
				continue;
			}
			Double[] before = i > 0 ? point(stops.get(i - 1)) : hotel;
			Double[] after = i < stops.size() ? point(stops.get(i)) : hotel;
			double extra = km(before, here) + km(here, after) - km(before, after);
			if (extra < bestExtra - 0.01) {
				best = i;
				bestTime = time;
				bestExtra = extra;
			}
		}
		if (best < 0) {
			return null;
		}
		List<Stop> result = new ArrayList<>(stops);
		result.add(best, new Stop(0, added.name(), bestTime, added.openingHours(), added.entryFee(), added.limits(),
				added.latitude(), added.longitude(), added.photoPlaceId(), added.photoCredit(), true));
		return result;
	}

	/** A time for a stop put before stops[i] (i = size: at the end), or null if there's no room there. */
	static LocalTime timeAt(List<Stop> stops, int i) {
		Integer before = i > 0 ? minutes(stops.get(i - 1).arriveAt()) : null;
		Integer after = i < stops.size() ? minutes(stops.get(i).arriveAt()) : null;
		int time;
		if (before == null && after == null) {
			time = 10 * 60;
		}
		else if (before == null) {
			time = Math.max(EARLIEST, after - USUAL_GAP);
			if (time > after - MIN_GAP) {
				return null;
			}
		}
		else if (after == null) {
			time = Math.min(LATEST, before + USUAL_GAP);
			if (time < before + MIN_GAP) {
				return null;
			}
		}
		else {
			if (after - before < 2 * MIN_GAP) {
				return null;
			}
			int middle = (before + after) / 2;
			int rounded = middle - middle % 15;
			time = rounded >= before + MIN_GAP ? rounded : middle;
		}
		return LocalTime.of(time / 60, time % 60);
	}

	private static Integer minutes(LocalTime t) {
		return t == null ? null : t.getHour() * 60 + t.getMinute();
	}

	private static Double[] point(Stop s) {
		return new Double[] { s.latitude(), s.longitude() };
	}

	/** Road km between two points; 0 if either is unknown (then every place in the day looks the same). */
	private static double km(Double[] a, Double[] b) {
		if (a == null || b == null) {
			return 0;
		}
		Double km = DailyCostCalculator.roadKm(a[0], a[1], b[0], b[1]);
		return km == null ? 0 : km;
	}

	/** The day number where this place already is (same Google place, name or spot), if anywhere. */
	private static Optional<Integer> alreadyInTrip(TripPlan plan, PlaceCacheEntity place) {
		for (Day d : plan.days()) {
			for (Stop s : d.stops()) {
				boolean samePhotoPlace = s.photoPlaceId() != null && s.photoPlaceId().equals(place.getGooglePlaceId());
				boolean sameName = s.name() != null && s.name().equalsIgnoreCase(place.getName());
				boolean sameSpot = s.latitude() != null && s.longitude() != null
						&& Math.abs(s.latitude() - place.getLatitude()) < 0.00002
						&& Math.abs(s.longitude() - place.getLongitude()) < 0.00002;
				if (samePhotoPlace || sameName || sameSpot) {
					return Optional.of(d.dayNumber());
				}
			}
		}
		return Optional.empty();
	}

	private static String explain(String problem, String name, String city, Day day) {
		if (problem.startsWith("not found")) {
			return "We couldn't find “" + name + "” in " + city + " on Google. Try its full name, or pick it from "
					+ "the list as you type.";
		}
		if (problem.equals("permanently closed")) {
			return "“" + name + "” has closed for good, says Google.";
		}
		if (problem.equals("temporarily closed")) {
			return "“" + name + "” is closed for now, says Google.";
		}
		LocalDate date = day.date();
		String weekday = date == null ? "that day"
				: date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + "s";
		return "“" + name + "” is closed on " + weekday + ", so it can't go on day " + day.dayNumber()
				+ ". Try another day.";
	}

	private static Money zero() {
		return new Money(BigDecimal.ZERO, BigDecimal.ZERO.setScale(2));
	}

	private static PlanRequest requestOf(TripPlan plan) {
		return new PlanRequest(plan.country(), plan.city(), plan.startDate(), plan.endDate(), plan.travelers(),
				plan.style(), plan.transport(), plan.stay() == null ? null : plan.stay().requested());
	}

	private static Day dayOf(TripPlan plan, int dayNumber) {
		return plan.days().stream().filter(d -> d != null && d.dayNumber() == dayNumber).findFirst()
				.orElseThrow(() -> new StopEditException("This plan has no day " + dayNumber + "."));
	}

	/** The plan must be whole enough to change (it comes from the app). */
	private static void check(TripPlan plan) {
		boolean ok = plan != null && plan.days() != null && !plan.days().isEmpty() && plan.days().size() <= MAX_DAYS
				&& plan.city() != null && !plan.city().isBlank() && plan.city().length() <= 100
				&& plan.country() != null && !plan.country().isBlank() && plan.country().length() <= 100
				&& plan.startDate() != null && plan.endDate() != null
				&& plan.days().stream().allMatch(d -> d != null && d.stops() != null
						&& d.stops().size() <= MAX_STOPS_PER_DAY && d.stops().stream().allMatch(s -> s != null));
		if (!ok) {
			throw new StopEditException("This plan can't be changed. Please make the plan again.");
		}
	}
}
