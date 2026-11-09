package com.tripmate.tripmate_backend.model;

/**
 * One city offered under the City box while the user types.
 *
 * @param region state or province, to tell same-named cities apart; may be null
 */
public record CitySuggestion(String city, String country, String region) {
}
