package com.tripmate.tripmate_backend.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.TripPlanEntity;

public interface TripPlanRepository extends JpaRepository<TripPlanEntity, Long> {
}
