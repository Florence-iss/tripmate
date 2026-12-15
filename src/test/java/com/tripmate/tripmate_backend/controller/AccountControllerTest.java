package com.tripmate.tripmate_backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.service.AccountDeletionException;
import com.tripmate.tripmate_backend.service.AccountService;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.service.impl.AiUsageLimiter;
import com.tripmate.tripmate_backend.service.impl.UsageStats;

@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
class AccountControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AccountService accounts;

	@MockitoBean
	private UsageStats stats;

	@MockitoBean
	private AiUsageLimiter limiter;

	@Test
	void showsWhatTheLoggedInUserHasLeft() throws Exception {
		mockMvc.perform(get("/account/ai-allowance")).andExpect(status().isUnauthorized());
		when(limiter.allowance(Kind.PLAN, "user-1"))
				.thenReturn(new AiUsageLimiter.Allowance(5, 0, OffsetDateTime.parse("2026-12-15T13:30:00Z"), false));
		when(limiter.allowance(Kind.PACKING, "user-1")).thenReturn(new AiUsageLimiter.Allowance(10, 7, null, false));

		mockMvc.perform(get("/account/ai-allowance").with(jwt().jwt(j -> j.subject("user-1"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.plans.left").value(0))
				.andExpect(jsonPath("$.plans.availableAt").value("2026-12-15T13:30:00Z"))
				.andExpect(jsonPath("$.packingLists.left").value(7))
				.andExpect(jsonPath("$.packingLists.availableAt").doesNotExist());
	}

	@Test
	void wantingMorePlansIsCountedForTheLoggedInUser() throws Exception {
		mockMvc.perform(post("/account/more-plans")).andExpect(status().isUnauthorized());
		verify(stats, never()).addOncePerUser(any(), any());

		mockMvc.perform(post("/account/more-plans").with(jwt().jwt(j -> j.subject("user-1"))))
				.andExpect(status().isNoContent());
		verify(stats).addOncePerUser(UsageStats.MORE_PLANS_WANTED, "user-1");
	}

	@Test
	void needsALogin() throws Exception {
		mockMvc.perform(delete("/account")).andExpect(status().isUnauthorized());
		verify(accounts, never()).deleteAccount(any());
	}

	@Test
	void deletesTheLoggedInUsersAccount() throws Exception {
		mockMvc.perform(delete("/account").with(jwt().jwt(j -> j.subject("user-1"))))
				.andExpect(status().isNoContent());
		verify(accounts).deleteAccount("user-1");
	}

	@Test
	void saysNothingWasDeletedWhenSupabaseFails() throws Exception {
		doThrow(AccountDeletionException.failed("Supabase answered 500", null)).when(accounts).deleteAccount("user-1");

		mockMvc.perform(delete("/account").with(jwt().jwt(j -> j.subject("user-1"))))
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.error").value("Could not delete your account right now"))
				.andExpect(jsonPath("$.details[0]").value("Nothing was deleted. Please try again in a minute."));
	}

	@Test
	void saysNotAvailableWhenTheServerHasNoSecretKey() throws Exception {
		doThrow(AccountDeletionException.notSetUp()).when(accounts).deleteAccount("user-1");

		mockMvc.perform(delete("/account").with(jwt().jwt(j -> j.subject("user-1"))))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.error").value("Account deletion isn't available yet"));
	}
}
