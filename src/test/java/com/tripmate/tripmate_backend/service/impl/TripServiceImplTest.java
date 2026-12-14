package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.tripmate.tripmate_backend.model.PlanRequest;
import com.tripmate.tripmate_backend.model.SavedTrip;
import com.tripmate.tripmate_backend.model.TripPlan;
import com.tripmate.tripmate_backend.model.TripPlanEntity;
import com.tripmate.tripmate_backend.repository.TripPlanRepository;
import com.tripmate.tripmate_backend.service.InvalidTripException;

import tools.jackson.databind.json.JsonMapper;

class TripServiceImplTest {

	private final TripPlanRepository repo = mock(TripPlanRepository.class);
	private final TripServiceImpl service = new TripServiceImpl(repo, JsonMapper.builder().build(),
			Clock.fixed(Instant.parse("2026-10-23T10:00:00Z"), ZoneOffset.UTC));

	private static TripPlan samplePlan() {
		return TestDrafts.samplePlanBuilderAt("JPY", "0.009")
				.build(new PlanRequest("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2)));
	}

	@Test
	void savesTheWholePlanAsJsonAndReadsItBackUnchanged() {
		TripPlan plan = samplePlan();
		when(repo.save(any())).thenAnswer(call -> call.getArgument(0));

		SavedTrip.Summary summary = service.save("user-1", plan);

		ArgumentCaptor<TripPlanEntity> saved = ArgumentCaptor.forClass(TripPlanEntity.class);
		verify(repo).save(saved.capture());
		assertThat(saved.getValue().getUserId()).isEqualTo("user-1");
		assertThat(summary.city()).isEqualTo("Kyoto");
		assertThat(summary.days()).isEqualTo(2);
		assertThat(summary.savedAt()).isEqualTo("2026-10-23T10:00Z");

		when(repo.findByIdAndUserId(5L, "user-1")).thenReturn(Optional.of(saved.getValue()));
		assertThat(service.get("user-1", 5L)).hasValueSatisfying(full -> assertThat(full.plan()).isEqualTo(plan));
	}

	@Test
	void updatesOnlyTheUsersOwnTripAndKeepsWhenItWasSaved() {
		TripPlan plan = samplePlan();
		TripPlanEntity mine = new TripPlanEntity("user-1", "Japan", "Kyoto", plan.startDate(), plan.endDate(), "{}",
				java.time.OffsetDateTime.parse("2026-10-01T08:00:00Z"));
		when(repo.findByIdAndUserId(5L, "user-1")).thenReturn(Optional.of(mine));
		when(repo.findByIdAndUserId(5L, "user-2")).thenReturn(Optional.empty());
		when(repo.save(any())).thenAnswer(call -> call.getArgument(0));

		assertThat(service.update("user-1", 5L, plan)).hasValueSatisfying(s -> {
			assertThat(s.days()).isEqualTo(2);
			assertThat(s.savedAt()).isEqualTo("2026-10-01T08:00Z");
		});
		assertThat(service.get("user-1", 5L)).hasValueSatisfying(full -> assertThat(full.plan()).isEqualTo(plan));
		assertThat(service.update("user-2", 5L, plan)).isEmpty();
	}

	@Test
	void refusesEmptyPlansAndTooManyTrips() {
		TripPlan empty = new TripPlan("Japan", "Kyoto", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1), 1, null,
				null, null, "JPY", null, null, null, java.util.List.of());
		assertThatThrownBy(() -> service.save("user-1", empty)).isInstanceOf(InvalidTripException.class);

		when(repo.countByUserId("user-1")).thenReturn((long) TripServiceImpl.MAX_TRIPS_PER_USER);
		assertThatThrownBy(() -> service.save("user-1", samplePlan()))
				.isInstanceOf(InvalidTripException.class).hasMessageContaining("up to 100 trips");
		verify(repo, never()).save(any());
	}

	@Test
	void cannotSeeOrDeleteSomeoneElsesTrip() {
		when(repo.findByIdAndUserId(5L, "user-2")).thenReturn(Optional.empty());

		assertThat(service.get("user-2", 5L)).isEmpty();
		assertThat(service.delete("user-2", 5L)).isFalse();
		verify(repo, never()).delete(any());
	}
}
