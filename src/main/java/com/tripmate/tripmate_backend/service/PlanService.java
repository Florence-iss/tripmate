package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;

public interface PlanService {

	/** userId: the logged-in user (Supabase "sub"), or null. Real AI plans need a login and are rate-limited. */
	TripPlan createPlan(PlanRequest request, String userId);
}
