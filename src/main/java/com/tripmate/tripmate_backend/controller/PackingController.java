package com.tripmate.tripmate_backend.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.model.PackingList;
import com.tripmate.tripmate_backend.model.PackingRequest;
import com.tripmate.tripmate_backend.service.PackingService;

import jakarta.validation.Valid;

/** POST /packing: things to pack for a city and dates. Open to everyone; new AI lists need a login. */
@RestController
public class PackingController {

	private final PackingService packing;

	public PackingController(PackingService packing) {
		this.packing = packing;
	}

	@PostMapping("/packing")
	public PackingList packingList(@Valid @RequestBody PackingRequest request, @AuthenticationPrincipal Jwt user) {
		return packing.packingList(request, user == null ? null : user.getSubject());
	}
}
