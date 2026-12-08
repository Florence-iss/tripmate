package com.tripmate.tripmate_backend.service;

import java.time.Month;

import com.tripmate.tripmate_backend.model.AiPackingDraft;

/** Asks an AI model which things a traveller must pack for a city in a given month. Clean up before use. */
public interface PackingAi {

	AiPackingDraft draftPackingList(String city, String country, Month month);
}
