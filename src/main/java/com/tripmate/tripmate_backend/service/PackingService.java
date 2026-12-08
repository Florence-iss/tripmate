package com.tripmate.tripmate_backend.service;

import com.tripmate.tripmate_backend.model.PackingList;
import com.tripmate.tripmate_backend.model.PackingRequest;

public interface PackingService {

	/** userId is the logged-in user, or null. Only needed when the city's list isn't saved yet. */
	PackingList packingList(PackingRequest request, String userId);
}
