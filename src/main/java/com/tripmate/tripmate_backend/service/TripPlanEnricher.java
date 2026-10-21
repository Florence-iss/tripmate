package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.TripPlan;

/** Adds live data (weather forecast, exchange rate) to a finished plan. */
public interface TripPlanEnricher {

	TripPlan enrich(TripPlan plan);
}
