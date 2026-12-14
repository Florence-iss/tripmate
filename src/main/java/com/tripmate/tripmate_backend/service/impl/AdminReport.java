package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.tripmate.tripmate_backend.model.AdminSummary;
import com.tripmate.tripmate_backend.model.AdminTrends;
import com.tripmate.tripmate_backend.model.AdminTrends.Place;
import com.tripmate.tripmate_backend.model.AdminUsers;
import com.tripmate.tripmate_backend.model.AdminUsers.UserUsage;
import com.tripmate.tripmate_backend.model.AdminSummary.Activity;
import com.tripmate.tripmate_backend.model.AdminSummary.Claude;
import com.tripmate.tripmate_backend.model.AdminSummary.GoogleUse;
import com.tripmate.tripmate_backend.model.AdminSummary.Limit;
import com.tripmate.tripmate_backend.model.AdminSummary.Spend;
import com.tripmate.tripmate_backend.model.AdminSummary.Users;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.service.impl.SupabaseAdminClient.Login;

/**
 * Builds the owner's admin pages (overview, people, day-by-day report) from what the database already keeps (ai_usage, trip_plans, google_daily_usage,
 * daily_stats, ai_calls) plus Supabase's login list. Read-only, and free: no paid service is called.
 */
@Service
public class AdminReport {

	/** Google's free calls a month and US$ per 1,000 after that (Google's price list, checked 2026-12-14). */
	static final int TEXT_SEARCH_ENTERPRISE_FREE = 1_000;
	static final double TEXT_SEARCH_ENTERPRISE_USD = 35.00;
	static final int AUTOCOMPLETE_FREE = 10_000;
	static final double AUTOCOMPLETE_USD = 2.83;
	static final int PHOTOS_FREE = 1_000;
	static final double PHOTOS_USD = 7.00;

	private final JdbcTemplate jdbc;
	private final SupabaseAdminClient supabase;
	private final AiUsageLimiter limiter;
	private final Clock clock;
	private final int photoLimit;
	private final int suggestLimit;
	private final int addStopLimit;
	private final int homeFoodLimit;

	@Autowired
	public AdminReport(JdbcTemplate jdbc, SupabaseAdminClient supabase, AiUsageLimiter limiter,
			@Value("${tripmate.photos.limit-per-day:500}") int photoLimit,
			@Value("${tripmate.places.suggest-limit-per-day:300}") int suggestLimit,
			@Value("${tripmate.stops.add-limit-per-day:50}") int addStopLimit,
			@Value("${tripmate.food.home-limit-per-day:20}") int homeFoodLimit) {
		this(jdbc, supabase, limiter, photoLimit, suggestLimit, addStopLimit, homeFoodLimit, Clock.systemUTC());
	}

	AdminReport(JdbcTemplate jdbc, SupabaseAdminClient supabase, AiUsageLimiter limiter, int photoLimit,
			int suggestLimit, int addStopLimit, int homeFoodLimit, Clock clock) {
		this.jdbc = jdbc;
		this.supabase = supabase;
		this.limiter = limiter;
		this.photoLimit = photoLimit;
		this.suggestLimit = suggestLimit;
		this.addStopLimit = addStopLimit;
		this.homeFoodLimit = homeFoodLimit;
		this.clock = clock;
	}

	/** Start of today, of the last 7 days and of this month (all UTC). */
	private record Periods(LocalDate today, LocalDate week, LocalDate month) {
		OffsetDateTime start(LocalDate day) {
			return day.atStartOfDay().atOffset(ZoneOffset.UTC);
		}
	}

	public AdminSummary summary() {
		OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
		LocalDate today = now.toLocalDate();
		Periods p = new Periods(today, today.minusDays(6), today.withDayOfMonth(1));
		return new AdminSummary(now, countingSince(), users(now, p), activity(p), claude(p), google(p),
				limits(now, p));
	}

	private LocalDate countingSince() {
		return jdbc.queryForObject("""
				SELECT LEAST((SELECT MIN(day) FROM daily_stats), (SELECT MIN(called_at)::date FROM ai_calls))""",
				LocalDate.class);
	}

	private Users users(OffsetDateTime now, Periods p) {
		long madeAiPlan = count("SELECT COUNT(DISTINCT user_id) FROM ai_usage WHERE kind = 'PLAN' AND used_at >= ?",
				p.start(p.week()));
		long withTrips = count("SELECT COUNT(DISTINCT user_id) FROM trip_plans");
		Optional<List<Login>> logins = supabase.listLogins();
		if (logins.isEmpty()) {
			return new Users(null, null, null, null, madeAiPlan, withTrips,
					"Sign-ups need SUPABASE_SECRET_KEY on the server, and Supabase must answer.");
		}
		List<Login> all = logins.get();
		return new Users(all.size(), since(all, p.start(p.week()), true), since(all, p.start(p.month()), true),
				since(all, p.start(p.week()), false), madeAiPlan, withTrips, null);
	}

	private static int since(List<Login> logins, OffsetDateTime from, boolean created) {
		return (int) logins.stream()
				.map(l -> created ? l.createdAt() : l.lastSignInAt())
				.filter(at -> at != null && !at.isBefore(from))
				.count();
	}

	private List<Activity> activity(Periods p) {
		return List.of(
				timed("AI trip plans", "SELECT COUNT(*) FROM ai_usage WHERE kind = 'PLAN' AND used_at >= ?", p),
				daily("AI plans that failed", UsageStats.PLAN_FAILED, p),
				daily("Free sample plans", UsageStats.PLAN_SAMPLE, p),
				timed("AI packing lists", "SELECT COUNT(*) FROM ai_usage WHERE kind = 'PACKING' AND used_at >= ?", p),
				timed("Trips saved", "SELECT COUNT(*) FROM trip_plans WHERE created_at >= ?", p),
				daily("Places added by travellers", UsageStats.STOP_ADDED, p),
				daily("Places removed", UsageStats.STOP_REMOVED, p),
				daily("Asked for more AI plans", UsageStats.MORE_PLANS_WANTED, p));
	}

	private Activity timed(String label, String sql, Periods p) {
		return new Activity(label, count(sql, p.start(p.today())), count(sql, p.start(p.week())),
				count(sql, p.start(p.month())));
	}

	private Activity daily(String label, String name, Periods p) {
		return new Activity(label, stat(name, p.today()), stat(name, p.week()), stat(name, p.month()));
	}

	private long stat(String name, LocalDate from) {
		return count("SELECT COALESCE(SUM(count), 0) FROM daily_stats WHERE name = ? AND day >= ?", name, from);
	}

	private Claude claude(Periods p) {
		Spend monthPlans = spend(p.start(p.month()), "PLAN");
		long monthAiPlans = count("SELECT COUNT(*) FROM ai_usage WHERE kind = 'PLAN' AND used_at >= ?",
				p.start(p.month()));
		Double average = monthAiPlans == 0 || monthPlans.calls() == 0 ? null : monthPlans.usd() / monthAiPlans;
		List<String> model = jdbc.queryForList("SELECT model FROM ai_calls ORDER BY called_at DESC, id DESC LIMIT 1",
				String.class);
		return new Claude(spend(p.start(p.today()), null), spend(p.start(p.week()), null),
				spend(p.start(p.month()), null), average, model.isEmpty() ? null : model.get(0));
	}

	/** Claude calls since then (only of this kind, if given) and their estimated US$. */
	private Spend spend(OffsetDateTime from, String kind) {
		return jdbc.queryForObject("""
				SELECT COUNT(*), COALESCE(SUM(usd), 0) FROM ai_calls
				WHERE called_at >= ? AND (CAST(? AS VARCHAR) IS NULL OR kind = ?)""",
				(rs, i) -> new Spend(rs.getLong(1), rs.getBigDecimal(2).doubleValue()), from, kind, kind);
	}

	private List<GoogleUse> google(Periods p) {
		long checksToday = stat(UsageStats.GOOGLE_PLACE_CHECK, p.today());
		long checksMonth = stat(UsageStats.GOOGLE_PLACE_CHECK, p.month());
		long foodToday = stat(UsageStats.GOOGLE_RESTAURANT_SEARCH, p.today());
		long foodMonth = stat(UsageStats.GOOGLE_RESTAURANT_SEARCH, p.month());
		return List.of(
				use("Place checks and restaurant searches", "Text Search Enterprise", checksToday + foodToday,
						checksMonth + foodMonth, TEXT_SEARCH_ENTERPRISE_FREE, TEXT_SEARCH_ENTERPRISE_USD,
						"Place checks " + checksMonth + " · Restaurant searches " + foodMonth),
				use("Hotel and place hints", "Autocomplete Requests", stat(UsageStats.GOOGLE_AUTOCOMPLETE, p.today()),
						stat(UsageStats.GOOGLE_AUTOCOMPLETE, p.month()), AUTOCOMPLETE_FREE, AUTOCOMPLETE_USD, null),
				use("Photos", "Place Details Photos", stat(UsageStats.GOOGLE_PHOTO, p.today()),
						stat(UsageStats.GOOGLE_PHOTO, p.month()), PHOTOS_FREE, PHOTOS_USD, null));
	}

	static GoogleUse use(String label, String googleName, long today, long month, int free, double usdPer1000,
			String parts) {
		double usd = Math.max(0, month - free) * usdPer1000 / 1000;
		return new GoogleUse(label, googleName, today, month, free, usdPer1000, usd, parts);
	}

	private List<Limit> limits(OffsetDateTime now, Periods p) {
		OffsetDateTime dayAgo = now.minus(AiUsageLimiter.WINDOW);
		List<Limit> limits = new ArrayList<>();
		limits.add(new Limit("AI trip plans, everyone", count(
				"SELECT COUNT(*) FROM ai_usage WHERE kind = 'PLAN' AND used_at >= ?", dayAgo),
				limiter.perApp(Kind.PLAN), "last 24 hours"));
		limits.add(new Limit("AI trip plans, busiest person", count("""
				SELECT COALESCE(MAX(n), 0) FROM (SELECT COUNT(*) AS n FROM ai_usage
				WHERE kind = 'PLAN' AND used_at >= ? GROUP BY user_id) per_user""", dayAgo),
				limiter.perUser(Kind.PLAN), "last 24 hours"));
		limits.add(new Limit("AI packing lists, everyone", count(
				"SELECT COUNT(*) FROM ai_usage WHERE kind = 'PACKING' AND used_at >= ?", dayAgo),
				limiter.perApp(Kind.PACKING), "last 24 hours"));
		limits.add(new Limit("Hotel and place hints", capped(PlaceSuggester.USAGE_KIND, p.today()), suggestLimit,
				"today (UTC)"));
		limits.add(new Limit("Place checks for added stops", capped(StopEditor.USAGE_KIND, p.today()),
				addStopLimit, "today (UTC)"));
		limits.add(new Limit("Food from home searches", capped(HomeFoodFinder.USAGE_KIND, p.today()),
				homeFoodLimit, "today (UTC)"));
		limits.add(new Limit("Photos", stat(UsageStats.GOOGLE_PHOTO, p.today()), photoLimit, "today (UTC)"));
		return limits;
	}

	/** Today's count of a Google call kind that has a daily cap (google_daily_usage). */
	private long capped(String kind, LocalDate today) {
		return count("SELECT COALESCE(SUM(calls), 0) FROM google_daily_usage WHERE kind = ? AND day = ?", kind, today);
	}

	private long count(String sql, Object... args) {
		Object n = jdbc.queryForObject(sql, Object.class, args);
		return n instanceof BigDecimal d ? d.longValue() : ((Number) n).longValue();
	}

	// ----- People -----------------------------------------------------------------------------------------------

	/** What one person used, read from ai_usage and trip_plans. */
	private static final class Used {
		long plans24h, plansMonth, plansTotal, packing, trips;
		OffsetDateTime lastAi, lastTrip;
	}

	/** Everyone who signed up and what they used, most recently active first. */
	public AdminUsers userList() {
		OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
		OffsetDateTime monthStart = now.toLocalDate().withDayOfMonth(1).atStartOfDay().atOffset(ZoneOffset.UTC);
		Map<String, Used> used = new HashMap<>();
		jdbc.query("""
				SELECT user_id,
				       COUNT(*) FILTER (WHERE kind = 'PLAN' AND used_at >= ?),
				       COUNT(*) FILTER (WHERE kind = 'PLAN' AND used_at >= ?),
				       COUNT(*) FILTER (WHERE kind = 'PLAN'),
				       COUNT(*) FILTER (WHERE kind = 'PACKING'),
				       MAX(used_at)
				FROM ai_usage GROUP BY user_id""", rs -> {
			Used u = used.computeIfAbsent(rs.getString(1), id -> new Used());
			u.plans24h = rs.getLong(2);
			u.plansMonth = rs.getLong(3);
			u.plansTotal = rs.getLong(4);
			u.packing = rs.getLong(5);
			u.lastAi = rs.getObject(6, OffsetDateTime.class);
		}, now.minus(AiUsageLimiter.WINDOW), monthStart);
		jdbc.query("SELECT user_id, COUNT(*), MAX(created_at) FROM trip_plans GROUP BY user_id", rs -> {
			Used u = used.computeIfAbsent(rs.getString(1), id -> new Used());
			u.trips = rs.getLong(2);
			u.lastTrip = rs.getObject(3, OffsetDateTime.class);
		});
		Double planUsd = averageCost("PLAN");
		Double packingUsd = averageCost("PACKING");

		Optional<List<Login>> logins = supabase.listLogins();
		Map<String, Login> byId = new HashMap<>();
		logins.ifPresent(list -> list.forEach(l -> byId.put(l.id(), l)));
		// With Supabase: every login (deleted accounts have no rows left). Without: whoever has rows, no emails.
		Set<String> ids = new LinkedHashSet<>(logins.isPresent() ? byId.keySet() : used.keySet());
		List<UserUsage> users = new ArrayList<>();
		for (String id : ids) {
			Login login = byId.get(id);
			Used u = used.getOrDefault(id, new Used());
			Double usd = planUsd == null && packingUsd == null ? null
					: u.plansTotal * (planUsd == null ? 0 : planUsd) + u.packing * (packingUsd == null ? 0 : packingUsd);
			users.add(new UserUsage(id, login == null ? null : login.email(), login == null ? null : login.createdAt(),
					login == null ? null : login.lastSignInAt(),
					latest(u.lastAi, u.lastTrip, login == null ? null : login.lastSignInAt()), u.plans24h,
					u.plansMonth, u.plansTotal, u.packing, u.trips, usd));
		}
		users.sort(Comparator.comparing(UserUsage::lastActive, Comparator.nullsLast(Comparator.reverseOrder()))
				.thenComparing(UserUsage::joined, Comparator.nullsLast(Comparator.reverseOrder())));
		return new AdminUsers(users, limiter.perUser(Kind.PLAN), logins.isPresent() ? null
				: "Emails and sign-up dates need SUPABASE_SECRET_KEY on the server, and Supabase must answer.");
	}

	private static OffsetDateTime latest(OffsetDateTime... times) {
		OffsetDateTime latest = null;
		for (OffsetDateTime t : times) {
			if (t != null && (latest == null || t.isAfter(latest))) {
				latest = t;
			}
		}
		return latest;
	}

	/**
	 * Average US$ of one AI plan (or packing list): the cost Claude calls were recorded with, divided by the plans
	 * made since recording started (so retries are included). Null if nothing was recorded yet.
	 */
	Double averageCost(String kind) {
		return jdbc.query("""
				SELECT SUM(c.usd), (SELECT COUNT(*) FROM ai_usage u WHERE u.kind = ? AND u.used_at >= MIN(c.called_at))
				FROM ai_calls c WHERE c.kind = ? AND c.usd IS NOT NULL""", rs -> {
			rs.next();
			BigDecimal sum = rs.getBigDecimal(1);
			long plans = rs.getLong(2);
			return sum == null || plans == 0 ? null : sum.doubleValue() / plans;
		}, kind, kind);
	}

	// ----- Day by day -------------------------------------------------------------------------------------------

	/** Everything counted per UTC day over the last `days` days (7 to 90), with the most planned and saved cities. */
	public AdminTrends trends(int days) {
		int n = Math.max(7, Math.min(90, days));
		LocalDate to = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
		LocalDate from = to.minusDays(n - 1);
		OffsetDateTime start = from.atStartOfDay().atOffset(ZoneOffset.UTC);
		Map<LocalDate, long[]> c = new TreeMap<>(); // aiPlans, sample, failed, packing, trips, active, google
		Map<LocalDate, Double> usd = new HashMap<>();
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
			c.put(d, new long[7]);
		}
		jdbc.query("""
				SELECT (used_at AT TIME ZONE 'UTC')::date AS d, COUNT(*) FILTER (WHERE kind = 'PLAN'),
				       COUNT(*) FILTER (WHERE kind = 'PACKING'), COUNT(DISTINCT user_id)
				FROM ai_usage WHERE used_at >= ? GROUP BY d""", rs -> {
			long[] row = c.get(rs.getObject(1, LocalDate.class));
			if (row != null) {
				row[0] = rs.getLong(2);
				row[3] = rs.getLong(3);
				row[5] = rs.getLong(4);
			}
		}, start);
		jdbc.query("SELECT day, name, SUM(count) FROM daily_stats WHERE day >= ? GROUP BY day, name", rs -> {
			long[] row = c.get(rs.getObject(1, LocalDate.class));
			String name = rs.getString(2);
			if (row == null) {
				return;
			}
			if (UsageStats.PLAN_SAMPLE.equals(name)) {
				row[1] += rs.getLong(3);
			}
			else if (UsageStats.PLAN_FAILED.equals(name)) {
				row[2] += rs.getLong(3);
			}
			else if (name.startsWith("GOOGLE_")) {
				row[6] += rs.getLong(3);
			}
		}, from);
		jdbc.query("""
				SELECT (created_at AT TIME ZONE 'UTC')::date AS d, COUNT(*) FROM trip_plans
				WHERE created_at >= ? GROUP BY d""", rs -> {
			long[] row = c.get(rs.getObject(1, LocalDate.class));
			if (row != null) {
				row[4] = rs.getLong(2);
			}
		}, start);
		jdbc.query("""
				SELECT (called_at AT TIME ZONE 'UTC')::date AS d, COALESCE(SUM(usd), 0) FROM ai_calls
				WHERE called_at >= ? GROUP BY d""",
				rs -> {
					usd.put(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2).doubleValue());
				}, start);
		Optional<List<Login>> logins = supabase.listLogins();
		Map<LocalDate, Long> signups = new HashMap<>();
		logins.ifPresent(list -> list.stream()
				.filter(l -> l.createdAt() != null)
				.map(l -> l.createdAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate())
				.forEach(d -> signups.merge(d, 1L, Long::sum)));

		List<AdminTrends.Day> daily = new ArrayList<>();
		long[] sum = new long[7];
		double usdSum = 0;
		long signupSum = 0;
		for (Map.Entry<LocalDate, long[]> e : c.entrySet()) {
			long[] r = e.getValue();
			double dayUsd = usd.getOrDefault(e.getKey(), 0.0);
			Long daySignups = logins.isPresent() ? signups.getOrDefault(e.getKey(), 0L) : null;
			daily.add(new AdminTrends.Day(e.getKey(), r[0], r[1], r[2], r[3], r[4], daySignups, r[5], dayUsd, r[6]));
			for (int i = 0; i < r.length; i++) {
				sum[i] += r[i];
			}
			usdSum += dayUsd;
			signupSum += daySignups == null ? 0 : daySignups;
		}
		long activeInPeriod = count("SELECT COUNT(DISTINCT user_id) FROM ai_usage WHERE used_at >= ?", start);
		AdminTrends.Day totals = new AdminTrends.Day(null, sum[0], sum[1], sum[2], sum[3], sum[4],
				logins.isPresent() ? signupSum : null, activeInPeriod, usdSum, sum[6]);
		List<Place> planned = jdbc.query("""
				SELECT place, COUNT(*) FROM ai_calls WHERE kind = 'PLAN' AND place IS NOT NULL AND called_at >= ?
				GROUP BY place ORDER BY 2 DESC, place LIMIT 8""", (rs, i) -> new Place(rs.getString(1), rs.getLong(2)),
				start);
		List<Place> saved = jdbc.query("""
				SELECT city || ', ' || country AS place, COUNT(*) FROM trip_plans WHERE created_at >= ?
				GROUP BY place ORDER BY 2 DESC, place LIMIT 8""", (rs, i) -> new Place(rs.getString(1), rs.getLong(2)),
				start);
		return new AdminTrends(n, from, to, daily, totals, planned, saved, countingSince());
	}
}
