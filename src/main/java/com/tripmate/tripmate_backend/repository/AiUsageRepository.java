package com.tripmate.tripmate_backend.repository;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.AiUsageEntity;

public interface AiUsageRepository extends JpaRepository<AiUsageEntity, Long> {

	long countByUsedAtAfter(OffsetDateTime since);

	long countByUserIdAndUsedAtAfter(String userId, OffsetDateTime since);

	/** The user's most recent AI plan record, if any. */
	Optional<AiUsageEntity> findFirstByUserIdOrderByUsedAtDescIdDesc(String userId);

	/** Deletes all of this user's AI usage records; returns how many. Call inside a transaction. */
	long deleteByUserId(String userId);
}
