package com.tripmate.tripmate_backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Checks the login-ticket rules with tickets signed by a test secret (no real Supabase). */
class SecurityConfigTest {

	private static final String URL = "https://test-project.supabase.co";
	private static final String SECRET = "test-secret-test-secret-test-secret-123456"; // 32+ bytes for HS256
	private final JwtDecoder decoder = SecurityConfig.supabaseDecoder(URL, SECRET);

	private static String ticket(String issuer, String audience, Instant expires, String secret) throws Exception {
		SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
				.subject("user-1").issuer(issuer).audience(audience)
				.issueTime(Date.from(Instant.now().minusSeconds(60))).expirationTime(Date.from(expires)).build());
		jwt.sign(new MACSigner(secret.getBytes()));
		return jwt.serialize();
	}

	@Test
	void acceptsAValidSupabaseTicket() throws Exception {
		String good = ticket(URL + "/auth/v1", "authenticated", Instant.now().plusSeconds(3600), SECRET);

		assertThat(decoder.decode(good).getSubject()).isEqualTo("user-1");
	}

	@Test
	void rejectsOtherProjectsWrongAudienceExpiredAndForged() throws Exception {
		Instant later = Instant.now().plusSeconds(3600);
		assertThatThrownBy(() -> decoder.decode(ticket("https://other.supabase.co/auth/v1", "authenticated", later, SECRET)))
				.isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> decoder.decode(ticket(URL + "/auth/v1", "anon", later, SECRET)))
				.isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> decoder.decode(ticket(URL + "/auth/v1", "authenticated",
				Instant.now().minusSeconds(3600), SECRET))).isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> decoder.decode(ticket(URL + "/auth/v1", "authenticated", later,
				"someone-elses-secret-someone-elses-secret"))).isInstanceOf(JwtException.class);
	}

	@Test
	void withoutSupabaseUrlEveryTicketIsRejected() {
		JwtDecoder off = new SecurityConfig().jwtDecoder("", "");

		assertThatThrownBy(() -> off.decode("anything")).isInstanceOf(JwtException.class);
	}
}
