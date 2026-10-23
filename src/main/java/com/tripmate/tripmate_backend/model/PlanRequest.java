package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * What the phone app sends: where, when, and optionally who and how.
 * travelers, style and transport may be left out; see the ...OrDefault() methods.
 */
public record PlanRequest(
		@NotBlank String country,
		@NotBlank String city,
		@NotNull LocalDate startDate,
		@NotNull LocalDate endDate,
		@Min(value = 1, message = "travelers must be 1 to 12") @Max(value = 12, message = "travelers must be 1 to 12")
		Integer travelers,
		TravelStyle style,
		TransportMode transport) {

	/** Where and when only: 1 traveller, mid-range, public transport. */
	public PlanRequest(String country, String city, LocalDate startDate, LocalDate endDate) {
		this(country, city, startDate, endDate, null, null, null);
	}

	public int travelersOrDefault() {
		return travelers == null ? 1 : travelers;
	}

	public TravelStyle styleOrDefault() {
		return style == null ? TravelStyle.MIDRANGE : style;
	}

	public TransportMode transportOrDefault() {
		return transport == null ? TransportMode.TRANSIT : transport;
	}

	@AssertTrue(message = "endDate must be on or after startDate, and the trip at most 14 days")
	boolean isDateRangeValid() {
		if (startDate == null || endDate == null) {
			return true; // @NotNull reports these
		}
		return !endDate.isBefore(startDate) && !endDate.isAfter(startDate.plusDays(13));
	}
}
