package com.tripmate.tripmate_backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.service.AccountService;
import com.tripmate.tripmate_backend.model.AiUsageEntity.Kind;
import com.tripmate.tripmate_backend.service.impl.AiUsageLimiter;
import com.tripmate.tripmate_backend.service.impl.AiUsageLimiter.Allowance;
import com.tripmate.tripmate_backend.service.impl.UsageStats;

/** The logged-in user's account. Apple requires apps with sign-up to let users delete their account in the app. */
@RestController
@RequestMapping("/account")
public class AccountController {

	private final AccountService accounts;
	private final UsageStats stats;
	private final AiUsageLimiter limiter;

	public AccountController(AccountService accounts, UsageStats stats, AiUsageLimiter limiter) {
		this.accounts = accounts;
		this.stats = stats;
		this.limiter = limiter;
	}

	public record AiAllowance(Allowance plans, Allowance packingLists) {
	}

	/** How many AI plans and new AI packing lists this user has left, and when the next frees up if none. */
	@GetMapping("/ai-allowance")
	public AiAllowance aiAllowance(@AuthenticationPrincipal Jwt user) {
		return new AiAllowance(limiter.allowance(Kind.PLAN, user.getSubject()),
				limiter.allowance(Kind.PACKING, user.getSubject()));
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
