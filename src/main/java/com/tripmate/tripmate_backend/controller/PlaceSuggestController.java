package com.tripmate.tripmate_backend.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.model.PlaceSuggestion;
import com.tripmate.tripmate_backend.service.impl.PlaceSuggester;

/**
 * Hotel, area and place hints for the "Staying at" box, e.g. GET /places/suggest?q=hilton&city=Kuala Lumpur&country=Malaysia.
 * Open to everyone, no login; capped per day (see {@link PlaceSuggester}).
 */
@RestController
public class PlaceSuggestController {

	private final PlaceSuggester suggester;

	public PlaceSuggestController(PlaceSuggester suggester) {
		this.suggester = suggester;
	}

	@GetMapping("/places/suggest")
	public List<PlaceSuggestion> suggest(@RequestParam(name = "q", defaultValue = "") String typed,
			@RequestParam(name = "city", defaultValue = "") String city,
			@RequestParam(name = "country", defaultValue = "") String country) {
		return suggester.suggest(typed, city, country);
	}
}
