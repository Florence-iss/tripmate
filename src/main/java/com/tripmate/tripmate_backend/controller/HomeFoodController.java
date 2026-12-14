package com.tripmate.tripmate_backend.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.controller.ApiErrorHandler.ApiError;
import com.tripmate.tripmate_backend.service.impl.HomeFoodFinder;

/**
 * Restaurants serving the traveller's home food in the trip's city, e.g.
 * GET /food/home?cuisine=Myanmar&city=Kuala Lumpur&country=Malaysia. Open to everyone, no login; capped per day
 * and shared through a cache (see {@link HomeFoodFinder}).
 */
@RestController
public class HomeFoodController {

	private final HomeFoodFinder finder;

	public HomeFoodController(HomeFoodFinder finder) {
		this.finder = finder;
	}

	@GetMapping("/food/home")
	public ResponseEntity<?> find(@RequestParam(defaultValue = "") String cuisine,
			@RequestParam(defaultValue = "") String city, @RequestParam(defaultValue = "") String country) {
		String food = HomeFoodFinder.tidyCuisine(cuisine);
		if (food == null || city.isBlank() || city.length() > 100 || country.isBlank() || country.length() > 100) {
			return ResponseEntity.badRequest().body(new ApiError("Invalid food search",
					List.of("Give a home food (2–30 letters, e.g. Myanmar), a city and a country")));
		}
		return ResponseEntity.ok(finder.find(food, city, country));
	}
}
