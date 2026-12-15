package com.tripmate.tripmate_backend.service.impl;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.AiUsageEntity;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.service.AiUnavailableException;
import com.tripmate.tripmate_backend.service.PlaceVerifier;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.PlanService;
import com.tripmate.tripmate_backend.service.TripPlanEnricher;
import com.tripmate.tripmate_backend.service.TripPlannerAi;

/**
 * Creates the trip plan. Real AI plans need a login and are capped per user and per app (AiUsageLimiter);
 * otherwise the free sample plan comes back with a notice saying why. With AI on: Claude drafts it, PlaceVerifier checks the places against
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
	private final AiUsageLimiter limiter; // null = no limits (tests)
	private UsageStats stats; // null = not counted (tests)

	@Autowired
	public PlanServiceImpl(Optional<TripPlannerAi> ai, PlaceVerifier placeVerifier, PlanDraftValidator validator,
			TripPlanEnricher enricher, SamplePlanBuilder samplePlan, AiUsageLimiter limiter) {
		this.ai = ai;
		this.placeVerifier = placeVerifier;
		this.validator = validator;
		this.enricher = enricher;
		this.samplePlan = samplePlan;
		this.limiter = limiter;
	}

	/** For tests: no AI limits. */
	PlanServiceImpl(Optional<TripPlannerAi> ai, PlaceVerifier placeVerifier, PlanDraftValidator validator,
			TripPlanEnricher enricher, SamplePlanBuilder samplePlan) {
		this(ai, placeVerifier, validator, enricher, samplePlan, null);
	}

	@Override
	public TripPlan createPlan(PlanRequest request, String userId) {
		Stay stay = locateStay(request);
		String sampleReason = ai.isEmpty() ? null : aiRefusal(userId);
		TripPlan plan;
		if (ai.isPresent() && sampleReason == null) {
			plan = createCountedAiPlan(ai.get(), request, stay, userId);
		}
		else {
			count(UsageStats.PLAN_SAMPLE);
			plan = samplePlan.build(request, stay).withNotice(sampleReason);
		}
		return enricher.enrich(plan);
	}

	/** Counts sample and failed plans for the admin page; missing in some tests. */
	@Autowired(required = false)
	void setUsageStats(UsageStats stats) {
		this.stats = stats;
	}

	private void count(String name) {
		if (stats != null) {
			stats.add(name);
		}
	}

	/** An AI plan that was already counted by the limiter; the count is given back if Claude never answered. */
	private TripPlan createCountedAiPlan(TripPlannerAi planner, PlanRequest request, Stay stay, String userId) {
		try {
			return createAiPlan(planner, request, stay);
		}
		catch (AiUnavailableException e) {
			count(UsageStats.PLAN_FAILED);
			if (limiter != null) {
				limiter.giveBack(userId);
			}
			throw e;
		}
		catch (RuntimeException e) {
			count(UsageStats.PLAN_FAILED);
			throw e;
		}
	}

	/** Why this request gets the free sample plan instead of AI, or null if AI may be used (and is counted). */
	private String aiRefusal(String userId) {
		if (userId == null) {
			return "This is a free sample plan with made-up places. Log in to get a real plan made by AI.";
		}
		if (!placeVerifier.canVerify()) {
			// An AI plan would be paid for, then thrown away because its places can't be checked
			return "We can't check places on Google right now, so this is a free sample plan."
					+ " Please try again in a few minutes. This didn't use any of your AI plans.";
		}
		if (limiter == null) {
			return null;
		}
		return switch (limiter.tryUse(userId)) {
			case ALLOWED -> null;
			// The app adds when the next AI plan will be ready (in the traveller's own time), from /account/ai-allowance
			case USER_LIMIT -> "You've used your " + limiter.perUser(AiUsageEntity.Kind.PLAN)
					+ " AI plans for the last 24 hours, so this is a free sample plan.";
			case APP_LIMIT -> "TripMate's AI plans are all used for now, so this is a free sample plan.";
		};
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

	private static String seconds(long nanos) {
		return String.format(java.util.Locale.ROOT, "%.1f", nanos / 1e9);
	}

	private TripPlan createAiPlan(TripPlannerAi planner, PlanRequest request, Stay stay) {
		InvalidPlanException lastProblem = null;
		for (int attempt = 1; attempt <= MAX_AI_ATTEMPTS; attempt++) {
			try {
				long start = System.nanoTime();
				AiPlanDraft draft = planner.draftPlan(request);
				long drafted = System.nanoTime();
				AiPlanDraft verified = placeVerifier.verify(request, draft);
				log.info("AI plan for {} attempt {}: Claude {} s, Google checks {} s", request.city(), attempt,
						seconds(drafted - start), seconds(System.nanoTime() - drafted));
				return validator.toTripPlan(request, verified, stay);
			}
			catch (AiUnavailableException e) {
				if (attempt == 1) {
					throw e; // Claude never answered: nothing was paid for
				}
				// An earlier attempt was answered (and paid for), so this plan still counts
				throw new PlanGenerationException("Claude request failed on retry: " + e.getMessage(), e);
			}
			catch (InvalidPlanException e) {
				lastProblem = e;
				log.warn("AI plan attempt {} for {} rejected: {}", attempt, request.city(), e.getProblems());
			}
		}
		throw new PlanGenerationException("The AI plan did not pass our checks", lastProblem);
	}
}
