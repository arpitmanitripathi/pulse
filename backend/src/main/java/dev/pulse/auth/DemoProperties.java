package dev.pulse.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings under "pulse.demo". {@code email} names an existing account that visitors can open read-only with
 * "Try the demo", without a password. Empty (the default) turns the demo off.
 */
@ConfigurationProperties("pulse.demo")
public record DemoProperties(String email) {

	public boolean enabled() {
		return email != null && !email.isBlank();
	}

}
