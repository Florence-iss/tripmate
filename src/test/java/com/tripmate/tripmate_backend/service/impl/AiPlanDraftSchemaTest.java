package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.tripmate.tripmate_backend.model.AiPackingDraft;
import com.tripmate.tripmate_backend.model.AiPlanDraft;

/** The SDK must be able to turn AiPlanDraft into a JSON schema Claude accepts. No network call. */
class AiPlanDraftSchemaTest {

	@Test
	void draftClassProducesValidStructuredOutputSchema() {
		StructuredMessageCreateParams<AiPlanDraft> params = MessageCreateParams.builder()
				.model("anthropic.claude-opus-5-5")
				.maxTokens(16000L)
				.outputConfig(AiPlanDraft.class)
				.addUserMessage("test")
				.build();

		String schema = params.rawParams().outputConfig().orElseThrow().format().orElseThrow().schema().toString();
		assertThat(schema).contains("approxRateToSgd", "entryFeeLocal", "arriveAt", "taxiPerKm", "midrangeMeals");
		assertThat(schema).doesNotContain("latitude", "longitude", "photoUrl", "photoCredit"); // filled from Google, never asked of Claude
	}

	@Test
	void packingDraftProducesValidStructuredOutputSchema() {
		StructuredMessageCreateParams<AiPackingDraft> params = MessageCreateParams.builder()
				.model("claude-opus-5-5")
				.maxTokens(8000L)
				.outputConfig(AiPackingDraft.class)
				.addUserMessage("test")
				.build();

		String schema = params.rawParams().outputConfig().orElseThrow().format().orElseThrow().schema().toString();
		assertThat(schema).contains("items", "name", "reason");
	}
}
