package dev.pulse.security;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.function.Supplier;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import dev.pulse.auth.AuthProperties;
import dev.pulse.auth.JwtService;

/**
 * Who may call what.
 * <ul>
 * <li>Public: register, login, refresh, logout, password reset, health, API docs, public status pages.</li>
 * <li>Everything else needs "Authorization: Bearer &lt;access token&gt;".</li>
 * <li>A read-only demo session may only read (GET, HEAD, OPTIONS); anything else is 403.</li>
 * </ul>
 * Stateless: no server-side session, no session cookie. CSRF protection is off
 * because the API authenticates with a header the browser never adds by itself;
 * the one cookie (refresh token) is SameSite=Strict and scoped to /api/auth.
 */
@Configuration
public class SecurityConfig {

	/** What a read-only demo session may do. */
	private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationEntryPoint problemEntryPoint)
			throws Exception {
		http
			.csrf(csrf -> csrf.disable())
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth
				.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/refresh",
						"/api/auth/logout", "/api/auth/forgot-password", "/api/auth/reset-password", "/api/auth/demo")
					.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/public/**").permitAll()
				.requestMatchers("/actuator/health", "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**")
					.permitAll()
				.requestMatchers("/error").permitAll()
				.anyRequest().access(SecurityConfig::authenticatedAndWritable))
			.oauth2ResourceServer(oauth -> oauth
				.jwt(jwt -> { })
				.authenticationEntryPoint(problemEntryPoint)
				.accessDeniedHandler(readOnlyDenied()))
			.exceptionHandling(e -> e
				.authenticationEntryPoint(problemEntryPoint)
				.accessDeniedHandler(readOnlyDenied()));
		return http.build();
	}

	/** Logged in, and either the request only reads or the session is not a read-only demo. */
	private static AuthorizationDecision authenticatedAndWritable(Supplier<? extends Authentication> authentication,
			RequestAuthorizationContext context) {
		Authentication auth = authentication.get();
		if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
			return new AuthorizationDecision(false);
		}
		boolean readOnly = auth instanceof JwtAuthenticationToken token && JwtService.isReadOnly(token.getToken());
		return new AuthorizationDecision(!readOnly || SAFE_METHODS.contains(context.getRequest().getMethod()));
	}

	/**
	 * 403 for a change attempted in a read-only demo session. Anonymous requests never get here: Spring Security
	 * sends them to the 401 entry point instead.
	 */
	private static AccessDeniedHandler readOnlyDenied() {
		return (request, response, ex) -> {
			response.setStatus(403);
			response.setContentType("application/problem+json");
			response.getWriter().write("""
					{"type":"about:blank","title":"Forbidden","status":403,\
					"detail":"This is a read-only demo, so changes are turned off. Create a free account to add your own monitors."}""");
		};
	}

	/** 401 responses use the same problem+json shape as every other error. */
	@Bean
	AuthenticationEntryPoint problemEntryPoint() {
		return (request, response, ex) -> {
			response.setStatus(401);
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
			response.setContentType("application/problem+json");
			response.getWriter().write("""
					{"type":"about:blank","title":"Unauthorized","status":401,\
					"detail":"Log in to continue. The access token is missing, invalid or expired."}""");
		};
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	SecretKey jwtSigningKey(AuthProperties properties) {
		return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
	}

	/** Checks signature, expiry (60 s clock-skew allowance) and issuer on every request. */
	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSigningKey) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey)
				.macAlgorithm(MacAlgorithm.HS256)
				.build();
		decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(JwtService.ISSUER));
		return decoder;
	}

}
