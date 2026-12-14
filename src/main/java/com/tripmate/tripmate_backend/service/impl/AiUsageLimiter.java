package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tripmate.tripmate_backend.model.AiUsageEntity;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.repository.AiUsageRepository;

/**
 * Caps real AI work to protect the prepaid credit: per user and for the whole app, over the last 24 hours.
 * Trip plans and packing lists are counted separately, each with its own caps. Counts are kept in the
 * database so restarts don't reset them.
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
	private final int packingPerUser;
	private final int packingPerApp;
	private final Clock clock;

	@Autowired
	public AiUsageLimiter(AiUsageRepository usage, @Value("${tripmate.ai.limit-per-user:5}") int perUser,
			@Value("${tripmate.ai.limit-per-app:30}") int perApp,
			@Value("${tripmate.ai.packing-limit-per-user:10}") int packingPerUser,
			@Value("${tripmate.ai.packing-limit-per-app:60}") int packingPerApp) {
		this(usage, perUser, perApp, packingPerUser, packingPerApp, Clock.systemUTC());
	}

	AiUsageLimiter(AiUsageRepository usage, int perUser, int perApp, int packingPerUser, int packingPerApp,
			Clock clock) {
		this.usage = usage;
		this.perUser = perUser;
		this.perApp = perApp;
		this.packingPerUser = packingPerUser;
		this.packingPerApp = packingPerApp;
		this.clock = clock;
	}

	/** How many of this kind one user may have per 24 hours. */
	public int perUser(Kind kind) {
		return kind == Kind.PLAN ? perUser : packingPerUser;
	}

	/** How many of this kind the whole app may have per 24 hours. */
	public int perApp(Kind kind) {
		return kind == Kind.PLAN ? perApp : packingPerApp;
	}

	/** Records one AI plan for the user if both limits allow it. */
	@Transactional
	public Decision tryUse(String userId) {
		return tryUse(Kind.PLAN, userId);
	}

	/** Records one piece of AI work if both limits allow it. One server instance, so a lock is enough. */
	@Transactional
	public synchronized Decision tryUse(Kind kind, String userId) {
		OffsetDateTime now = OffsetDateTime.now(clock);
		OffsetDateTime since = now.minus(WINDOW);
		if (usage.countByKindAndUsedAtAfter(kind, since) >= perApp(kind)) {
			return Decision.APP_LIMIT;
		}
		if (usage.countByKindAndUserIdAndUsedAtAfter(kind, userId, since) >= perUser(kind)) {
			return Decision.USER_LIMIT;
		}
		usage.save(new AiUsageEntity(kind, userId, now));
		return Decision.ALLOWED;
	}

	/** Undoes the user's latest AI plan {@link #tryUse}. */
	@Transactional
	public void giveBack(String userId) {
		giveBack(Kind.PLAN, userId);
	}

	/**
	 * Undoes the user's latest {@link #tryUse} of this kind: for AI work that failed before Claude did any
	 * (paid) work, so it doesn't use up the user's allowance.
	 */
	@Transactional
	public synchronized void giveBack(Kind kind, String userId) {
		usage.findFirstByKindAndUserIdOrderByUsedAtDescIdDesc(kind, userId).ifPresent(usage::delete);
	}
}
