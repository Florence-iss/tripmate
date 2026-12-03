package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tripmate.tripmate_backend.model.AiUsageEntity;
import com.tripmate.tripmate_backend.repository.AiUsageRepository;

/**
 * Caps real AI plans to protect the prepaid credit: per user and for the whole app, over the last 24 hours.
 * Counts are kept in the database so restarts don't reset them.
 */
@Component
public class AiUsageLimiter {

	public enum Decision {
		ALLOWED, USER_LIMIT, APP_LIMIT
	}

	static final Duration WINDOW = Duration.ofHours(24);

	private final AiUsageRepository usage;
	private final int perUser;
	private final int perApp;
	private final Clock clock;

	@Autowired
	public AiUsageLimiter(AiUsageRepository usage, @Value("${tripmate.ai.limit-per-user:5}") int perUser,
			@Value("${tripmate.ai.limit-per-app:30}") int perApp) {
		this(usage, perUser, perApp, Clock.systemUTC());
	}

	AiUsageLimiter(AiUsageRepository usage, int perUser, int perApp, Clock clock) {
		this.usage = usage;
		this.perUser = perUser;
		this.perApp = perApp;
		this.clock = clock;
	}

	public int perUser() {
		return perUser;
	}

	/** Records one AI plan for the user if both limits allow it. One server instance, so a lock is enough. */
	@Transactional
	public synchronized Decision tryUse(String userId) {
		OffsetDateTime now = OffsetDateTime.now(clock);
		OffsetDateTime since = now.minus(WINDOW);
		if (usage.countByUsedAtAfter(since) >= perApp) {
			return Decision.APP_LIMIT;
		}
		if (usage.countByUserIdAndUsedAtAfter(userId, since) >= perUser) {
			return Decision.USER_LIMIT;
		}
		usage.save(new AiUsageEntity(userId, now));
		return Decision.ALLOWED;
	}

	/**
	 * Undoes the user's latest {@link #tryUse}: for AI plans that failed before Claude did any (paid) work,
	 * so they don't use up the user's allowance.
	 */
	@Transactional
	public synchronized void giveBack(String userId) {
		usage.findFirstByUserIdOrderByUsedAtDescIdDesc(userId).ifPresent(usage::delete);
	}
}
