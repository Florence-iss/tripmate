package com.tripmate.tripmate_backend.service;

import java.util.List;
import java.util.Optional;

import com.tripmate.tripmate_backend.model.SavedTrip;
import com.tripmate.tripmate_backend.model.TripPlan;

/** A user's saved trips. Every method only ever sees that user's own trips. */
public interface TripService {

	SavedTrip.Summary save(String userId, TripPlan plan);

	List<SavedTrip.Summary> list(String userId);

	Optional<SavedTrip.Full> get(String userId, Long tripId);

	/** True if the trip existed and belonged to this user. */
	boolean delete(String userId, Long tripId);
}
