package com.tripmate.tripmate_backend.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

class HealthControllerTest {

	@Test
	void reportsShortCommitOnRender() {
		assertThat(new HealthController("467af29c1d2e3f4a5b6c7d8e9f0a1b2c3d4e5f6a").health())
				.isEqualTo(Map.of("status", "ok", "commit", "467af29"));
	}

	@Test
	void reportsLocalWhenNoCommitIsSet() {
		assertThat(new HealthController("").health())
				.isEqualTo(Map.of("status", "ok", "commit", "local"));
	}
}
