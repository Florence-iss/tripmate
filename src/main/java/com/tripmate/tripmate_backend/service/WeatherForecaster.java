package com.tripmate.tripmate_backend.service;

import java.time.LocalDate;
import java.util.Map;

import com.tripmate.tripmate_backend.model.TripPlan.Weather;

/** Daily weather forecast for a city, keyed by local date. Empty if the city or forecast is unavailable. */
public interface WeatherForecaster {

	/** How many days ahead (counting today) forecasts usually reach. */
	int forecastDays();

	Map<LocalDate, Weather> dailyForecast(String city, String country);
}
