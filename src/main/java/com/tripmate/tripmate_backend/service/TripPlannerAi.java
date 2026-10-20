package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;

/** Asks an AI model for a draft plan. The draft must be validated before use. */
public interface TripPlannerAi {

	AiPlanDraft draftPlan(PlanRequest request);
}
