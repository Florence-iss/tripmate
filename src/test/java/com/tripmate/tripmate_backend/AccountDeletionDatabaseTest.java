package com.tripmate.tripmate_backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import com.tripmate.tripmate_backend.model.AiUsageEntity;
import com.tripmate.tripmate_backend.model.TripPlanEntity;
import com.tripmate.tripmate_backend.repository.AiUsageRepository;
import com.tripmate.tripmate_backend.repository.TripPlanRepository;
import com.tripmate.tripmate_backend.service.AccountDeletionException;
import com.tripmate.tripmate_backend.service.AccountService;
import com.tripmate.tripmate_backend.service.impl.SupabaseAdminClient;

/** Against the real (local) database: deleting an account is all or nothing. Needs `docker compose up -d`. */
@SpringBootTest
class AccountDeletionDatabaseTest {

	private final String user = UUID.randomUUID().toString();
	private final String otherUser = UUID.randomUUID().toString();

	@Autowired
	private AccountService accounts;

	@Autowired
	private TripPlanRepository trips;

	@Autowired
	private AiUsageRepository aiUsage;

	@MockitoBean
	private SupabaseAdminClient supabase;

	@Autowired
	private TransactionTemplate tx;

	@AfterEach
	void cleanUp() {
		tx.executeWithoutResult(status -> {
			trips.deleteByUserId(user);
			trips.deleteByUserId(otherUser);
			aiUsage.deleteByUserId(user);
		});
	}

	private void saveTripFor(String userId) {
		trips.save(new TripPlanEntity(userId, "Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2),
				"{}", OffsetDateTime.now()));
	}

	@Test
	void deletesOnlyThisUsersTripsAndUsage() {
		saveTripFor(user);
		saveTripFor(user);
		saveTripFor(otherUser);
		aiUsage.save(new AiUsageEntity(AiUsageEntity.Kind.PLAN, user, OffsetDateTime.now()));

		accounts.deleteAccount(user);

		verify(supabase).deleteUser(user);
		assertThat(trips.countByUserId(user)).isZero();
		assertThat(aiUsage.countByKindAndUserIdAndUsedAtAfter(AiUsageEntity.Kind.PLAN, user, OffsetDateTime.now().minusDays(1))).isZero();
		assertThat(trips.countByUserId(otherUser)).isEqualTo(1);
	}

	@Test
	void keepsEverythingWhenSupabaseFails() {
		saveTripFor(user);
		aiUsage.save(new AiUsageEntity(AiUsageEntity.Kind.PLAN, user, OffsetDateTime.now()));
		doThrow(AccountDeletionException.failed("Supabase answered 500", null)).when(supabase).deleteUser(user);

		assertThatThrownBy(() -> accounts.deleteAccount(user)).isInstanceOf(AccountDeletionException.class);

		assertThat(trips.countByUserId(user)).isEqualTo(1);
		assertThat(aiUsage.countByKindAndUserIdAndUsedAtAfter(AiUsageEntity.Kind.PLAN, user, OffsetDateTime.now().minusDays(1))).isEqualTo(1);
	}
}
