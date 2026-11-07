package com.tripmate.tripmate_backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.TripPlanEntity;

public interface TripPlanRepository extends JpaRepository<TripPlanEntity, Long> {

	List<TripPlanEntity> findByUserIdOrderByCreatedAtDesc(String userId);

	/** Only finds the trip if it belongs to this user. */
	Optional<TripPlanEntity> findByIdAndUserId(Long id, String userId);

	long countByUserId(String userId);

	/** Deletes all of this user's trips; returns how many. Call inside a transaction. */
	long deleteByUserId(String userId);
}
