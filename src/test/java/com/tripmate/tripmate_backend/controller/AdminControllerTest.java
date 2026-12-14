package com.tripmate.tripmate_backend.controller;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.tripmate.tripmate_backend.config.SecurityConfig;
import com.tripmate.tripmate_backend.model.AdminSummary;
import com.tripmate.tripmate_backend.service.impl.AdminReport;

@WebMvcTest(AdminController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "tripmate.admin.emails= owner@example.com , second@example.com")
class AdminControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AdminReport report;

	private static RequestPostProcessor loginAs(String email) {
		return jwt().jwt(j -> j.claim("email", email));
	}

	@Test
	void needsALogin() throws Exception {
		mockMvc.perform(get("/admin/summary")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/admin/check")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/admin/users")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/admin/report")).andExpect(status().isUnauthorized());
	}

	@Test
	void otherLoginsAreTurnedAway() throws Exception {
		mockMvc.perform(get("/admin/summary").with(loginAs("someone@example.com")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error").value("Admins only"));
		mockMvc.perform(get("/admin/check").with(loginAs("someone@example.com"))).andExpect(status().isForbidden());
		mockMvc.perform(get("/admin/check").with(jwt())).andExpect(status().isForbidden()); // no email at all
		mockMvc.perform(get("/admin/users").with(loginAs("someone@example.com"))).andExpect(status().isForbidden());
		mockMvc.perform(get("/admin/report").with(loginAs("someone@example.com"))).andExpect(status().isForbidden());
		verify(report, never()).summary();
		verify(report, never()).userList();
		verify(report, never()).trends(org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void theOwnerSeesTheSummary() throws Exception {
		when(report.summary()).thenReturn(new AdminSummary(OffsetDateTime.parse("2026-12-14T10:00:00Z"), null,
				new AdminSummary.Users(3, 1, 2, 2, 1, 1, null), List.of(), null, List.of(), List.of()));

		mockMvc.perform(get("/admin/check").with(loginAs("Owner@Example.com"))).andExpect(status().isNoContent());
		mockMvc.perform(get("/admin/summary").with(loginAs("second@example.com")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.users.total").value(3));
	}

	@Test
	void theOwnerSeesPeopleAndTheReport() throws Exception {
		when(report.userList()).thenReturn(new com.tripmate.tripmate_backend.model.AdminUsers(List.of(), 15, null));
		when(report.trends(90)).thenReturn(new com.tripmate.tripmate_backend.model.AdminTrends(90, null, null,
				List.of(), null, List.of(), List.of(), null));

		mockMvc.perform(get("/admin/users").with(loginAs("owner@example.com")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.planLimitPerUser").value(15));
		mockMvc.perform(get("/admin/report").param("days", "90").with(loginAs("owner@example.com")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.days").value(90));
	}
}
