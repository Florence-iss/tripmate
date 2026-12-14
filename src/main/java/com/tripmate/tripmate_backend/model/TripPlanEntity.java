package com.tripmate.tripmate_backend.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A trip plan a user saved (the trip_plans table). The whole plan is stored as JSON. */
@Entity
@Table(name = "trip_plans")
public class TripPlanEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** Supabase user id (the login ticket's "sub"). */
	@Column(name = "user_id", nullable = false, length = 64)
	private String userId;

	@Column(nullable = false, length = 100)
	private String country;

	@Column(nullable = false, length = 100)
	private String city;

	@Column(name = "start_date", nullable = false)
	private LocalDate startDate;

	@Column(name = "end_date", nullable = false)
	private LocalDate endDate;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "plan_json", nullable = false)
	private String planJson;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	protected TripPlanEntity() {
	}

	public TripPlanEntity(String userId, String country, String city, LocalDate startDate, LocalDate endDate,
			String planJson, OffsetDateTime createdAt) {
		this.userId = userId;
		this.createdAt = createdAt;
		this.country = country;
		this.city = city;
		this.startDate = startDate;
		this.endDate = endDate;
		this.planJson = planJson;
	}

	/** A changed plan for the same trip (the owner and the date it was first saved stay). */
	public void replacePlan(String newCountry, String newCity, LocalDate newStart, LocalDate newEnd,
			String newPlanJson) {
		this.country = newCountry;
		this.city = newCity;
		this.startDate = newStart;
		this.endDate = newEnd;
		this.planJson = newPlanJson;
	}

	public Long getId() {
		return id;
	}

	public String getUserId() {
		return userId;
	}

	public String getCountry() {
		return country;
	}

	public String getCity() {
		return city;
	}

	public LocalDate getStartDate() {
		return startDate;
	}

	public LocalDate getEndDate() {
		return endDate;
	}

	public String getPlanJson() {
		return planJson;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}
}
