package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;

/** Checks the places in an AI draft against real data and returns a corrected draft. */
public interface PlaceVerifier {

	AiPlanDraft verify(PlanRequest request, AiPlanDraft draft);
}
