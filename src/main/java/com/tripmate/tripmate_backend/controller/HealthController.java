package com.tripmate.tripmate_backend.controller;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * For the host's health check and uptime monitors: answers quickly without touching the database.
 * Also says which commit is running, to check whether a deploy has gone live.
 */
@RestController
public class HealthController {

	private final String commit;

	/** Render sets RENDER_GIT_COMMIT to the deployed commit; elsewhere (e.g. on your Mac) it is "local". */
	public HealthController(@Value("${RENDER_GIT_COMMIT:}") String gitCommit) {
		String sha = gitCommit.trim();
		this.commit = sha.isEmpty() ? "local" : sha.substring(0, Math.min(7, sha.length()));
	}

	@GetMapping("/health")
	public Map<String, String> health() {
		return Map.of("status", "ok", "commit", commit);
	}
}
