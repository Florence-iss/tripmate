package com.tripmate.tripmate_backend.service;

/** A trip that can't be saved (empty, too big, or the user has too many). */
public class InvalidTripException extends RuntimeException {

	public InvalidTripException(String message) {
		super(message);
	}
}
