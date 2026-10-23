package com.tripmate.tripmate_backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.tripmate.tripmate_backend.service.TripPlannerAi;

/** The app must start with AI switched on. Builds the Claude client only; makes no API call. */
@SpringBootTest(properties = { "tripmate.ai.enabled=true", "tripmate.ai.provider=anthropic",
		"tripmate.ai.anthropic-api-key=test-key-not-used" })
class AiEnabledContextTest {

	@Autowired
	private TripPlannerAi planner;

	@Test
	void claudePlannerIsCreated() {
		assertThat(planner).isNotNull();
	}
}
