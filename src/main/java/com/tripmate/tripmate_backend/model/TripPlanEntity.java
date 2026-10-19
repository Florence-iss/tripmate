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

/** A saved trip plan (the trip_plans table). Used for saved trips from week 8. */
@Entity
@Table(name = "trip_plans")
public class TripPlanEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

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

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private OffsetDateTime createdAt;

	protected TripPlanEntity() {
	}

	public TripPlanEntity(String country, String city, LocalDate startDate, LocalDate endDate, String planJson) {
		this.country = country;
		this.city = city;
		this.startDate = startDate;
		this.endDate = endDate;
		this.planJson = planJson;
	}

	public Long getId() {
		return id;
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
