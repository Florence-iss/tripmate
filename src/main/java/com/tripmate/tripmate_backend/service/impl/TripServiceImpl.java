package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tripmate.tripmate_backend.model.SavedTrip;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlanEntity;
import com.tripmate.tripmate_backend.repository.TripPlanRepository;
import com.tripmate.tripmate_backend.service.InvalidTripException;
import com.tripmate.tripmate_backend.service.TripService;

import tools.jackson.databind.json.JsonMapper;

/** Saves whole plans as JSON in PostgreSQL, one row per saved trip, owned by the Supabase user. */
@Service
public class TripServiceImpl implements TripService {

	static final int MAX_TRIPS_PER_USER = 100;
	static final int MAX_PLAN_JSON_CHARS = 300_000;

	private final TripPlanRepository trips;
	private final JsonMapper json;
	private final Clock clock;

	@Autowired
	public TripServiceImpl(TripPlanRepository trips, JsonMapper json) {
		this(trips, json, Clock.systemUTC());
	}

	TripServiceImpl(TripPlanRepository trips, JsonMapper json, Clock clock) {
		this.trips = trips;
		this.json = json;
		this.clock = clock;
	}

	@Override
	@Transactional
	public SavedTrip.Summary save(String userId, TripPlan plan) {
		String planJson = checkedJson(plan);
		if (trips.countByUserId(userId) >= MAX_TRIPS_PER_USER) {
			throw new InvalidTripException("You can save up to " + MAX_TRIPS_PER_USER
					+ " trips. Delete an old one first.");
		}
		TripPlanEntity saved = trips.save(new TripPlanEntity(userId, plan.country(), plan.city(), plan.startDate(),
				plan.endDate(), planJson, OffsetDateTime.now(clock)));
		return summary(saved, plan.days().size());
	}

	@Override
	@Transactional(readOnly = true)
	public List<SavedTrip.Summary> list(String userId) {
		return trips.findByUserIdOrderByCreatedAtDesc(userId).stream()
				.map(t -> summary(t, (int) (t.getEndDate().toEpochDay() - t.getStartDate().toEpochDay()) + 1))
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<SavedTrip.Full> get(String userId, Long tripId) {
		return trips.findByIdAndUserId(tripId, userId).map(t -> {
			TripPlan plan = json.readValue(t.getPlanJson(), TripPlan.class);
			return new SavedTrip.Full(summary(t, plan.days().size()), plan);
		});
	}

	@Override
	@Transactional
	public Optional<SavedTrip.Summary> update(String userId, Long tripId, TripPlan plan) {
		String planJson = checkedJson(plan);
		return trips.findByIdAndUserId(tripId, userId).map(t -> {
			t.replacePlan(plan.country(), plan.city(), plan.startDate(), plan.endDate(), planJson);
			return summary(trips.save(t), plan.days().size());
		});
	}

	/** The plan as JSON, after checking it's a whole trip and not too large. */
	private String checkedJson(TripPlan plan) {
		if (plan == null || plan.days() == null || plan.days().isEmpty() || isBlank(plan.city())
				|| isBlank(plan.country()) || plan.startDate() == null || plan.endDate() == null
				|| plan.city().length() > 100 || plan.country().length() > 100) {
			throw new InvalidTripException("A trip needs a country, city, dates and at least one day");
		}
		String planJson = json.writeValueAsString(plan);
		if (planJson.length() > MAX_PLAN_JSON_CHARS) {
			throw new InvalidTripException("This trip is too large to save");
		}
		return planJson;
	}

	@Override
	@Transactional
	public boolean delete(String userId, Long tripId) {
		Optional<TripPlanEntity> trip = trips.findByIdAndUserId(tripId, userId);
		trip.ifPresent(trips::delete);
		return trip.isPresent();
	}

	private static SavedTrip.Summary summary(TripPlanEntity t, int days) {
		return new SavedTrip.Summary(t.getId(), t.getCountry(), t.getCity(), t.getStartDate(), t.getEndDate(), days,
				t.getCreatedAt());
	}

	private static boolean isBlank(String s) {
		return s == null || s.isBlank();
	}
}
