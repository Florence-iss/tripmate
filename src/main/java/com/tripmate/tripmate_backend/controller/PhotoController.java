package com.tripmate.tripmate_backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.service.impl.PlacePhotos;

/** GET /photos/{placeId}: a fresh photo link for a place in a plan, asked for only when the user taps it. */
@RestController
public class PhotoController {

	public record Photo(String photoUrl, String photoCredit) {
	}

	private final PlacePhotos photos;

	public PhotoController(PlacePhotos photos) {
		this.photos = photos;
	}

	@GetMapping("/photos/{placeId}")
	public ResponseEntity<?> photo(@PathVariable String placeId) {
		if (!placeId.matches("[A-Za-z0-9_-]{1,300}")) {
			return error(HttpStatus.BAD_REQUEST, "That isn't a place ID");
		}
		PlacePhotos.Result result = photos.photoFor(placeId);
		return switch (result.status()) {
			case FOUND -> ResponseEntity.ok(new Photo(result.photoUrl(), result.photoCredit()));
			case NO_PHOTO -> error(HttpStatus.NOT_FOUND, "No photo for this place");
			case DAILY_LIMIT -> error(HttpStatus.TOO_MANY_REQUESTS, "Photos are paused for today. Please try again tomorrow.");
		};
	}

	private static ResponseEntity<ApiErrorHandler.ApiError> error(HttpStatus status, String message) {
		return ResponseEntity.status(status).body(new ApiErrorHandler.ApiError(message, java.util.List.of()));
	}
}
