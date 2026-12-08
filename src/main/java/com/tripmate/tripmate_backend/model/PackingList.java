package com.tripmate.tripmate_backend.model;

import java.util.List;

/**
 * Things to pack for a trip, in three groups: mustPack (for this city and month, written by AI and saved per
 * city), weather (from the real forecast) and essentials (the same for every trip). mustPackNote and
 * weatherNote say why their group is empty or short, or are null.
 */
public record PackingList(
		String country,
		String city,
		String month,
		int days,
		List<Item> mustPack,
		List<Item> weather,
		List<Item> essentials,
		String mustPackNote,
		String weatherNote) {

	public record Item(String name, String reason) {
	}
}
