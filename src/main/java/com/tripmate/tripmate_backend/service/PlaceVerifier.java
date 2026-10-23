package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;

/** Checks the places in an AI draft against real data and returns a corrected draft. */
public interface PlaceVerifier {

	AiPlanDraft verify(PlanRequest request, AiPlanDraft draft);

	/**
	 * Finds where the traveller is staying (request.stayAt). Null if they gave none; a Stay with
	 * found=false if it can't be located (then hotel trips are not counted).
	 */
	default Stay locateStay(PlanRequest request) {
		return request.hasStay() ? new Stay(request.stayAt().trim(), false, null, null, null) : null;
	}
}
