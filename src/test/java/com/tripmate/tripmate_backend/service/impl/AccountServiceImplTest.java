package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.tripmate.tripmate_backend.repository.AiUsageRepository;
import com.tripmate.tripmate_backend.repository.TripPlanRepository;
import com.tripmate.tripmate_backend.service.AccountDeletionException;

class AccountServiceImplTest {

	private final TripPlanRepository trips = mock(TripPlanRepository.class);
	private final AiUsageRepository aiUsage = mock(AiUsageRepository.class);
	private final SupabaseAdminClient supabase = mock(SupabaseAdminClient.class);
	private final AccountServiceImpl service = new AccountServiceImpl(trips, aiUsage, supabase);

	@Test
	void deletesTheUsersDataThenTheirLogin() {
		service.deleteAccount("user-1");

		// The login goes last, so a Supabase failure can still roll back the database deletes
		InOrder order = inOrder(trips, aiUsage, supabase);
		order.verify(trips).deleteByUserId("user-1");
		order.verify(aiUsage).deleteByUserId("user-1");
		order.verify(supabase).deleteUser("user-1");
	}

	@Test
	void passesOnASupabaseFailureSoTheTransactionRollsBack() {
		doThrow(AccountDeletionException.failed("Supabase answered 500", null)).when(supabase).deleteUser("user-1");

		assertThatThrownBy(() -> service.deleteAccount("user-1")).isInstanceOf(AccountDeletionException.class);
	}
}
