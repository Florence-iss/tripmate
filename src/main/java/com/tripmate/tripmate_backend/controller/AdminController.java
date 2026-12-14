package com.tripmate.tripmate_backend.controller;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.controller.ApiErrorHandler.ApiError;
import com.tripmate.tripmate_backend.service.impl.AdminReport;

/**
 * The owner's admin page (read-only). Needs a login whose email is in ADMIN_EMAILS (comma-separated, kept in
 * Render's dashboard, never in code); everyone else gets 403. No ADMIN_EMAILS = nobody is an admin.
 */
@RestController
@RequestMapping("/admin")
public class AdminController {

	private final AdminReport report;
	private final Set<String> adminEmails;

	public AdminController(AdminReport report, @Value("${tripmate.admin.emails:}") String adminEmails) {
		this.report = report;
		this.adminEmails = Arrays.stream(adminEmails.split(","))
				.map(e -> e.trim().toLowerCase(Locale.ROOT))
				.filter(e -> !e.isEmpty())
				.collect(Collectors.toUnmodifiableSet());
	}

	/** 204 if this login is an admin (the app then shows the Admin link), else 403. */
	@GetMapping("/check")
	public ResponseEntity<?> check(@AuthenticationPrincipal Jwt user) {
		return isAdmin(user) ? ResponseEntity.noContent().build() : adminsOnly();
	}

	@GetMapping("/summary")
	public ResponseEntity<?> summary(@AuthenticationPrincipal Jwt user) {
		return isAdmin(user) ? ResponseEntity.ok(report.summary()) : adminsOnly();
	}

	/** Everyone who signed up and what they used (emails included: owner only). */
	@GetMapping("/users")
	public ResponseEntity<?> users(@AuthenticationPrincipal Jwt user) {
		return isAdmin(user) ? ResponseEntity.ok(report.userList()) : adminsOnly();
	}

	/** Day-by-day use over the last 7 to 90 days. */
	@GetMapping("/report")
	public ResponseEntity<?> report(@AuthenticationPrincipal Jwt user, @RequestParam(defaultValue = "30") int days) {
		return isAdmin(user) ? ResponseEntity.ok(report.trends(days)) : adminsOnly();
	}

	private boolean isAdmin(Jwt user) {
		String email = user == null ? null : user.getClaimAsString("email");
		return email != null && adminEmails.contains(email.trim().toLowerCase(Locale.ROOT));
	}

	private static ResponseEntity<ApiError> adminsOnly() {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ApiError("Admins only", List.of()));
	}
}
