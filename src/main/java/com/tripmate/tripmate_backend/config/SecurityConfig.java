package com.tripmate.tripmate_backend.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Planning (POST /plan) is open to everyone; saved trips (/trips), the account (/account), your own stops
 * (/plan/stops) and the admin page (/admin, which also checks ADMIN_EMAILS) need a Supabase login ticket (JWT).
 * Tickets are checked with Supabase's public keys, must come from our project (issuer) and be for a
 * signed-in user (audience "authenticated"). No sessions or cookies: every request carries its ticket.
 */
@Configuration
public class SecurityConfig {

	private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

	@Bean
	SecurityFilterChain api(HttpSecurity http) throws Exception {
		AuthenticationEntryPoint loginNeeded = (request, response, e) -> {
			response.setStatus(401);
			response.setContentType(MediaType.APPLICATION_JSON_VALUE);
			response.getWriter().write("{\"error\":\"Please log in\",\"details\":[\"Your login is missing or has"
					+ " expired. Log in again to see your saved trips.\"]}");
		};
		http.csrf(csrf -> csrf.disable()) // no cookies, so no cross-site request forgery risk
				.cors(Customizer.withDefaults()) // lets the web app (another site) call the API; see corsConfigurationSource
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/trips", "/trips/**", "/account", "/account/**", "/plan/stops", "/plan/stops/**", "/admin/**")
								.authenticated()
						.anyRequest().permitAll())
				.oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()).authenticationEntryPoint(loginNeeded))
				.exceptionHandling(ex -> ex.authenticationEntryPoint(loginNeeded));
		return http.build();
	}

	/**
	 * Browsers only let the TripMate website call this API if it says so (CORS). Phone apps don't need this.
	 * Origins can use * patterns, e.g. https://tripmate-app--*.expo.app for EAS Hosting preview links.
	 */
	@Bean
	CorsConfigurationSource corsConfigurationSource(@Value("${tripmate.web.allowed-origins}") List<String> allowedOrigins) {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOriginPatterns(allowedOrigins.stream().map(String::trim).filter(s -> !s.isEmpty()).toList());
		cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE")); // PUT: saving changes to a saved trip
		cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
		cors.setAllowCredentials(false); // login tickets travel in the Authorization header, not cookies
		cors.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", cors);
		return source;
	}

	@Bean
	JwtDecoder jwtDecoder(@Value("${tripmate.auth.supabase-url:}") String supabaseUrl,
			@Value("${tripmate.auth.jwt-secret:}") String jwtSecret) {
		if (supabaseUrl.isBlank()) {
			log.warn("SUPABASE_URL is not set: login is off and /trips will answer 401");
			return token -> {
				throw new JwtException("Login is not set up on this server");
			};
		}
		return supabaseDecoder(supabaseUrl, jwtSecret);
	}

	/** Checks Supabase login tickets for the project at supabaseUrl (e.g. https://abcd.supabase.co). */
	public static NimbusJwtDecoder supabaseDecoder(String supabaseUrl, String jwtSecret) {
		String issuer = supabaseUrl.replaceAll("/+$", "") + "/auth/v1";
		NimbusJwtDecoder decoder = jwtSecret.isBlank()
				? NimbusJwtDecoder.withJwkSetUri(issuer + "/.well-known/jwks.json")
						.jwsAlgorithms(algs -> {
							algs.add(SignatureAlgorithm.ES256);
							algs.add(SignatureAlgorithm.RS256);
						})
						.build()
				: NimbusJwtDecoder.withSecretKey(
						new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256")).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
				JwtValidators.createDefaultWithIssuer(issuer),
				new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains("authenticated"))));
		return decoder;
	}
}
