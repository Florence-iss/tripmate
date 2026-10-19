package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** What the phone app sends: where and when. */
public record PlanRequest(
		@NotBlank String country,
		@NotBlank String city,
		@NotNull LocalDate startDate,
		@NotNull LocalDate endDate) {

	@AssertTrue(message = "endDate must be on or after startDate, and the trip at most 14 days")
	boolean isDateRangeValid() {
		if (startDate == null || endDate == null) {
			return true; // @NotNull reports these
		}
		return !endDate.isBefore(startDate) && !endDate.isAfter(startDate.plusDays(13));
	}
}
