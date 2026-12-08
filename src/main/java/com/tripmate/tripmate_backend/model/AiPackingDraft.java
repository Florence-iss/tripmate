package com.tripmate.tripmate_backend.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/** Must-pack items exactly as Claude returns them (structured output). Cleaned up before use. */
public record AiPackingDraft(
		@JsonPropertyDescription("5 to 10 items, most important first") List<Item> items) {

	public record Item(
			@JsonPropertyDescription("Short item name, e.g. 'Plug adapter (type A)'") String name,
			@JsonPropertyDescription("One sentence on why it's needed in this city and month") String reason) {
	}
}
