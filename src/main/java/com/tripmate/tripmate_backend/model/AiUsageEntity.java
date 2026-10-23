package com.tripmate.tripmate_backend.model;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One real AI plan made for a user (the ai_usage table). */
@Entity
@Table(name = "ai_usage")
public class AiUsageEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	@Column(name = "used_at", nullable = false)
	private OffsetDateTime usedAt;

	protected AiUsageEntity() {
	}

	public AiUsageEntity(String userId, OffsetDateTime usedAt) {
		this.userId = userId;
		this.usedAt = usedAt;
	}
}
