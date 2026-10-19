package com.tripmate.tripmate_backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns bad requests into a clear 400 response the phone app can show. */
@RestControllerAdvice
public class ApiErrorHandler {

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

	@ExceptionHandler(HttpMessageNotReadableException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public ApiError handleUnreadable(HttpMessageNotReadableException ex) {
		return new ApiError("Request body could not be read",
				List.of("Check the JSON format and write dates as YYYY-MM-DD"));
	}
}
