package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Food;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.service.PlanService;

/**
 * Builds a sample plan with fixed placeholder data (weeks 1–2).
 * Later this calls Bedrock, then checks places against Google Places.
 */
@Service
public class PlanServiceImpl implements PlanService {

	// Placeholder rate: 1 local unit = 0.0090 SGD (roughly JPY). Real rates come in week 6.
	private static final String SAMPLE_CURRENCY = "JPY";
	private static final BigDecimal SAMPLE_RATE_TO_SGD = new BigDecimal("0.0090");

	@Override
	public TripPlan createPlan(PlanRequest request) {
		int dayCount = (int) ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		String city = request.city();

		List<Day> days = new ArrayList<>();
		for (int i = 0; i < dayCount; i++) {
			List<Stop> stops = List.of(
					new Stop(1, city + " Old Town Temple", LocalTime.of(9, 0), "08:00–17:00",
							money(500), List.of("Closed Mondays", "Cover shoulders and knees")),
					new Stop(2, city + " Central Market", LocalTime.of(12, 0), "10:00–20:00",
							money(0), List.of()),
					new Stop(3, city + " City Museum", LocalTime.of(14, 30), "09:30–18:00",
							money(1200), List.of("Last entry 17:30")));
			days.add(new Day(i + 1, request.startDate().plusDays(i),
					new Weather("Partly cloudy", 18, 26), stops,
					budget(1700, 4500, 1500)));
		}

		return new TripPlan(
				request.country(),
				city,
				request.startDate(),
				request.endDate(),
				SAMPLE_CURRENCY,
				List.of("Comfortable walking shoes", "Umbrella", "Power adapter", "Some cash"),
				List.of(new Food("Local noodle soup", "A warm bowl sold at most street stalls"),
						new Food("Grilled skewers", "Best at the evening market")),
				List.of(new CarRental("With driver", money(25000)),
						new CarRental("Self-drive", money(8000))),
				days);
	}

	private static Budget budget(long entry, long food, long transport) {
		return new Budget(money(entry), money(food), money(transport), money(entry + food + transport));
	}

	private static Money money(long local) {
		BigDecimal amount = BigDecimal.valueOf(local);
		return new Money(amount, amount.multiply(SAMPLE_RATE_TO_SGD).setScale(2, RoundingMode.HALF_UP));
	}
}
