package com.tripmate.tripmate_backend.controller;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.tripmate.tripmate_backend.service.AccountDeletionException;
import com.tripmate.tripmate_backend.service.InvalidTripException;
import com.tripmate.tripmate_backend.service.PlanGenerationException;
import com.tripmate.tripmate_backend.service.StopEditException;

/** Turns bad requests into a clear 400 response the phone app can show. */
@RestControllerAdvice
public class ApiErrorHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

	public record ApiError(String error, List<String> details) {
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public ApiError handleValidation(MethodArgumentNotValidException ex) {
		List<String> details = ex.getBindingResult().getAllErrors().stream()
				.map(error -> error.getDefaultMessage())
				.sorted()
				.toList();
		return new ApiError("Invalid trip request", details);
	}

	@ExceptionHandler(PlanGenerationException.class)
	@ResponseStatus(HttpStatus.BAD_GATEWAY)
	public ApiError handlePlanGeneration(PlanGenerationException ex) {
		log.warn("Plan generation failed", ex);
		return new ApiError("Could not create a plan right now", List.of("Please try again in a minute"));
	}

	@ExceptionHandler(InvalidTripException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public ApiError handleInvalidTrip(InvalidTripException ex) {
		return new ApiError("Could not save this trip", List.of(ex.getMessage()));
	}

	@ExceptionHandler(StopEditException.class)
	public ResponseEntity<ApiError> handleStopEdit(StopEditException ex) {
		HttpStatus status = ex.isUnavailable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_REQUEST;
		return ResponseEntity.status(status).body(new ApiError(ex.getMessage(), List.of()));
	}

	@ExceptionHandler(AccountDeletionException.class)
	public ResponseEntity<ApiError> handleAccountDeletion(AccountDeletionException ex) {
		log.warn("Account deletion failed: {}", ex.getMessage(), ex.getCause());
		if (ex.isNotSetUp()) {
			return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiError(
					"Account deletion isn't available yet", List.of("Please try again later")));
		}
		return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(new ApiError(
				"Could not delete your account right now",
				List.of("Nothing was deleted. Please try again in a minute.")));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public ApiError handleUnreadable(HttpMessageNotReadableException ex) {
		return new ApiError("Request body could not be read",
				List.of("Check the JSON format and write dates as YYYY-MM-DD"));
	}
}
