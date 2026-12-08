package com.tripmate.tripmate_backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.PackingListEntity;

public interface PackingListRepository extends JpaRepository<PackingListEntity, Long> {

	Optional<PackingListEntity> findByCacheKey(String cacheKey);
}
