package com.tripmate.tripmate_backend.service.impl;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tripmate.tripmate_backend.service.AccountDeletionException;

/**
 * Deletes and counts Supabase logins through the Auth admin API. Needs the project's secret key (sb_secret_...),
 * which only ever lives on the server (Render's dashboard / .env) and goes only to our Supabase project,
 * in the `apikey` header as Supabase asks.
 */
@Component
public class SupabaseAdminClient {

	/** Logins asked for per page, and the most pages read (so at most 10,000 logins are counted). */
	static final int PAGE_SIZE = 1000;
	static final int MAX_PAGES = 10;

	/** One login as the owner's admin page needs it: who, when it was made and when it was last used. */
	public record Login(String id, String email, @JsonProperty("created_at") OffsetDateTime createdAt,
			@JsonProperty("last_sign_in_at") OffsetDateTime lastSignInAt) {
	}

	record UserPage(List<Login> users) {
	}

	private final RestClient restClient;
	private final boolean configured;

	public SupabaseAdminClient(RestClient.Builder builder,
			@Value("${tripmate.auth.supabase-url:}") String supabaseUrl,
			@Value("${tripmate.auth.supabase-secret-key:}") String secretKey) {
		this.configured = !supabaseUrl.isBlank() && !secretKey.isBlank();
		this.restClient = builder.clone()
				.baseUrl(supabaseUrl.replaceAll("/+$", "") + "/auth/v1")
				.defaultHeader("apikey", secretKey)
				.build();
	}

	/** Deletes the login for good. A login that's already gone counts as deleted. */
	public void deleteUser(String userId) {
		if (!configured) {
			throw AccountDeletionException.notSetUp();
		}
		UUID id;
		try {
			id = UUID.fromString(userId); // Supabase user IDs are UUIDs; never put anything else in the URL
		}
		catch (IllegalArgumentException e) {
			throw AccountDeletionException.failed("Not a Supabase user ID", e);
		}
		try {
			restClient.delete().uri("/admin/users/{id}", id).retrieve().toBodilessEntity();
		}
		catch (RestClientResponseException e) {
			if (e.getStatusCode().value() != HttpStatus.NOT_FOUND.value()) {
				throw AccountDeletionException.failed("Supabase answered " + e.getStatusCode().value(), e);
			}
		}
		catch (RestClientException e) {
			throw AccountDeletionException.failed("Could not reach Supabase", e);
		}
	}

	/** Every login, for the owner's admin page; empty if the secret key isn't set or Supabase can't be asked. */
	public Optional<List<Login>> listLogins() {
		if (!configured) {
			return Optional.empty();
		}
		try {
			List<Login> all = new ArrayList<>();
			for (int page = 1; page <= MAX_PAGES; page++) {
				int pageNumber = page;
				UserPage body = restClient.get()
						.uri(u -> u.path("/admin/users").queryParam("page", pageNumber)
								.queryParam("per_page", PAGE_SIZE).build())
						.retrieve()
						.body(UserPage.class);
				List<Login> users = body == null || body.users() == null ? List.of() : body.users();
				all.addAll(users);
				if (users.size() < PAGE_SIZE) {
					break;
				}
			}
			return Optional.of(all);
		}
		catch (RestClientException e) {
			return Optional.empty();
		}
	}
}
