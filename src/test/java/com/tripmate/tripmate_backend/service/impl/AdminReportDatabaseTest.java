package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tripmate.tripmate_backend.model.AdminSummary;
import com.tripmate.tripmate_backend.model.AdminSummary.Activity;
import com.tripmate.tripmate_backend.model.AdminSummary.Limit;
import com.tripmate.tripmate_backend.model.AdminTrends;
import com.tripmate.tripmate_backend.model.AdminUsers;
import com.tripmate.tripmate_backend.model.AdminUsers.UserUsage;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.service.impl.SupabaseAdminClient.Login;

/**
 * The admin summary adds up the real (local) database correctly. Runs in 2031 so other local data (all older)
 * stays out of the "today / last 7 days / this month" counts. Needs `docker compose up -d`.
 */
@SpringBootTest
class AdminReportDatabaseTest {

	private static final String NOW = "2031-03-15T10:00:00Z";

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	@AfterEach
	void clean() {
		jdbc.update("DELETE FROM ai_usage WHERE user_id LIKE 'admin-test-%'");
		jdbc.update("DELETE FROM trip_plans WHERE user_id LIKE 'admin-test-%'");
		jdbc.update("DELETE FROM daily_stats WHERE day >= DATE '2031-01-01'");
		jdbc.update("DELETE FROM ai_calls WHERE called_at >= TIMESTAMPTZ '2031-01-01T00:00:00Z'");
		jdbc.update("DELETE FROM google_daily_usage WHERE day >= DATE '2031-01-01'");
	}

	private static Clock at(String instant) {
		return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
	}

	private UsageStats statsAt(String instant) {
		return new UsageStats(jdbc, at(instant));
	}

	private void aiUsage(String kind, String user, String at) {
		jdbc.update("INSERT INTO ai_usage (kind, user_id, used_at) VALUES (?, ?, ?)", kind, user,
				OffsetDateTime.parse(at));
	}

	private static OffsetDateTime t(String at) {
		return OffsetDateTime.parse(at);
	}

	/** Two people's use in March 2031, and three logins (one never used anything). */
	private AdminReport withTestData() {
		aiUsage("PLAN", "admin-test-a", "2031-03-15T09:00:00Z"); // today
		aiUsage("PLAN", "admin-test-a", "2031-03-14T12:00:00Z"); // last 24 h
		aiUsage("PLAN", "admin-test-a", "2031-03-12T12:00:00Z"); // last 7 days
		aiUsage("PLAN", "admin-test-b", "2031-03-02T12:00:00Z"); // this month only
		aiUsage("PACKING", "admin-test-a", "2031-03-15T09:00:00Z");
		jdbc.update("""
				INSERT INTO trip_plans (country, city, start_date, end_date, plan_json, created_at, user_id)
				VALUES ('Japan', 'Kyoto', DATE '2031-04-01', DATE '2031-04-02', '{}'::jsonb, ?, 'admin-test-a')""",
				t("2031-03-15T09:30:00Z"));
		UsageStats today = statsAt("2031-03-15T09:00:00Z");
		today.add(UsageStats.GOOGLE_PLACE_CHECK);
		today.add(UsageStats.GOOGLE_PLACE_CHECK);
		today.add(UsageStats.GOOGLE_RESTAURANT_SEARCH);
		today.add(UsageStats.GOOGLE_PHOTO);
		today.add(UsageStats.PLAN_FAILED);
		statsAt("2031-03-01T09:00:00Z").add(UsageStats.GOOGLE_PLACE_CHECK);
		today.claudeCall("PLAN", "Kyoto, Japan", "claude-sonnet-5-5", 1000, 2000, 0.03);
		today.claudeCall("PACKING", "Kyoto, Japan", "claude-sonnet-5-5", 100, 200, 0.01);
		statsAt("2031-03-02T12:00:00Z").claudeCall("PLAN", "Osaka, Japan", "claude-sonnet-5-5", 1000, 3000, 0.05);
		jdbc.update("INSERT INTO google_daily_usage (day, kind, calls) VALUES (DATE '2031-03-15', 'PLACE_SUGGEST', 7)");

		SupabaseAdminClient supabase = mock(SupabaseAdminClient.class);
		when(supabase.listLogins()).thenReturn(Optional.of(List.of(
				new Login("admin-test-a", "a@example.test", t("2031-03-14T08:00:00Z"), t("2031-03-15T08:00:00Z")),
				new Login("admin-test-b", "b@example.test", t("2031-03-03T08:00:00Z"), t("2031-03-03T08:00:00Z")),
				new Login("admin-test-c", "c@example.test", t("2030-01-01T08:00:00Z"), null))));
		AiUsageLimiter limiter = mock(AiUsageLimiter.class);
		when(limiter.perApp(Kind.PLAN)).thenReturn(30);
		when(limiter.perUser(Kind.PLAN)).thenReturn(15);
		when(limiter.perApp(Kind.PACKING)).thenReturn(60);

		return new AdminReport(jdbc, supabase, limiter, 500, 300, 50, 20, at(NOW));
	}

	@Test
	void addsUpPeopleUseCostsAndLimits() {
		AdminSummary summary = withTestData().summary();

		assertThat(summary.countingSince()).isNotNull();
		assertThat(summary.users()).isEqualTo(new AdminSummary.Users(3, 1, 2, 1, 1, summary.users().withSavedTrips(),
				null));
		assertThat(summary.users().withSavedTrips()).isPositive();

		assertThat(summary.activity()).contains(
				new Activity("AI trip plans", 1, 3, 4),
				new Activity("AI plans that failed", 1, 1, 1),
				new Activity("AI packing lists", 1, 1, 1),
				new Activity("Trips saved", 1, 1, 1));

		assertThat(summary.claude().today().calls()).isEqualTo(2);
		assertThat(summary.claude().today().usd()).isCloseTo(0.04, within(1e-9));
		assertThat(summary.claude().thisMonth().calls()).isEqualTo(3);
		assertThat(summary.claude().thisMonth().usd()).isCloseTo(0.09, within(1e-9));
		assertThat(summary.claude().averagePlanUsd()).isCloseTo(0.02, within(1e-9)); // US$0.08 over 4 AI plans
		assertThat(summary.claude().model()).isEqualTo("claude-sonnet-5-5");

		AdminSummary.GoogleUse textSearch = summary.google().get(0);
		assertThat(textSearch.today()).isEqualTo(3);
		assertThat(textSearch.thisMonth()).isEqualTo(4);
		assertThat(textSearch.estimatedUsd()).isZero(); // still inside the 1,000 free
		assertThat(textSearch.parts()).isEqualTo("Place checks 3 · Restaurant searches 1");

		assertThat(summary.limits()).contains(
				new Limit("AI trip plans, everyone", 2, 30, "last 24 hours"),
				new Limit("AI trip plans, busiest person", 2, 15, "last 24 hours"),
				new Limit("AI packing lists, everyone", 1, 60, "last 24 hours"),
				new Limit("Hotel and place hints", 7, 300, "today (UTC)"),
				new Limit("Photos", 1, 500, "today (UTC)"));
	}

	@Test
	void listsEveryoneWithWhatTheyUsedMostRecentlyActiveFirst() {
		AdminUsers list = withTestData().userList();

		assertThat(list.planLimitPerUser()).isEqualTo(15);
		assertThat(list.note()).isNull();
		assertThat(list.users()).extracting(UserUsage::email).containsExactly("a@example.test", "b@example.test",
				"c@example.test");
		UserUsage a = list.users().get(0);
		assertThat(List.of(a.aiPlansLast24h(), a.aiPlansThisMonth(), a.aiPlansTotal(), a.packingLists(), a.savedTrips()))
				.containsExactly(2L, 3L, 3L, 1L, 1L);
		assertThat(a.lastActive()).isEqualTo(t("2031-03-15T09:30:00Z")); // the saved trip
		// plans cost US$0.08 over 4 plans, the packing list US$0.01: 3 × 0.02 + 1 × 0.01
		assertThat(a.estimatedUsd()).isCloseTo(0.07, within(1e-9));
		assertThat(list.users().get(1).lastActive()).isEqualTo(t("2031-03-03T08:00:00Z")); // last login
		assertThat(list.users().get(2).lastActive()).isNull();
		assertThat(list.users().get(2).estimatedUsd()).isZero();
	}

	@Test
	void reportsEachDayAndThePopularCities() {
		AdminReport report = withTestData();

		AdminTrends week = report.trends(3); // at least 7 days
		assertThat(week.days()).isEqualTo(7);
		assertThat(week.from()).isEqualTo(java.time.LocalDate.of(2031, 3, 9));
		assertThat(week.daily()).hasSize(7);
		AdminTrends.Day today = week.daily().get(6);
		assertThat(today).isEqualTo(new AdminTrends.Day(java.time.LocalDate.of(2031, 3, 15), 1, 0, 1, 1, 1, 0L, 1,
				today.claudeUsd(), 4));
		assertThat(today.claudeUsd()).isCloseTo(0.04, within(1e-9));
		assertThat(week.daily().get(5).signups()).isEqualTo(1L);
		assertThat(week.totals().aiPlans()).isEqualTo(3);
		assertThat(week.totals().activeUsers()).isEqualTo(1);
		assertThat(week.totals().signups()).isEqualTo(1L);
		assertThat(week.plannedPlaces()).containsExactly(new AdminTrends.Place("Kyoto, Japan", 1));
		assertThat(week.savedPlaces()).containsExactly(new AdminTrends.Place("Kyoto, Japan", 1));

		AdminTrends month = report.trends(30);
		assertThat(month.plannedPlaces()).extracting(AdminTrends.Place::name).containsExactly("Kyoto, Japan",
				"Osaka, Japan");
		assertThat(month.totals().activeUsers()).isEqualTo(2);
	}

	@Test
	void withoutSupabaseOnlyLoginCountsAreMissing() {
		SupabaseAdminClient supabase = mock(SupabaseAdminClient.class);
		when(supabase.listLogins()).thenReturn(Optional.empty());

		AdminSummary summary = new AdminReport(jdbc, supabase, mock(AiUsageLimiter.class), 500, 300, 50, 20, at(NOW))
				.summary();

		assertThat(summary.users().total()).isNull();
		assertThat(summary.users().note()).contains("SUPABASE_SECRET_KEY");
		assertThat(summary.claude().averagePlanUsd()).isNull();
	}

	@Test
	void googleCostOnlyStartsAfterTheFreeAllowance() {
		assertThat(AdminReport.use("x", "y", 0, 1_500, 1_000, 35.0, null).estimatedUsd()).isCloseTo(17.5, within(1e-9));
		assertThat(AdminReport.use("x", "y", 0, 999, 1_000, 35.0, null).estimatedUsd()).isZero();
	}
}
