package com.tripmate.tripmate_backend.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.service.impl.StopEditor;

/**
 * The traveller adds their own stops to a plan's day, or removes any stop (login required). The app sends
 * the whole plan and gets the changed plan back, with that day's cost worked out again; saving stays separate.
 */
@RestController
@RequestMapping("/plan/stops")
public class StopController {

	public record AddStop(TripPlan plan, int dayNumber, String name) {
	}

	public record RemoveStop(TripPlan plan, int dayNumber, int order) {
	}

	private final StopEditor editor;

	public StopController(StopEditor editor) {
		this.editor = editor;
	}

	@PostMapping
	public TripPlan add(@RequestBody AddStop request) {
		return editor.addStop(request.plan(), request.dayNumber(), request.name());
	}

	@PostMapping("/remove")
	public TripPlan remove(@RequestBody RemoveStop request) {
		return editor.removeStop(request.plan(), request.dayNumber(), request.order());
	}
}
