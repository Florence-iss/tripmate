package com.tripmate.tripmate_backend.model;

import java.util.List;

/** The parts of a Google Places (New) Text Search result that TripMate uses. */
public record GooglePlace(
		String id,
		DisplayName displayName,
		String formattedAddress,
		String businessStatus, // OPERATIONAL, CLOSED_TEMPORARILY or CLOSED_PERMANENTLY
		OpeningHours regularOpeningHours,
		String googleMapsUri,
		LatLng location) {

	public record LatLng(double latitude, double longitude) {
	}

	public record DisplayName(String text) {
	}

	/** periods: when it opens (day 0 = Sunday); weekdayDescriptions: 7 lines, Monday first. */
	public record OpeningHours(List<Period> periods, List<String> weekdayDescriptions) {
	}

	/** close is missing for places open 24 hours. */
	public record Period(Point open, Point close) {
	}

	public record Point(int day, int hour, int minute) {
	}

	public record SearchResponse(List<GooglePlace> places) {
	}
}
