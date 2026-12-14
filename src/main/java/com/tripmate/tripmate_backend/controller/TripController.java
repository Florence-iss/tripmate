package com.tripmate.tripmate_backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.model.SavedTrip;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.service.TripService;

/** The logged-in user's saved trips. The user is whoever the Supabase login ticket says (its "sub"). */
@RestController
@RequestMapping("/trips")
public class TripController {

	private final TripService trips;

	public TripController(TripService trips) {
		this.trips = trips;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public SavedTrip.Summary save(@AuthenticationPrincipal Jwt user, @RequestBody TripPlan plan) {
		return trips.save(user.getSubject(), plan);
	}

	@GetMapping
	public List<SavedTrip.Summary> list(@AuthenticationPrincipal Jwt user) {
		return trips.list(user.getSubject());
	}

	@GetMapping("/{id}")
	public ResponseEntity<SavedTrip.Full> get(@AuthenticationPrincipal Jwt user, @PathVariable Long id) {
		return ResponseEntity.of(trips.get(user.getSubject(), id));
	}

	/** Replaces a saved trip's plan, e.g. after the traveller added a stop. 404 if it isn't theirs. */
	@PutMapping("/{id}")
	public ResponseEntity<SavedTrip.Summary> update(@AuthenticationPrincipal Jwt user, @PathVariable Long id,
			@RequestBody TripPlan plan) {
		return ResponseEntity.of(trips.update(user.getSubject(), id, plan));
	}

	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt user, @PathVariable Long id) {
		return trips.delete(user.getSubject(), id) ? ResponseEntity.noContent().build()
				: ResponseEntity.notFound().build();
	}
}
