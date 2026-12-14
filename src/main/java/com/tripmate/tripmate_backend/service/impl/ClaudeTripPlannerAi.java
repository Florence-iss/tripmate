package com.tripmate.tripmate_backend.service.impl;

import java.time.Month;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.anthropic.bedrock.backends.BedrockMantleBackend;
import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.StructuredOutputConfig;
import com.tripmate.tripmate_backend.model.AiPackingDraft;
import com.tripmate.tripmate_backend.model.AiPlanDraft;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TransportMode;
import com.tripmate.tripmate_backend.model.TravelStyle;
import com.tripmate.tripmate_backend.service.AiUnavailableException;
import com.tripmate.tripmate_backend.service.PackingAi;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.TripPlannerAi;

import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.regions.Region;

/**
 * Claude writes the draft plan (JSON matching AiPlanDraft) and city must-pack lists (AiPackingDraft) as
 * structured output.
 * Only active when tripmate.ai.enabled=true. tripmate.ai.provider picks the connection:
 * "anthropic" (default) uses Anthropic's API with ANTHROPIC_API_KEY (prepaid credits, hard spending cap);
 * "bedrock" uses Amazon Bedrock with the AWS profile in tripmate.ai.aws-profile, or the normal AWS chain.
 */
@Service
@ConditionalOnProperty(name = "tripmate.ai.enabled", havingValue = "true")
public class ClaudeTripPlannerAi implements TripPlannerAi, PackingAi {

	private static final Logger log = LoggerFactory.getLogger(ClaudeTripPlannerAi.class);

	static final String DEFAULT_ANTHROPIC_MODEL = "claude-opus-5-5";

	/** US$ per million tokens (input, output) on Anthropic's API, for the cost line in the log. */
	private static final Map<String, double[]> PRICES = Map.of(
			"claude-opus-5-5", new double[] { 4.00, 20.00 },
			"claude-sonnet-5-5", new double[] { 2.00, 10.00 },
			"claude-haiku-5-5", new double[] { 0.10, 0.50 });
	static final String DEFAULT_BEDROCK_MODEL = "anthropic.claude-opus-5-5";

	private static final String SYSTEM_PROMPT = """
			You are TripMate, a careful travel planner. You turn a city and dates into a realistic
			day-by-day plan for a first-time visitor.

			- Use only real places that exist today. Never invent a place; if unsure, choose a better-known one.
			- Order each day's stops so travel between them is short, with realistic arrival times
			  (allow for travel, meals and time spent at each place). Use 3 to 5 stops per day.
			- Check each place is open on that weekday and date. Do not schedule a place on a day it is closed.
			- Give opening hours, the adult entry fee in local currency (0 if free), and any limits a visitor
			  must know: closed days, dress codes, last entry, booking needed, age or photo rules.
			- Weather is the typical weather for that place and time of year, not a forecast.
			- Fit the plan to the travellers: how they get around changes how far apart places can be
			  (public transport and taxis suit the city; a car makes day trips practical).
			- Give a price list of typical current local prices in local currency: meal prices per person for
			  each style, one public transport ride, taxi starting fare and price per km, a car with driver
			  per day, a self-drive car per day, and fuel per km. Do not add up any totals; the backend does that.
			- Prices are estimates; they are checked against sensible ranges before use.
			""";

	private static final String PACKING_PROMPT = """
			You are TripMate's packing helper for travellers who live in Singapore (plugs are type G, 230 V).
			List the things they must not forget for this city in this month: only things that are specific to
			the place and season. Passport, phone, charger, power bank, clothes, toiletries, medicines, cash,
			bank cards and travel insurance are already on their list, so leave those out.

			Think about: the plug adapter needed (say the plug type; leave it out if type G works), dress codes
			at the main sights (e.g. covered shoulders and knees at temples), the usual weather that month,
			local customs (e.g. cash-only places, shoes off indoors), the kind of walking and terrain, and
			health (e.g. insect repellent, altitude, strong sun).

			Give 5 to 10 items, most important first. Each item has a short name and one plain sentence on why
			it's needed here, naming the place or month where it helps.
			""";

	private final AnthropicClient client;
	private final String model;
	/** How hard Claude thinks before answering (AI_EFFORT); null = the model's own default. */
	private final OutputConfig.Effort effort;
	private UsageStats stats; // null = costs only go to the log

	@Autowired
	public ClaudeTripPlannerAi(
			@Value("${tripmate.ai.provider:anthropic}") String provider,
			@Value("${tripmate.ai.model:}") String model,
			@Value("${tripmate.ai.anthropic-api-key:}") String anthropicApiKey,
			@Value("${tripmate.ai.region:us-east-1}") String region,
			@Value("${tripmate.ai.aws-profile:}") String awsProfile,
			@Value("${tripmate.ai.effort:}") String effort) {
		this.effort = parseEffort(effort);
		switch (provider.trim().toLowerCase()) {
			case "anthropic" -> {
				if (anthropicApiKey.isBlank()) {
					throw new IllegalStateException(
							"AI_ENABLED=true needs ANTHROPIC_API_KEY (in .env) when AI_PROVIDER is anthropic");
				}
				this.client = AnthropicOkHttpClient.builder().apiKey(anthropicApiKey).build();
				this.model = model.isBlank() ? DEFAULT_ANTHROPIC_MODEL : model;
			}
			case "bedrock" -> {
				BedrockMantleBackend.Builder backend = BedrockMantleBackend.builder().fromEnv().region(Region.of(region));
				if (!awsProfile.isBlank()) {
					// awsProfile(...) is ignored after fromEnv(), so pass that profile's credentials explicitly
					backend.awsCredentialsProvider(ProfileCredentialsProvider.create(awsProfile));
				}
				this.client = AnthropicOkHttpClient.builder().backend(backend.build()).build();
				this.model = model.isBlank() ? DEFAULT_BEDROCK_MODEL : model;
			}
			default -> throw new IllegalStateException(
					"AI_PROVIDER must be 'anthropic' or 'bedrock', not '" + provider + "'");
		}
	}

	private static String describe(TravelStyle style) {
		return switch (style) {
			case BUDGET -> "budget (street food, simple places)";
			case MIDRANGE -> "mid-range";
			case COMFORT -> "comfort (good restaurants)";
		};
	}

	private static String describe(TransportMode mode) {
		return switch (mode) {
			case TRANSIT -> "public transport and walking";
			case TAXI -> "taxi";
			case CAR_WITH_DRIVER -> "car with driver";
			case SELF_DRIVE -> "self-drive car";
		};
	}

	/** Keeps each call's cost for the admin page; missing in some tests. */
	@Autowired(required = false)
	void setUsageStats(UsageStats stats) {
		this.stats = stats;
	}

	/** For tests: use a ready-made client (e.g. pointed at a fake server). */
	ClaudeTripPlannerAi(AnthropicClient client, String model) {
		this(client, model, null);
	}

	ClaudeTripPlannerAi(AnthropicClient client, String model, String effort) {
		this.client = client;
		this.model = model;
		this.effort = parseEffort(effort);
	}

	/** "low", "medium", "high", "xhigh" or "max"; blank = leave it to the model. */
	static OutputConfig.Effort parseEffort(String effort) {
		if (effort == null || effort.isBlank()) {
			return null;
		}
		String level = effort.trim().toLowerCase(Locale.ROOT);
		if (!List.of("low", "medium", "high", "xhigh", "max").contains(level)) {
			throw new IllegalStateException("AI_EFFORT must be low, medium, high, xhigh or max, not '" + effort + "'");
		}
		return OutputConfig.Effort.of(level);
	}

	/** Claude's answer must match this record's JSON shape; also carries the effort setting, if any. */
	private <T> StructuredOutputConfig<T> output(Class<T> shape) {
		StructuredOutputConfig.Builder<T> config = StructuredOutputConfig.<T>builder().format(shape);
		if (effort != null) {
			config.effort(effort);
		}
		return config.build();
	}

	@Override
	public AiPlanDraft draftPlan(PlanRequest request) {
		long days = ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1;
		String ask = """
				Plan a %d-day trip to %s, %s from %s (%s) to %s (%s).
				Travellers: %d. Style: %s. Getting around by: %s.
				%sReturn exactly %d days, numbered from 1, with dates in order.
				""".formatted(days, request.city(), request.country(),
				request.startDate(), request.startDate().getDayOfWeek(),
				request.endDate(), request.endDate().getDayOfWeek(),
				request.travelersOrDefault(), describe(request.styleOrDefault()),
				describe(request.transportOrDefault()),
				request.hasStay() ? "Staying at: " + request.stayAt().trim()
						+ ". Start and end each day there. Begin each day at its stop farthest from there and work"
						+ " back towards it, so the day ends nearby.\n" : "",
				days);

		StructuredMessageCreateParams<AiPlanDraft> params = MessageCreateParams.builder()
				.model(model)
				.maxTokens(16000L)
				.system(SYSTEM_PROMPT)
				.outputConfig(output(AiPlanDraft.class))
				.addUserMessage(ask)
				.build();

		StructuredMessage<AiPlanDraft> response;
		try {
			response = client.messages().create(params);
		}
		catch (AnthropicServiceException e) {
			// Anthropic answered with an error status (401, 429, 5xx …): no plan was written, nothing was charged
			throw new AiUnavailableException("Claude request failed: " + e.getMessage(), e);
		}
		catch (AnthropicException e) {
			// e.g. a timeout or an unreadable answer: Claude may already have done (paid) work, so it still counts
			throw new PlanGenerationException("Claude request failed: " + e.getMessage(), e);
		}

		logCost("PLAN", placeOf(request.city(), request.country()), "plan for " + request.city() + " (" + days + " days)",
				response);
		StopReason stop = response.stopReason().orElse(null);
		if (StopReason.REFUSAL.equals(stop)) {
			throw new PlanGenerationException("Claude declined to plan this trip");
		}
		if (StopReason.MAX_TOKENS.equals(stop)) {
			throw new PlanGenerationException("The plan was too long and got cut off");
		}
		return response.content().stream()
				.flatMap(block -> block.text().stream())
				.map(text -> text.text())
				.findFirst()
				.orElseThrow(() -> new PlanGenerationException("Claude returned no plan"));
	}

	@Override
	public AiPackingDraft draftPackingList(String city, String country, Month month) {
		String ask = "City: %s, %s. Travel month: %s.".formatted(city.trim(), country.trim(),
				month.getDisplayName(TextStyle.FULL, Locale.ENGLISH));
		StructuredMessageCreateParams<AiPackingDraft> params = MessageCreateParams.builder()
				.model(model)
				.maxTokens(8000L)
				.system(PACKING_PROMPT)
				.outputConfig(output(AiPackingDraft.class))
				.addUserMessage(ask)
				.build();

		StructuredMessage<AiPackingDraft> response;
		try {
			response = client.messages().create(params);
		}
		catch (AnthropicServiceException e) {
			throw new AiUnavailableException("Claude request failed: " + e.getMessage(), e);
		}
		catch (AnthropicException e) {
			throw new PlanGenerationException("Claude request failed: " + e.getMessage(), e);
		}

		logCost("PACKING", placeOf(city, country), "packing list for " + city.trim(), response);
		StopReason stop = response.stopReason().orElse(null);
		if (StopReason.REFUSAL.equals(stop)) {
			throw new PlanGenerationException("Claude declined to write this packing list");
		}
		if (StopReason.MAX_TOKENS.equals(stop)) {
			throw new PlanGenerationException("The packing list got cut off");
		}
		return response.content().stream()
				.flatMap(block -> block.text().stream())
				.map(text -> text.text())
				.findFirst()
				.orElseThrow(() -> new PlanGenerationException("Claude returned no packing list"));
	}

	/**
	 * One log line per paid Claude call, e.g. "Claude plan for Kyoto (3 days): 1200 in + 5400 out tokens ≈ US$0.0564",
	 * and the same call kept for the admin page (kind PLAN or PACKING).
	 */
	private void logCost(String kind, String place, String what, StructuredMessage<?> response) {
		long in = response.usage().inputTokens();
		long out = response.usage().outputTokens();
		log.info("Claude {}: {} in + {} out tokens{}", what, in, out, costText(model, in, out));
		if (stats != null) {
			stats.claudeCall(kind, place, model, in, out, usd(model, in, out));
		}
	}

	/** "Kyoto, Japan" for the admin report's destinations. */
	static String placeOf(String city, String country) {
		String c = city == null ? "" : city.trim();
		String n = country == null ? "" : country.trim();
		return n.isEmpty() ? c : c + ", " + n;
	}

	/** " ≈ US$0.0564" at Anthropic's prices, or "" for a model not in PRICES. */
	static String costText(String model, long in, long out) {
		Double usd = usd(model, in, out);
		return usd == null ? "" : String.format(Locale.ROOT, " ≈ US$%.4f", usd);
	}

	/** US$ for these tokens at Anthropic's prices, or null for a model not in PRICES. */
	static Double usd(String model, long in, long out) {
		double[] price = PRICES.get(model.replaceFirst("^(global\\.|us\\.)?anthropic\\.", ""));
		return price == null ? null : (in * price[0] + out * price[1]) / 1_000_000;
	}
}
