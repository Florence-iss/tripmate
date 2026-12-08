package com.tripmate.tripmate_backend.model;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A saved AI must-pack list for one city and month (the packing_list_cache table), shared by everyone. */
@Entity
@Table(name = "packing_list_cache")
public class PackingListEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "cache_key", nullable = false, unique = true, length = 250)
	private String cacheKey;

	@Column(name = "items_json", nullable = false, columnDefinition = "TEXT")
	private String itemsJson;

	@Column(name = "created_at", nullable = false)
	private OffsetDateTime createdAt;

	protected PackingListEntity() {
	}

	public PackingListEntity(String cacheKey, String itemsJson, OffsetDateTime createdAt) {
		this.cacheKey = cacheKey;
		this.itemsJson = itemsJson;
		this.createdAt = createdAt;
	}

	public String getItemsJson() {
		return itemsJson;
	}
}
