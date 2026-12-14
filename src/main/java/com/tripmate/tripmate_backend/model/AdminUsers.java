package com.tripmate.tripmate_backend.model;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Every person and what they used, for the owner's admin page (most recently active first).
 *
 * @param planLimitPerUser each person's AI plans per 24 hours (AI_LIMIT_PER_USER)
 * @param note why emails are missing (Supabase couldn't be asked), or null
 */
public record AdminUsers(List<UserUsage> users, int planLimitPerUser, String note) {

	/**
	 * One person. Times are null when unknown (e.g. never logged in since sign-up).
	 *
	 * @param email null when Supabase couldn't be asked
	 * @param lastActive their latest AI plan, packing list, saved trip or login
	 * @param estimatedUsd their AI plans and packing lists at the average cost of each, or null if no cost is known
	 */
	public record UserUsage(String id, String email, OffsetDateTime joined, OffsetDateTime lastSignIn,
			OffsetDateTime lastActive, long aiPlansLast24h, long aiPlansThisMonth, long aiPlansTotal,
			long packingLists, long savedTrips, Double estimatedUsd) {
	}
}
