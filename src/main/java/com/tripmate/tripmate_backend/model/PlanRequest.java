package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * What the phone app sends: where, when, and optionally who, how, and where they stay.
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
		TransportMode transport,
		@Size(max = 200, message = "stayAt must be at most 200 characters") String stayAt) {

	/** Where and when only: 1 traveller, mid-range, public transport, no hotel. */
	public PlanRequest(String country, String city, LocalDate startDate, LocalDate endDate) {
		this(country, city, startDate, endDate, null, null, null, null);
	}

	public PlanRequest(String country, String city, LocalDate startDate, LocalDate endDate, Integer travelers,
			TravelStyle style, TransportMode transport) {
		this(country, city, startDate, endDate, travelers, style, transport, null);
	}

	/** Hotel name or area the traveller starts and ends each day from, if given. */
	public boolean hasStay() {
		return stayAt != null && !stayAt.isBlank();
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
