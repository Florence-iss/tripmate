package com.tripmate.tripmate_backend.service;

/** The logged-in user's account as a whole. */
public interface AccountService {

	/**
	 * Deletes everything TripMate keeps about the user (saved trips, AI usage records) and their Supabase login.
	 * Either all of it goes, or (if Supabase can't be reached) nothing does and the user can try again.
	 *
	 * @throws AccountDeletionException if the login could not be deleted
	 */
	void deleteAccount(String userId);
}
