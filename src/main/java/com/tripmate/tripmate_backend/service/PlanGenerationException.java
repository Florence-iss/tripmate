package com.tripmate.tripmate_backend.service;

/** The AI could not produce a usable plan (service error, refusal, or a plan that failed validation). */
public class PlanGenerationException extends RuntimeException {

	public PlanGenerationException(String message) {
		super(message);
	}

	public PlanGenerationException(String message, Throwable cause) {
		super(message, cause);
	}
}
