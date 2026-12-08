package com.tripmate.tripmate_backend.repository;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tripmate.tripmate_backend.model.AiUsageEntity;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;

public interface AiUsageRepository extends JpaRepository<AiUsageEntity, Long> {

	long countByKindAndUsedAtAfter(Kind kind, OffsetDateTime since);

	long countByKindAndUserIdAndUsedAtAfter(Kind kind, String userId, OffsetDateTime since);

	/** The user's most recent record of this kind, if any. */
	Optional<AiUsageEntity> findFirstByKindAndUserIdOrderByUsedAtDescIdDesc(Kind kind, String userId);

	/** Deletes all of this user's AI usage records; returns how many. Call inside a transaction. */
	long deleteByUserId(String userId);
}
