package com.tripmate.tripmate_backend.service;

/** The account could not be deleted; nothing was deleted, so the user can try again. */
public class AccountDeletionException extends RuntimeException {

	private final boolean notSetUp;

	private AccountDeletionException(String message, Throwable cause, boolean notSetUp) {
		super(message, cause);
		this.notSetUp = notSetUp;
	}

	public static AccountDeletionException failed(String message, Throwable cause) {
		return new AccountDeletionException(message, cause, false);
	}

	/** This server has no Supabase secret key, so it can't delete logins. */
	public static AccountDeletionException notSetUp() {
		return new AccountDeletionException("SUPABASE_SECRET_KEY is not set", null, true);
	}

	public boolean isNotSetUp() {
		return notSetUp;
	}
}
