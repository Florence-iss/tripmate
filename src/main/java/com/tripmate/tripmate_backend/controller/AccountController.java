package com.tripmate.tripmate_backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.service.AccountService;
import com.tripmate.tripmate_backend.service.impl.UsageStats;

/** The logged-in user's account. Apple requires apps with sign-up to let users delete their account in the app. */
@RestController
@RequestMapping("/account")
public class AccountController {

	private final AccountService accounts;
	private final UsageStats stats;

	public AccountController(AccountService accounts, UsageStats stats) {
		this.accounts = accounts;
		this.stats = stats;
	}

	/**
	 * "I'd like more AI plans", tapped at the daily limit. Only counted (once per person per day) for the admin page,
	 * to see whether a paid plan is wanted; nothing about the person is kept. 204.
	 */
	@PostMapping("/more-plans")
	public ResponseEntity<Void> wantsMorePlans(@AuthenticationPrincipal Jwt user) {
		stats.addOncePerUser(UsageStats.MORE_PLANS_WANTED, user.getSubject());
		return ResponseEntity.noContent().build();
	}

	/** Deletes the account, its saved trips and its login. 204 when done. */
	@DeleteMapping
	public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt user) {
		accounts.deleteAccount(user.getSubject());
		return ResponseEntity.noContent().build();
	}
}
