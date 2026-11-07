package com.tripmate.tripmate_backend.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tripmate.tripmate_backend.repository.AiUsageRepository;
import com.tripmate.tripmate_backend.repository.TripPlanRepository;
import com.tripmate.tripmate_backend.service.AccountService;

/**
 * Deletes the user's rows first, then their Supabase login, all in one database transaction:
 * if Supabase fails, the rows are put back (rolled back), so an account is never half deleted.
 */
@Service
public class AccountServiceImpl implements AccountService {

	private static final Logger log = LoggerFactory.getLogger(AccountServiceImpl.class);

	private final TripPlanRepository trips;
	private final AiUsageRepository aiUsage;
	private final SupabaseAdminClient supabase;

	public AccountServiceImpl(TripPlanRepository trips, AiUsageRepository aiUsage, SupabaseAdminClient supabase) {
		this.trips = trips;
		this.aiUsage = aiUsage;
		this.supabase = supabase;
	}

	@Override
	@Transactional
	public void deleteAccount(String userId) {
		long tripCount = trips.deleteByUserId(userId);
		aiUsage.deleteByUserId(userId);
		supabase.deleteUser(userId);
		log.info("Deleted an account and its {} saved trips", tripCount);
	}
}
