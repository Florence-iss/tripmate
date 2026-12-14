package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * What the owner's admin page shows: people, what they did, what it cost and how close today is to each cap.
 * "Today", "last 7 days" (today and the 6 days before) and "this month" are UTC calendar days. Money figures are
 * estimates from our own counts; the real bills are in Anthropic's and Google's consoles.
 *
 * @param countingSince first day with Google, cost and failure counts (they started with the admin page), or null
 */
public record AdminSummary(OffsetDateTime madeAt, LocalDate countingSince, Users users, List<Activity> activity,
		Claude claude, List<GoogleUse> google, List<Limit> limits) {

	/**
	 * People. The login counts come from Supabase and are null when it can't be asked (no secret key, or it failed).
	 *
	 * @param signedInLast7Days logged in during the last 7 days
	 * @param madeAiPlanLast7Days different people who made at least one AI plan in the last 7 days
	 */
	public record Users(Integer total, Integer newLast7Days, Integer newThisMonth, Integer signedInLast7Days,
			long madeAiPlanLast7Days, long withSavedTrips, String note) {
	}

	public record Activity(String label, long today, long last7Days, long thisMonth) {
	}

	public record Spend(long calls, double usd) {
	}

	/**
	 * Claude calls and their estimated cost.
	 *
	 * @param averagePlanUsd this month's AI plan cost divided by this month's AI plans (retries included), or null
	 * @param model the model of the latest call, or null if none yet
	 */
	public record Claude(Spend today, Spend last7Days, Spend thisMonth, Double averagePlanUsd, String model) {
	}

	/**
	 * Calls of one of Google's prices this month, against its free monthly allowance.
	 *
	 * @param googleName the price's name on Google's price list, e.g. "Text Search Enterprise"
	 * @param parts what the calls were for, e.g. "Place checks 120 · Restaurant searches 4"
	 * @param estimatedUsd what this month's calls beyond the free allowance cost so far
	 */
	public record GoogleUse(String label, String googleName, long today, long thisMonth, int freePerMonth,
			double usdPer1000, double estimatedUsd, String parts) {
	}

	/** One cap: how much of it is used now. period says over what, e.g. "last 24 hours" or "today (UTC)". */
	public record Limit(String label, long used, int limit, String period) {
	}
}
