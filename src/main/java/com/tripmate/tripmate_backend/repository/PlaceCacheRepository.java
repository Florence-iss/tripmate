package com.tripmate.tripmate_backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.PlaceCacheEntity;

public interface PlaceCacheRepository extends JpaRepository<PlaceCacheEntity, Long> {

	Optional<PlaceCacheEntity> findByQueryKey(String queryKey);
}
