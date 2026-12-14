package com.tripmate.tripmate_backend.service.impl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.tripmate.tripmate_backend.model.PriceList;
import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.TransportMode;
import com.tripmate.tripmate_backend.model.TripPlan.Budget;
import com.tripmate.tripmate_backend.model.TripPlan.Stay;
import com.tripmate.tripmate_backend.model.TripPlan.Stop;

/**
 * Works out the whole group's cost for one day from the stops, a local price list and the
 * traveller's choices. Distances come from the stops' map locations (Google Places). When the
 * hotel's location is known, the day runs hotel → stops → hotel.
 */
@Component
public class DailyCostCalculator {

	/** Straight-line distance × this ≈ distance by road. */
	static final double ROAD_FACTOR = 1.3;
	/** Shorter legs are walked. */
	static final double WALK_UNDER_KM = 1.0;
	/** Used when a stop has no map location (sample plan, or Google not set up). */
	static final double UNKNOWN_LEG_KM = 3.0;
	static final int PEOPLE_PER_CAR = 4;

	public Budget dayBudget(List<Stop> stops, PriceList prices, PlanRequest request, LocalMoney money) {
		return dayBudget(stops, prices, request, money, null);
	}

	public Budget dayBudget(List<Stop> stops, PriceList prices, PlanRequest request, LocalMoney money, Stay stay) {
		int travelers = request.travelersOrDefault();
		BigDecimal people = BigDecimal.valueOf(travelers);
		BigDecimal cars = BigDecimal.valueOf((travelers + PEOPLE_PER_CAR - 1) / PEOPLE_PER_CAR);

		BigDecimal entry = stops.stream().map(s -> s.entryFee().local()).reduce(BigDecimal.ZERO, BigDecimal::add)
				.multiply(people);
		BigDecimal food = prices.meals(request.styleOrDefault()).perDay().multiply(people);

		// The day's route as map points: hotel (if known), each stop, back to the hotel
		boolean fromHotel = stay != null && stay.hasLocation() && !stops.isEmpty();
		List<Double[]> route = new ArrayList<>();
		if (fromHotel) {
			route.add(new Double[] { stay.latitude(), stay.longitude() });
		}
		stops.forEach(s -> route.add(new Double[] { s.latitude(), s.longitude() }));
		if (fromHotel) {
			route.add(new Double[] { stay.latitude(), stay.longitude() });
		}

		int rides = 0;
		double totalKm = 0;
		BigDecimal taxiFares = BigDecimal.ZERO;
		boolean estimated = false;
		for (int i = 1; i < route.size(); i++) {
			Double km = roadKm(route.get(i - 1)[0], route.get(i - 1)[1], route.get(i)[0], route.get(i)[1]);
			if (km == null) {
				km = UNKNOWN_LEG_KM;
				estimated = true;
			}
			totalKm += km;
			if (km >= WALK_UNDER_KM) {
				rides++;
				taxiFares = taxiFares.add(prices.taxiBaseFare())
						.add(prices.taxiPerKm().multiply(BigDecimal.valueOf(km)));
			}
		}

		TransportMode mode = request.transportOrDefault();
		BigDecimal transport = switch (mode) {
			case TRANSIT -> prices.transitFarePerRide().multiply(BigDecimal.valueOf(rides)).multiply(people);
			case TAXI -> taxiFares.multiply(cars);
			case CAR_WITH_DRIVER -> prices.carWithDriverPerDay().multiply(cars);
			case SELF_DRIVE -> prices.selfDrivePerDay().add(prices.fuelPerKm().multiply(BigDecimal.valueOf(totalKm)))
					.multiply(cars);
		};

		String note = transportNote(mode, rides, route.size() - 1, totalKm, cars.intValue(), estimated)
				+ (fromHotel ? ", from and back to " + stay.name() : "");
		return new Budget(money.money(entry), money.money(food), money.money(transport),
				money.money(money.round(entry).add(money.round(food)).add(money.round(transport))), note);
	}

	/** Road distance between two stops in km, or null if either has no map location. */
	static Double legKm(Stop from, Stop to) {
		return roadKm(from.latitude(), from.longitude(), to.latitude(), to.longitude());
	}

	/** Road distance between two map points in km, or null if a point is unknown. */
	static Double roadKm(Double fromLat, Double fromLng, Double toLat, Double toLng) {
		if (fromLat == null || fromLng == null || toLat == null || toLng == null) {
			return null;
		}
		double lat1 = Math.toRadians(fromLat);
		double lat2 = Math.toRadians(toLat);
		double dLat = lat2 - lat1;
		double dLon = Math.toRadians(toLng - fromLng);
		double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
				+ Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
		double straightKm = 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
		return straightKm * ROAD_FACTOR;
	}

	private static String transportNote(TransportMode mode, int rides, int legs, double totalKm, int cars,
			boolean estimated) {
		String km = "about " + Math.round(totalKm) + " km" + (estimated ? " (estimated)" : "");
		int walks = Math.max(0, legs - rides);
		String walking = walks > 0 ? ", " + walks + " short walk" + (walks == 1 ? "" : "s") : "";
		String carText = cars == 1 ? "1 car" : cars + " cars";
		return switch (mode) {
			case TRANSIT -> rides + " public transport ride" + (rides == 1 ? "" : "s") + walking + ", " + km;
			case TAXI -> rides + " taxi ride" + (rides == 1 ? "" : "s") + walking + ", " + km
					+ (cars > 1 ? ", " + cars + " taxis" : "");
			case CAR_WITH_DRIVER -> "Car with driver for the day (" + carText + "), " + km;
			case SELF_DRIVE -> "Self-drive car for the day (" + carText + ") plus fuel, " + km;
		};
	}
}
