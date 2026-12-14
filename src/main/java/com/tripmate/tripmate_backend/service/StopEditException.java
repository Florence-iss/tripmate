package com.tripmate.tripmate_backend.service;

/**
 * A stop couldn't be added or removed. The message is shown to the traveller as it is. unavailable means it's not
 * their mistake (Google down, today's checks used up): the API answers 503 instead of 400.
 */
public class StopEditException extends RuntimeException {

	private final boolean unavailable;

	public StopEditException(String message) {
		this(message, false);
	}

	private StopEditException(String message, boolean unavailable) {
		super(message);
		this.unavailable = unavailable;
	}

	public static StopEditException unavailable(String message) {
		return new StopEditException(message, true);
	}

	public boolean isUnavailable() {
		return unavailable;
	}
}
