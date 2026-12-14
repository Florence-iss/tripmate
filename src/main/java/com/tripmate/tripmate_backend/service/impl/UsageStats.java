package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Notes what happened for the owner's admin page: counts per UTC day (table daily_stats) and each paid Claude call
 * (table ai_calls). Only for watching, never for limits, so a failure to write is logged and ignored: it must
 * never break a plan or a Google call.
 */
@Component
public class UsageStats {

	/** Google calls by kind; see GooglePlacesClient for which of Google's prices each one is. */
	public static final String GOOGLE_PLACE_CHECK = "GOOGLE_PLACE_CHECK";
	public static final String GOOGLE_RESTAURANT_SEARCH = "GOOGLE_RESTAURANT_SEARCH";
	public static final String GOOGLE_AUTOCOMPLETE = "GOOGLE_AUTOCOMPLETE";
	public static final String GOOGLE_PHOTO = "GOOGLE_PHOTO";
	public static final String PLAN_SAMPLE = "PLAN_SAMPLE";
	public static final String PLAN_FAILED = "PLAN_FAILED";
	public static final String STOP_ADDED = "STOP_ADDED";
	public static final String STOP_REMOVED = "STOP_REMOVED";
	/** Someone at the daily AI plan limit tapped "I'd like more AI plans" (a hint of interest in a paid plan). */
	public static final String MORE_PLANS_WANTED = "MORE_PLANS_WANTED";

	private static final Logger log = LoggerFactory.getLogger(UsageStats.class);

	private final JdbcTemplate jdbc;
	private final Clock clock;

	@Autowired
	public UsageStats(JdbcTemplate jdbc) {
		this(jdbc, Clock.systemUTC());
	}

	UsageStats(JdbcTemplate jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/** "day|name|user" already counted today, so one person tapping again doesn't count twice (lost on restart). */
	private final Set<String> countedToday = ConcurrentHashMap.newKeySet();
	private volatile LocalDate countedDay;

	/** Adds one to today's count of this name, at most once per user per day (UTC). */
	public void addOncePerUser(String name, String userId) {
		LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
		if (!today.equals(countedDay)) {
			countedToday.clear();
			countedDay = today;
		}
		if (countedToday.add(today + "|" + name + "|" + userId)) {
			add(name);
		}
	}

	/** Adds one to today's count of this name. */
	public void add(String name) {
		try {
			jdbc.update("""
					INSERT INTO daily_stats (day, name, count) VALUES (?, ?, 1)
					ON CONFLICT (day, name) DO UPDATE SET count = daily_stats.count + 1""",
					LocalDate.now(clock.withZone(ZoneOffset.UTC)), name);
		}
		catch (DataAccessException e) {
			log.warn("Could not count {}: {}", name, e.getMessage());
		}
	}

	/**
	 * Keeps one paid Claude call: what it was for (PLAN or PACKING), the city ("Kyoto, Japan"), tokens and estimated
	 * US$ (null if unknown).
	 */
	public void claudeCall(String kind, String place, String model, long inputTokens, long outputTokens, Double usd) {
		try {
			jdbc.update("""
					INSERT INTO ai_calls (called_at, kind, place, model, input_tokens, output_tokens, usd)
					VALUES (?, ?, ?, ?, ?, ?, ?)""",
					OffsetDateTime.now(clock), kind, place == null || place.length() <= 210 ? place
							: place.substring(0, 210), model, inputTokens, outputTokens,
					usd == null ? null : BigDecimal.valueOf(usd));
		}
		catch (DataAccessException e) {
			log.warn("Could not keep the Claude call's cost: {}", e.getMessage());
		}
	}
}
