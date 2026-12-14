package com.tripmate.tripmate_backend.model;

import java.util.List;

/**
 * Restaurants serving the traveller's home food (e.g. Myanmar food) in the trip's city, from Google.
 *
 * @param note why the list is empty, e.g. no restaurants found or today's searches used up; null when it isn't
 */
public record HomeFood(String cuisine, String city, List<Restaurant> restaurants, String note) {

	/** rating is 1–5 stars from ratingCount Google reviews (both may be null); placeId is for directions. */
	public record Restaurant(String name, String address, Double rating, Integer ratingCount, Double latitude,
			Double longitude, String placeId) {
	}
}
