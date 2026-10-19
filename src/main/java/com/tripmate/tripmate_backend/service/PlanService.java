package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;

public interface PlanService {

	TripPlan createPlan(PlanRequest request);
}
