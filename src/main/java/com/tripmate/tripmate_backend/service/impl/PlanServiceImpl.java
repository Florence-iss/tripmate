package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.CarRental;
import com.tripmate.tripmate_backend.model.TripPlan.Day;
import com.tripmate.tripmate_backend.model.TripPlan.Food;
import com.tripmate.tripmate_backend.model.TripPlan.Money;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;
import com.tripmate.tripmate_backend.model.TripPlan.Weather;
import com.tripmate.tripmate_backend.service.PlaceVerifier;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.PlanService;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;
import com.tripmate.tripmate_backend.service.TripPlannerAi;

/**
 * Creates the trip plan. With AI on: Claude drafts it, PlaceVerifier checks the places against
 * Google Places, then PlanDraftValidator checks the rest (one retry if it fails).
 * With AI off, returns a fixed sample plan. Either way, TripPlanEnricher then adds the live
 * weather forecast and exchange rate.
 */
@Service
public class PlanServiceImpl implements PlanService {

	private static final Logger log = LoggerFactory.getLogger(PlanServiceImpl.class);
	static final int MAX_AI_ATTEMPTS = 2;

	// Placeholder rate: 1 local unit = 0.0090 SGD (roughly JPY). Real rates come in week 6.
	private static final String SAMPLE_CURRENCY = "JPY";
	private static final BigDecimal SAMPLE_RATE_TO_SGD = new BigDecimal("0.0090");

	private final Optional<TripPlannerAi> ai;
	private final PlaceVerifier placeVerifier;
	private final PlanDraftValidator validator;
	private final TripPlanEnricher enricher;

	public PlanServiceImpl(Optional<TripPlannerAi> ai, PlaceVerifier placeVerifier, PlanDraftValidator validator,
			TripPlanEnricher enricher) {
		this.ai = ai;
		this.placeVerifier = placeVerifier;
		this.validator = validator;
		this.enricher = enricher;
	}

	@Override
	public TripPlan createPlan(PlanRequest request) {
		TripPlan plan = ai.map(planner -> createAiPlan(planner, request)).orElseGet(() -> createSamplePlan(request));
		return enricher.enrich(plan);
	}

	private TripPlan createAiPlan(TripPlannerAi planner, PlanRequest request) {
		InvalidPlanException lastProblem = null;
		for (int attempt = 1; attempt <= MAX_AI_ATTEMPTS; attempt++) {
			try {
				AiPlanDraft draft = placeVerifier.verify(request, planner.draftPlan(request));
				return validator.toTripPlan(request, draft);
			}
			catch (InvalidPlanException e) {
				lastProblem = e;
				log.warn("AI plan attempt {} for {} rejected: {}", attempt, request.city(), e.getProblems());
			}
		}
		throw new PlanGenerationException("The AI plan did not pass our checks", lastProblem);
	}

	private TripPlan createSamplePlan(PlanRequest request) {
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
