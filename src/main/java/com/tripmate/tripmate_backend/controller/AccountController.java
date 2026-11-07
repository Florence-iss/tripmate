package com.tripmate.tripmate_backend.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.service.AccountService;

/** The logged-in user's account. Apple requires apps with sign-up to let users delete their account in the app. */
@RestController
@RequestMapping("/account")
public class AccountController {

	private final AccountService accounts;

	public AccountController(AccountService accounts) {
		this.accounts = accounts;
	}

	/** Deletes the account, its saved trips and its login. 204 when done. */
	@DeleteMapping
	public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt user) {
		accounts.deleteAccount(user.getSubject());
		return ResponseEntity.noContent().build();
	}
}
