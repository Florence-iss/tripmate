package com.tripmate.tripmate_backend.service.impl;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;

/**
 * Puts a day's stops in the owner's preferred order: the place farthest from where the traveller stays first,
 * then nearer and nearer, so the day ends close to the hotel. The day's arrival times stay the same and are given
 * out in the new order. A day is only reordered when the hotel and every stop have a map location, and no place
 * would be closed at its new time (when it was open at its old one); otherwise it keeps its order.
 */
final class DayOrder {

	/** A place should still be open this long after the traveller arrives. */
	static final int MINUTES_BEFORE_CLOSING = 30;

	private static final Pattern RANGE = Pattern.compile(
			"(\\d{1,2})(?::(\\d{2}))?\\s*([AP]M)?\\s*[–—-]\\s*(\\d{1,2})(?::(\\d{2}))?\\s*([AP]M)?");

	private DayOrder() {
	}

	static List<Stop> farthestFirst(List<Stop> stops, Stay stay) {
		if (stay == null || !stay.hasLocation() || stops.size() < 2
				|| stops.stream().anyMatch(s -> s.latitude() == null || s.longitude() == null || s.arriveAt() == null)) {
			return stops;
		}
		List<Stop> byDistance = new ArrayList<>(stops);
		byDistance.sort(Comparator.comparingDouble((Stop s) -> straightKm(stay, s)).reversed()); // stable for ties
		List<LocalTime> times = stops.stream().map(Stop::arriveAt).sorted().toList();
		List<Stop> result = new ArrayList<>();
		for (int i = 0; i < byDistance.size(); i++) {
			Stop s = byDistance.get(i);
			LocalTime time = times.get(i);
			if (Boolean.FALSE.equals(openAt(s.openingHours(), time))
					&& !Boolean.FALSE.equals(openAt(s.openingHours(), s.arriveAt()))) {
				return stops; // the new order would send someone to a closed place
			}
			result.add(new Stop(i + 1, s.name(), time, s.openingHours(), s.entryFee(), s.limits(), s.latitude(),
					s.longitude(), s.photoPlaceId(), s.photoCredit(), s.addedByYou()));
		}
		return result;
	}

	/** Distance as the crow flies; only the order matters here. */
	private static double straightKm(Stay stay, Stop s) {
		double dLat = Math.toRadians(s.latitude() - stay.latitude());
		double dLng = Math.toRadians(s.longitude() - stay.longitude());
		double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(stay.latitude()))
				* Math.cos(Math.toRadians(s.latitude())) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
		return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
	}

	/**
	 * Whether a place with these hours (Google's text, e.g. "9:00 AM – 5:00 PM", "6:00 AM – 12:00 PM, 1:00 – 5:00 PM",
	 * "Open 24 hours", "Closed", or "09:00-17:00") is open at this time and for at least MINUTES_BEFORE_CLOSING after.
	 * Null when the text can't be read.
	 */
	static Boolean openAt(String hours, LocalTime time) {
		if (hours == null || hours.isBlank() || time == null) {
			return null;
		}
		String text = hours.replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
				.toUpperCase(Locale.ROOT).trim();
		if (text.contains("24 HOURS")) {
			return true;
		}
		if (text.equals("CLOSED")) {
			return false;
		}
		int at = time.getHour() * 60 + time.getMinute();
		Matcher m = RANGE.matcher(text);
		boolean any = false;
		while (m.find()) {
			String endHalf = m.group(6);
			String startHalf = m.group(3) != null ? m.group(3) : endHalf;
			Integer end = minutes(m.group(4), m.group(5), endHalf);
			Integer start = minutes(m.group(1), m.group(2), startHalf);
			if (start == null || end == null) {
				continue;
			}
			if (m.group(3) == null && endHalf != null && start > end) {
				start = minutes(m.group(1), m.group(2), "PM".equals(endHalf) ? "AM" : "PM"); // "11:00 – 2:00 PM"
			}
			any = true;
			int close = end <= start ? end + 24 * 60 : end; // past midnight
			if ((at >= start && at <= close - MINUTES_BEFORE_CLOSING)
					|| (close > 24 * 60 && at + 24 * 60 <= close - MINUTES_BEFORE_CLOSING)) {
				return true;
			}
		}
		return any ? false : null;
	}

	/** Minutes after midnight for "9", "30", "PM"; null if impossible. */
	private static Integer minutes(String hour, String minute, String half) {
		int h = Integer.parseInt(hour);
		int min = minute == null ? 0 : Integer.parseInt(minute);
		if (min > 59 || h > 24 || (half != null && (h < 1 || h > 12))) {
			return null;
		}
		if (half != null) {
			h = h % 12 + ("PM".equals(half) ? 12 : 0);
		}
		return h * 60 + min;
	}
}
