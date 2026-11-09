package com.tripmate.tripmate_backend.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.model.CitySuggestion;
import com.tripmate.tripmate_backend.service.impl.CitySuggester;

/** City suggestions for the City box, e.g. GET /cities?q=chiang ma. Open to everyone, no login. */
@RestController
public class CityController {

	private final CitySuggester suggester;

	public CityController(CitySuggester suggester) {
		this.suggester = suggester;
	}

	@GetMapping("/cities")
	public List<CitySuggestion> suggest(@RequestParam(name = "q", defaultValue = "") String typed) {
		return suggester.suggest(typed);
	}
}
