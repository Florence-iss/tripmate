package com.tripmate.tripmate_backend.service.impl;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.service.PlaceVerifier;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.PlanService;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;
import com.tripmate.tripmate_backend.service.TripPlannerAi;

/**
 * Creates the trip plan. With AI on: Claude drafts it, PlaceVerifier checks the places against
 * Google Places, then PlanDraftValidator checks the rest (one retry if it fails).
 * With AI off, returns the sample plan from SamplePlanBuilder. Either way, TripPlanEnricher then adds the live
 * weather forecast and exchange rate.
 */
@Service
public class PlanServiceImpl implements PlanService {

	private static final Logger log = LoggerFactory.getLogger(PlanServiceImpl.class);
	static final int MAX_AI_ATTEMPTS = 2;

	private final Optional<TripPlannerAi> ai;
	private final PlaceVerifier placeVerifier;
	private final PlanDraftValidator validator;
	private final TripPlanEnricher enricher;
	private final SamplePlanBuilder samplePlan;

	public PlanServiceImpl(Optional<TripPlannerAi> ai, PlaceVerifier placeVerifier, PlanDraftValidator validator,
			TripPlanEnricher enricher, SamplePlanBuilder samplePlan) {
		this.ai = ai;
		this.placeVerifier = placeVerifier;
		this.validator = validator;
		this.enricher = enricher;
		this.samplePlan = samplePlan;
	}

	@Override
	public TripPlan createPlan(PlanRequest request) {
		Stay stay = locateStay(request);
		TripPlan plan = ai.map(planner -> createAiPlan(planner, request, stay))
				.orElseGet(() -> samplePlan.build(request, stay));
		return enricher.enrich(plan);
	}

	/** Where the traveller stays; if the lookup fails the plan goes ahead without hotel trips. */
	private Stay locateStay(PlanRequest request) {
		try {
			return placeVerifier.locateStay(request);
		}
		catch (RuntimeException e) {
			log.warn("Could not look up stay '{}': {}", request.stayAt(), e.getMessage());
			return request.hasStay() ? new Stay(request.stayAt().trim(), false, null, null, null) : null;
		}
	}

	private TripPlan createAiPlan(TripPlannerAi planner, PlanRequest request, Stay stay) {
		InvalidPlanException lastProblem = null;
		for (int attempt = 1; attempt <= MAX_AI_ATTEMPTS; attempt++) {
			try {
				AiPlanDraft draft = placeVerifier.verify(request, planner.draftPlan(request));
				return validator.toTripPlan(request, draft, stay);
			}
			catch (InvalidPlanException e) {
				lastProblem = e;
				log.warn("AI plan attempt {} for {} rejected: {}", attempt, request.city(), e.getProblems());
			}
		}
		throw new PlanGenerationException("The AI plan did not pass our checks", lastProblem);
	}
}
