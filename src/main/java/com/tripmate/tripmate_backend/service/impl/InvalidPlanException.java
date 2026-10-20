package com.tripmate.tripmate_backend.service.impl;

import java.util.List;

/** An AI draft failed validation. Lists every problem found. */
public class InvalidPlanException extends RuntimeException {

	private final List<String> problems;

	public InvalidPlanException(List<String> problems) {
		super("AI plan failed validation: " + String.join("; ", problems));
		this.problems = List.copyOf(problems);
	}

	public List<String> getProblems() {
		return problems;
	}
}
