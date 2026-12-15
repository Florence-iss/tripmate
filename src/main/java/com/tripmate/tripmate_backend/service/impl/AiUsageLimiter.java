package com.tripmate.tripmate_backend.service.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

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

	/**
	 * What one user has left of this kind right now: {@code left} of {@code limit} (0 when the app's own cap is
	 * reached too), and when the next one frees up ({@code availableAt}, null while some are left). Each use stops
	 * counting 24 hours after it was made, so "next" is when enough old ones have aged out.
	 */
	public record Allowance(int limit, int left, OffsetDateTime availableAt, boolean appFull) {
	}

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

	/** See {@link Allowance}. Read-only. */
	@Transactional(readOnly = true)
	public Allowance allowance(Kind kind, String userId) {
		OffsetDateTime now = OffsetDateTime.now(clock);
		OffsetDateTime since = now.minus(WINDOW);
		List<OffsetDateTime> mine = usage.userTimesSince(kind, userId, since);
		List<OffsetDateTime> everyone = usage.timesSince(kind, since);
		int userLimit = perUser(kind);
		boolean appFull = everyone.size() >= perApp(kind);
		int left = appFull ? 0 : Math.max(0, userLimit - mine.size());
		if (left > 0) {
			return new Allowance(userLimit, left, null, false);
		}
		OffsetDateTime userFree = freeAt(mine, userLimit, now);
		OffsetDateTime appFree = freeAt(everyone, perApp(kind), now);
		return new Allowance(userLimit, 0, userFree.isAfter(appFree) ? userFree : appFree, appFull);
	}

	/** When fewer than {@code limit} of these (oldest first) are still inside the window; now if already so. */
	private static OffsetDateTime freeAt(List<OffsetDateTime> times, int limit, OffsetDateTime now) {
		if (times.size() < limit) {
			return now;
		}
		return times.get(times.size() - limit).plus(WINDOW); // that one leaving makes room for one more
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
