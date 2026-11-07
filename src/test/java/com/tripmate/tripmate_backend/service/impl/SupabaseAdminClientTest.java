package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.tripmate.tripmate_backend.service.AccountDeletionException;

class SupabaseAdminClientTest {

	private static final String USER = "6f1c2a8e-3b4d-4e5f-9a0b-1c2d3e4f5a6b";

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

	private SupabaseAdminClient client() {
		return new SupabaseAdminClient(builder, "https://proj.supabase.co/", "sb_secret_test");
	}

	@Test
	void deletesTheLoginWithTheSecretKeyInTheApikeyHeader() {
		SupabaseAdminClient client = client();
		server.expect(requestTo("https://proj.supabase.co/auth/v1/admin/users/" + USER))
				.andExpect(method(HttpMethod.DELETE))
				.andExpect(header("apikey", "sb_secret_test"))
				.andExpect(headerDoesNotExist("Authorization"))
				.andRespond(withSuccess());

		client.deleteUser(USER);
		server.verify();
	}

	@Test
	void aLoginThatIsAlreadyGoneCountsAsDeleted() {
		SupabaseAdminClient client = client();
		server.expect(requestTo("https://proj.supabase.co/auth/v1/admin/users/" + USER)).andRespond(withResourceNotFound());

		client.deleteUser(USER);
		server.verify();
	}

	@Test
	void failsWhenSupabaseRefusesOrBreaks() {
		SupabaseAdminClient client = client();
		server.expect(requestTo("https://proj.supabase.co/auth/v1/admin/users/" + USER)).andRespond(withUnauthorizedRequest());
		assertThatThrownBy(() -> client.deleteUser(USER)).isInstanceOf(AccountDeletionException.class)
				.hasMessageContaining("401");

		server.reset();
		server.expect(requestTo("https://proj.supabase.co/auth/v1/admin/users/" + USER)).andRespond(withServerError());
		assertThatThrownBy(() -> client.deleteUser(USER)).isInstanceOf(AccountDeletionException.class);
	}

	@Test
	void refusesAnythingThatIsNotAUserIdWithoutCallingSupabase() {
		SupabaseAdminClient client = client();
		assertThatThrownBy(() -> client.deleteUser("../../admin/users")).isInstanceOf(AccountDeletionException.class);
		server.verify(); // no requests were made
	}

	@Test
	void saysNotSetUpWhenThereIsNoSecretKey() {
		SupabaseAdminClient client = new SupabaseAdminClient(builder, "https://proj.supabase.co", "");
		assertThatThrownBy(() -> client.deleteUser(USER))
				.isInstanceOfSatisfying(AccountDeletionException.class, e -> assertThat(e.isNotSetUp()).isTrue());
		server.verify();
	}
}
