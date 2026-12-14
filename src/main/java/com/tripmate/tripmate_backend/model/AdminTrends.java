package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;
import java.util.List;

/**
 * Day-by-day use for the owner's admin report, from `from` to `to` (UTC days, both included).
 *
 * @param totals the whole period; its activeUsers counts each person once
 * @param plannedPlaces cities Claude planned most (counted since the admin report started)
 * @param savedPlaces cities in the most saved trips
 * @param countingSince first day with Google, cost and failure counts, or null
 */
public record AdminTrends(int days, LocalDate from, LocalDate to, List<Day> daily, Day totals,
		List<Place> plannedPlaces, List<Place> savedPlaces, LocalDate countingSince) {

	/**
	 * One day (day is null for the totals).
	 *
	 * @param signups null when Supabase couldn't be asked
	 * @param activeUsers different people who made an AI plan or packing list
	 * @param googleCalls paid Google calls of every kind
	 */
	public record Day(LocalDate day, long aiPlans, long samplePlans, long failedPlans, long packingLists,
			long tripsSaved, Long signups, long activeUsers, double claudeUsd, long googleCalls) {
	}

	public record Place(String name, long count) {
	}
}
