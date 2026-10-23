package com.tripmate.tripmate_backend.model;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One cached Google Places lookup (the place_cache table). */
@Entity
@Table(name = "place_cache")
public class PlaceCacheEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "query_key", nullable = false, unique = true, length = 400)
	private String queryKey;

	@Column(nullable = false)
	private boolean found;

	@Column(name = "google_place_id", length = 300)
	private String googlePlaceId;

	@Column(length = 300)
	private String name;

	@Column(length = 500)
	private String address;

	@Column(name = "business_status", length = 40)
	private String businessStatus;

	@Column(name = "open_days", length = 20)
	private String openDays;

	@Column(name = "weekday_hours", columnDefinition = "TEXT")
	private String weekdayHours;

	@Column(name = "maps_url", length = 500)
	private String mapsUrl;

	private Double latitude;

	private Double longitude;

	@Column(name = "fetched_at", nullable = false)
	private OffsetDateTime fetchedAt;

	protected PlaceCacheEntity() {
	}

	public PlaceCacheEntity(String queryKey) {
		this.queryKey = queryKey;
	}

	/** Replaces the cached answer with a fresh one from Google. */
	public void update(boolean found, String googlePlaceId, String name, String address, String businessStatus,
			String openDays, String weekdayHours, String mapsUrl, Double latitude, Double longitude,
			OffsetDateTime fetchedAt) {
		this.found = found;
		this.googlePlaceId = googlePlaceId;
		this.name = name;
		this.address = address;
		this.businessStatus = businessStatus;
		this.openDays = openDays;
		this.weekdayHours = weekdayHours;
		this.mapsUrl = mapsUrl;
		this.latitude = latitude;
		this.longitude = longitude;
		this.fetchedAt = fetchedAt;
	}

	public String getQueryKey() {
		return queryKey;
	}

	public boolean isFound() {
		return found;
	}

	public String getGooglePlaceId() {
		return googlePlaceId;
	}

	public String getName() {
		return name;
	}

	public String getAddress() {
		return address;
	}

	public String getBusinessStatus() {
		return businessStatus;
	}

	public String getOpenDays() {
		return openDays;
	}

	public String getWeekdayHours() {
		return weekdayHours;
	}

	public String getMapsUrl() {
		return mapsUrl;
	}

	public Double getLatitude() {
		return latitude;
	}

	public Double getLongitude() {
		return longitude;
	}

	public OffsetDateTime getFetchedAt() {
		return fetchedAt;
	}
}
