package com.tripmate.tripmate_backend.model;

/**
 * One hotel, area or place offered under the "Staying at" box while the user types.
 *
 * @param name    what goes into the box, e.g. "Hilton Kuala Lumpur"
 * @param address where it is, to tell same-named places apart; may be empty
 */
public record PlaceSuggestion(String name, String address) {
}
