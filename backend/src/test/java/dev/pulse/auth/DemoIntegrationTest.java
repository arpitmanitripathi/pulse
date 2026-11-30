package dev.pulse.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import dev.pulse.IntegrationTest;
import dev.pulse.support.TestUsers;
import dev.pulse.support.TestUsers.TestUser;
import jakarta.servlet.http.Cookie;

/** "Try the demo": a password-less, read-only session as the account named by pulse.demo.email (test config). */
@IntegrationTest
class DemoIntegrationTest {

	private static final String DEMO_EMAIL = "demo@example.com";
	private static final String READ_ONLY = "This is a read-only demo, so changes are turned off. "
			+ "Create a free account to add your own monitors.";

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	TestUsers testUsers;

	@BeforeEach
	void cleanState() {
		jdbc.execute("TRUNCATE users CASCADE");
		redis.execute((RedisCallback<Void>) connection -> {
			connection.serverCommands().flushAll();
			return null;
		});
	}

	@Test
	void withoutTheDemoAccountThereIsNoDemo() throws Exception {
		mvc.perform(get("/api/public/demo")).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
		mvc.perform(post("/api/auth/demo"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("The demo is not available right now."));
	}

	@Test
	void aDemoVisitorCanLookAtEverythingButChangeNothing() throws Exception {
		TestUser owner = testUsers.create(DEMO_EMAIL);
		UUID monitor = monitor(owner);
		mvc.perform(get("/api/public/demo")).andExpect(jsonPath("$.available").value(true));

		String demo = bearer(mvc.perform(post("/api/auth/demo")).andExpect(status().isOk()).andReturn());
		mvc.perform(get("/api/me").header("Authorization", demo))
			.andExpect(jsonPath("$.email").value(DEMO_EMAIL))
			.andExpect(jsonPath("$.readOnly").value(true));
		mvc.perform(get("/api/monitors").header("Authorization", demo))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].name").value("Demo API"));
		mvc.perform(get("/api/monitors/" + monitor + "/stats").header("Authorization", demo))
			.andExpect(status().isOk());

		mvc.perform(post("/api/monitors").header("Authorization", demo).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"name":"Mine","url":"https://example.com/","intervalSeconds":60}"""))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.detail").value(READ_ONLY));
		mvc.perform(patch("/api/monitors/" + monitor).header("Authorization", demo)
				.contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed\"}"))
			.andExpect(status().isForbidden());
		mvc.perform(post("/api/monitors/" + monitor + "/pause").header("Authorization", demo))
			.andExpect(status().isForbidden());
		mvc.perform(delete("/api/monitors/" + monitor).header("Authorization", demo))
			.andExpect(status().isForbidden());
		mvc.perform(post("/api/status-pages").header("Authorization", demo).contentType(MediaType.APPLICATION_JSON)
				.content("{\"title\":\"x\",\"slug\":\"xyz\",\"monitorIds\":[]}"))
			.andExpect(status().isForbidden());

		mvc.perform(get("/api/monitors/" + monitor).header("Authorization", owner.bearer()))
			.andExpect(jsonPath("$.name").value("Demo API"))
			.andExpect(jsonPath("$.active").value(true));
	}

	@Test
	void aRefreshedDemoSessionStaysReadOnly() throws Exception {
		testUsers.create(DEMO_EMAIL);
		String cookie = refreshCookie(mvc.perform(post("/api/auth/demo")).andReturn());

		MvcResult refreshed = mvc.perform(post("/api/auth/refresh").cookie(new Cookie("refresh_token", cookie)))
			.andExpect(status().isOk())
			.andReturn();
		String demo = bearer(refreshed);
		mvc.perform(get("/api/me").header("Authorization", demo)).andExpect(jsonPath("$.readOnly").value(true));
		mvc.perform(delete("/api/monitors/" + UUID.randomUUID()).header("Authorization", demo))
			.andExpect(status().isForbidden());

		mvc.perform(post("/api/auth/logout").cookie(new Cookie("refresh_token", refreshCookie(refreshed))))
			.andExpect(status().isNoContent());
	}

	@Test
	void theOwnerLoggingInWithThePasswordCanStillEditTheDemo() throws Exception {
		testUsers.create(DEMO_EMAIL);
		String owner = bearer(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + DEMO_EMAIL + "\",\"password\":\"test-password-123\"}")).andReturn());

		mvc.perform(get("/api/me").header("Authorization", owner)).andExpect(jsonPath("$.readOnly").value(false));
		mvc.perform(post("/api/status-pages").header("Authorization", owner).contentType(MediaType.APPLICATION_JSON)
				.content("{\"title\":\"Demo\",\"slug\":\"demo-page\",\"monitorIds\":[]}"))
			.andExpect(status().isCreated());
	}

	@Test
	void aDemoVisitorSeesTheOwnersAlertEmailMasked() throws Exception {
		TestUser owner = testUsers.create(DEMO_EMAIL);
		jdbc.update("INSERT INTO alert_channels (user_id, type, target, name) VALUES (?, 'EMAIL', ?, 'Me')", owner.id(),
				"arpit@example.com");
		String demo = bearer(mvc.perform(post("/api/auth/demo")).andReturn());

		mvc.perform(get("/api/alert-channels").header("Authorization", demo))
			.andExpect(jsonPath("$[0].target").value("a•••@example.com"));
		mvc.perform(get("/api/alert-channels").header("Authorization", owner.bearer()))
			.andExpect(jsonPath("$[0].target").value("arpit@example.com"));
	}

	// ---------- helpers ----------

	private UUID monitor(TestUser owner) {
		return jdbc.queryForObject("""
				INSERT INTO monitors (user_id, name, url, interval_s) VALUES (?, 'Demo API', 'https://example.com/', 60)
				RETURNING id""", UUID.class, owner.id());
	}

	private static String bearer(MvcResult result) throws Exception {
		return "Bearer " + JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
	}

	private static String refreshCookie(MvcResult result) {
		Cookie cookie = result.getResponse().getCookie("refresh_token");
		return cookie == null ? null : cookie.getValue();
	}

}
