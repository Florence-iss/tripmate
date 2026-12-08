package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;
import java.time.ZoneOffset;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** What the app sends for a packing list: where and when. Same limits as a trip plan. */
public record PackingRequest(
		@NotBlank @Size(max = 100, message = "country must be at most 100 characters") String country,
		@NotBlank @Size(max = 100, message = "city must be at most 100 characters") String city,
		@NotNull LocalDate startDate,
		@NotNull LocalDate endDate) {

	@AssertTrue(message = "endDate must be on or after startDate, and the trip at most 14 days")
	boolean isDateRangeValid() {
		if (startDate == null || endDate == null) {
			return true; // @NotNull reports these
		}
		return !endDate.isBefore(startDate) && !endDate.isAfter(startDate.plusDays(13));
	}

	/** Today in the time zone furthest behind (UTC-12), so a traveller anywhere can pack from their own today. */
	@AssertTrue(message = "startDate must be today or later")
	boolean isStartNotInPast() {
		return startDate == null || !startDate.isBefore(LocalDate.now(ZoneOffset.ofHours(-12)));
	}
}
