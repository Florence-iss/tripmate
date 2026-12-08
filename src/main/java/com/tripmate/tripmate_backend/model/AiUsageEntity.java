package com.tripmate.tripmate_backend.model;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One piece of real (paid) AI work done for a user (the ai_usage table): a trip plan or a packing list. */
@Entity
@Table(name = "ai_usage")
public class AiUsageEntity {

	/** What the AI was asked for; each kind has its own daily cap. */
	public enum Kind {
		PLAN, PACKING
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	@Column(name = "used_at", nullable = false)
	private OffsetDateTime usedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "kind", nullable = false, length = 20)
	private Kind kind;

	protected AiUsageEntity() {
	}

	public AiUsageEntity(Kind kind, String userId, OffsetDateTime usedAt) {
		this.kind = kind;
		this.userId = userId;
		this.usedAt = usedAt;
	}
}
