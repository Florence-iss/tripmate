package com.tripmate.tripmate_backend.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;


import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;


class OpenMeteoClientTest {

	private final RestClient.Builder builder = RestClient.builder();
	private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
	private final OpenMeteoClient client = new OpenMeteoClient(builder, "https://geo.example");

	@Test
	void prefersCityInRequestedCountry() {
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://geo.example/v1/search")))
				.andExpect(queryParam("name", "Kyoto"))
				.andRespond(withSuccess("""
						{"results": [
						  {"name": "Kyoto", "country": "Tanzania", "latitude": -2.05, "longitude": 31.68},
						  {"name": "Kyoto", "country": "Japan", "latitude": 35.02, "longitude": 135.75}]}""",
						MediaType.APPLICATION_JSON));

		assertThat(client.findCity("Kyoto", "japan")).hasValueSatisfying(p -> assertThat(p.latitude()).isEqualTo(35.02));
	}
}
