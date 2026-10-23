package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** A saved trip: summary for lists, plus the full plan when one trip is opened. */
public final class SavedTrip {

	public record Summary(Long id, String country, String city, LocalDate startDate, LocalDate endDate,
			int days, OffsetDateTime savedAt) {
	}

	public record Full(Summary summary, TripPlan plan) {
	}

	private SavedTrip() {
	}
}
