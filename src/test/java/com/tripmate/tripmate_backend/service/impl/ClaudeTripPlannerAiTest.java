package com.tripmate.tripmate_backend.service.impl;

import static com.tripmate.tripmate_backend.service.impl.TestDrafts.KYOTO_2_DAYS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.tripmate.tripmate_backend.model.AiPackingDraft;
import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.service.AiUnavailableException;
import com.tripmate.tripmate_backend.service.PlanGenerationException;

/** Uses a fake Anthropic server on localhost; never calls (or pays for) real Claude. */
class ClaudeTripPlannerAiTest {

	private static final String DRAFT_JSON = """
			{"localCurrency":"JPY","approxRateToSgd":0.0081,"thingsToBring":["Walking shoes"],
			 "mustTryFood":[{"name":"Yudofu","description":"Simmered tofu"}],
			 "prices":{"budgetMeals":{"breakfast":300,"lunch":600,"dinner":800},
			   "midrangeMeals":{"breakfast":800,"lunch":1500,"dinner":2200},
			   "comfortMeals":{"breakfast":2000,"lunch":4000,"dinner":7000},
			   "transitFarePerRide":200,"taxiBaseFare":500,"taxiPerKm":400,"carWithDriverPerDay":25000,
			   "selfDrivePerDay":8000,"fuelPerKm":20},
			 "days":[{"dayNumber":1,"date":"2026-11-02","weatherSummary":"Usually mild","minTempC":9,"maxTempC":18,
			   "stops":[{"name":"Kiyomizu-dera","arriveAt":"08:30","openingHours":"6:00–18:00","entryFeeLocal":500,
			     "limits":[]}]}]}""";

	private HttpServer server;
	private final AtomicReference<String> lastRequest = new AtomicReference<>();

	@AfterEach
	void stop() {
		if (server != null) {
			server.stop(0);
		}
	}

	/** Starts a fake /v1/messages that answers with the given stop reason and text. */
	private ClaudeTripPlannerAi plannerAgainstFakeApi(String stopReason, String text) throws IOException {
		return plannerAgainstFakeApi(stopReason, text, null);
	}

	private ClaudeTripPlannerAi plannerAgainstFakeApi(String stopReason, String text, String effort)
			throws IOException {
		String body = """
				{"id":"msg_test","type":"message","role":"assistant","model":"claude-opus-5-5",
				 "content":[{"type":"text","text":%s}],"stop_reason":"%s","stop_sequence":null,
				 "usage":{"input_tokens":10,"output_tokens":20}}""".formatted(jsonString(text), stopReason);
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/messages", exchange -> {
			lastRequest.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
		server.start();
		return new ClaudeTripPlannerAi(AnthropicOkHttpClient.builder().apiKey("test-key").maxRetries(0)
				.baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build(), "claude-opus-5-5", effort);
	}

	private static String jsonString(String s) throws IOException {
		return new ObjectMapper().writeValueAsString(s);
	}

	@Test
	void sendsTripAndReadsStructuredPlan() throws IOException {
		AiPlanDraft draft = plannerAgainstFakeApi("end_turn", DRAFT_JSON).draftPlan(KYOTO_2_DAYS);

		assertThat(draft.localCurrency()).isEqualTo("JPY");
		assertThat(draft.days().get(0).stops().get(0).name()).isEqualTo("Kiyomizu-dera");
		assertThat(draft.prices().taxiPerKm()).isEqualTo(400);
		assertThat(lastRequest.get())
				.contains("\"model\":\"claude-opus-5-5\"")
				.contains("Plan a 2-day trip to Kyoto, Japan")
				.contains("\"output_config\"");
	}

	@Test
	void eachCallsCostIsKeptForTheAdminPage() throws IOException {
		UsageStats stats = org.mockito.Mockito.mock(UsageStats.class);
		ClaudeTripPlannerAi planner = plannerAgainstFakeApi("end_turn", DRAFT_JSON);
		planner.setUsageStats(stats);

		planner.draftPlan(KYOTO_2_DAYS);

		// 10 in + 20 out tokens at Opus 5.5's US$4 / US$20 per million
		org.mockito.Mockito.verify(stats).claudeCall("PLAN", "Kyoto, Japan", "claude-opus-5-5", 10, 20, 0.00044);
		assertThat(ClaudeTripPlannerAi.usd("some-other-model", 10, 20)).isNull();
	}

	@Test
	void sendsCityAndMonthAndReadsPackingList() throws IOException {
		String items = """
				{"items":[{"name":"Plug adapter (type A)","reason":"Japan uses type A plugs."}]}""";
		AiPackingDraft draft = plannerAgainstFakeApi("end_turn", items)
				.draftPackingList("Kyoto", "Japan", java.time.Month.JANUARY);

		assertThat(draft.items()).extracting(AiPackingDraft.Item::name).containsExactly("Plug adapter (type A)");
		assertThat(lastRequest.get())
				.contains("City: Kyoto, Japan. Travel month: January.")
				.contains("\"output_config\"");
	}

	@Test
	void effortSettingIsSentWithThePlanShape() throws IOException {
		plannerAgainstFakeApi("end_turn", DRAFT_JSON, "low").draftPlan(KYOTO_2_DAYS);

		assertThat(lastRequest.get()).contains("\"effort\":\"low\"").contains("\"json_schema\"");
	}

	@Test
	void blankEffortLeavesItToTheModel() throws IOException {
		plannerAgainstFakeApi("end_turn", DRAFT_JSON, " ").draftPlan(KYOTO_2_DAYS);

		assertThat(lastRequest.get()).doesNotContain("\"effort\"").contains("\"json_schema\"");
	}

	@Test
	void unknownEffortIsRejectedAtStartup() {
		assertThatThrownBy(() -> ClaudeTripPlannerAi.parseEffort("fast"))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("AI_EFFORT");
		assertThat(ClaudeTripPlannerAi.parseEffort("MEDIUM")).hasToString("medium");
	}

	@Test
	void packingListCutOffIsAnError() throws IOException {
		ClaudeTripPlannerAi planner = plannerAgainstFakeApi("max_tokens", "{\"items\":[");

		assertThatThrownBy(() -> planner.draftPackingList("Kyoto", "Japan", java.time.Month.JANUARY))
				.isInstanceOf(PlanGenerationException.class).hasMessageContaining("cut off");
	}

	@Test
	void wrongApiKeyIsReportedAsNothingCharged() throws IOException {
		// What Anthropic answered on 2026-12-03 when Render had a bad key
		byte[] bytes = """
				{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""
				.getBytes(StandardCharsets.UTF_8);
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/messages", exchange -> {
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(401, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
		server.start();
		ClaudeTripPlannerAi planner = new ClaudeTripPlannerAi(AnthropicOkHttpClient.builder().apiKey("bad-key")
				.maxRetries(0).baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build(), "claude-opus-5-5");

		assertThatThrownBy(() -> planner.draftPlan(KYOTO_2_DAYS))
				.isInstanceOf(AiUnavailableException.class).hasMessageContaining("invalid x-api-key");
	}

	@Test
	void refusalBecomesClearError() throws IOException {
		ClaudeTripPlannerAi planner = plannerAgainstFakeApi("refusal", "");

		assertThatThrownBy(() -> planner.draftPlan(KYOTO_2_DAYS))
				.isInstanceOf(PlanGenerationException.class).hasMessageContaining("declined");
	}

	@Test
	void costLineUsesAnthropicPrices() {
		assertThat(ClaudeTripPlannerAi.costText("claude-sonnet-5-5", 1_000, 5_000)).isEqualTo(" ≈ US$0.0520");
		assertThat(ClaudeTripPlannerAi.costText("anthropic.claude-opus-5-5", 1_000, 5_000)).isEqualTo(" ≈ US$0.1040");
		assertThat(ClaudeTripPlannerAi.costText("some-new-model", 1_000, 5_000)).isEmpty();
	}

	@Test
	void anthropicProviderNeedsApiKey() {
		assertThatThrownBy(() -> new ClaudeTripPlannerAi("anthropic", "", "", "us-east-1", "", ""))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("ANTHROPIC_API_KEY");
	}

	@Test
	void unknownProviderIsRejected() {
		assertThatThrownBy(() -> new ClaudeTripPlannerAi("openai", "", "key", "us-east-1", "", ""))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("anthropic' or 'bedrock");
	}
}
