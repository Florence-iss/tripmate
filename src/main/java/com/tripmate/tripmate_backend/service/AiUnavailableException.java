package com.tripmate.tripmate_backend.service;

/**
 * Claude turned the request away with an error (wrong API key, too many requests, Claude down) before writing
 * anything, so nothing was charged. The user's AI plan for today is given back.
 */
public class AiUnavailableException extends PlanGenerationException {

	public AiUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}
}
