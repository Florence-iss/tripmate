package com.tripmate.tripmate_backend.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.service.PlanService;

import jakarta.validation.Valid;

@RestController
public class PlanController {

	private final PlanService planService;

	public PlanController(PlanService planService) {
		this.planService = planService;
	}

	@PostMapping("/plan")
	public TripPlan createPlan(@Valid @RequestBody PlanRequest request, @AuthenticationPrincipal Jwt user) {
		return planService.createPlan(request, user == null ? null : user.getSubject());
	}
}
