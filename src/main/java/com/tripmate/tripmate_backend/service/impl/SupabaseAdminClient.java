package com.tripmate.tripmate_backend.service.impl;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.tripmate.tripmate_backend.service.AccountDeletionException;

/**
 * Deletes Supabase logins through the Auth admin API. Needs the project's secret key (sb_secret_...),
 * which only ever lives on the server (Render's dashboard / .env) and goes only to our Supabase project,
 * in the `apikey` header as Supabase asks.
 */
@Component
public class SupabaseAdminClient {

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
}
