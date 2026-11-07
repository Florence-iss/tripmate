package com.tripmate.tripmate_backend.repository;

import java.time.OffsetDateTime;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.AiUsageEntity;

public interface AiUsageRepository extends JpaRepository<AiUsageEntity, Long> {

	long countByUsedAtAfter(OffsetDateTime since);

	long countByUserIdAndUsedAtAfter(String userId, OffsetDateTime since);

	/** Deletes all of this user's AI usage records; returns how many. Call inside a transaction. */
	long deleteByUserId(String userId);
}
