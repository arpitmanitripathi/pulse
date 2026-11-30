package dev.pulse.auth;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Tells the login page whether to offer "Try the demo". */
@RestController
@Tag(name = "Auth")
public class DemoController {

	private final AuthService authService;

	public DemoController(AuthService authService) {
		this.authService = authService;
	}

	@GetMapping("/api/public/demo")
	@Operation(summary = "Whether a read-only demo is available")
	public DemoResponse demo() {
		return new DemoResponse(authService.demoAvailable());
	}

	public record DemoResponse(boolean available) {
	}

}
