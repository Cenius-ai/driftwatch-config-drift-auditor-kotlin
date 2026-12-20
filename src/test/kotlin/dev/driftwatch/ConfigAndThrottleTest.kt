package dev.driftwatch

import dev.driftwatch.auth.AttemptLimiter
import dev.driftwatch.auth.LoginOutcome
import dev.driftwatch.auth.PasswordHasher
import dev.driftwatch.config.AppConfigLoader
import dev.driftwatch.config.ConfigException
import java.nio.file.Files
import java.time.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Startup configuration contract: a bad SESSION_SECRET must stop the boot, never fall back. */
class ConfigTest {

    private fun env(vararg pairs: Pair<String, String>): Map<String, String> = mapOf(*pairs)

    @Test
    fun `a short session secret aborts startup`() {
        val dir = Files.createTempDirectory("driftwatch-config")
        val failure = assertFailsWith<ConfigException> {
            AppConfigLoader.fromEnvironment(env("SESSION_SECRET" to "too-short"), dir.toFile())
        }
        assertTrue(failure.message.orEmpty().contains("at least 32"), failure.message)
    }

    @Test
    fun `a placeholder session secret aborts startup`() {
        val dir = Files.createTempDirectory("driftwatch-config")
        val failure = assertFailsWith<ConfigException> {
            AppConfigLoader.fromEnvironment(env("SESSION_SECRET" to "changeme"), dir.toFile())
        }
        assertTrue(failure.message.orEmpty().contains("placeholder"), failure.message)
    }

    @Test
    fun `production refuses to start without a session secret`() {
        val dir = Files.createTempDirectory("driftwatch-config")
        val failure = assertFailsWith<ConfigException> {
            AppConfigLoader.fromEnvironment(env("APP_ENV" to "production"), dir.toFile())
        }
        assertTrue(failure.message.orEmpty().contains("required"), failure.message)
    }

    @Test
    fun `development generates and persists a key when none is configured`() {
        val dir = Files.createTempDirectory("driftwatch-config")
        val config = AppConfigLoader.fromEnvironment(env("APP_ENV" to "development"), dir.toFile())
        assertTrue(config.sessionSecret.size >= 32)
        assertEquals(dir.resolve("data"), config.dataDir, "DATA_DIR resolves under the project directory")
        assertTrue(
            Files.isRegularFile(dir.resolve("data").resolve("session.secret")),
            "the generated key must be persisted at data/session.secret",
        )

        val again = AppConfigLoader.fromEnvironment(env("APP_ENV" to "development"), dir.toFile())
        assertEquals(
            String(config.sessionSecret),
            String(again.sessionSecret),
            "the persisted key must be reused across restarts",
        )
    }

    @Test
    fun `a valid session secret is used verbatim and the session lasts twelve hours`() {
        val dir = Files.createTempDirectory("driftwatch-config")
        val secret = "***REDACTED-SECRET***"
        val config = AppConfigLoader.fromEnvironment(env("SESSION_SECRET" to secret), dir.toFile())
        assertEquals(secret, String(config.sessionSecret))
        assertEquals(12L * 3600L, config.sessionTtlSeconds)
        assertTrue(config.databaseUrl.contains("AUTO_SERVER=TRUE"), config.databaseUrl)
        assertEquals(5, config.loginRateLimit)
        assertEquals(300L, config.loginRateWindowSeconds)
    }
}

/** Login throttling: five failures per five minutes, enforced per address AND per identifier. */
class LoginThrottleTest {

    private val clock = Clock.systemUTC()

    @Test
    fun `five failures trip the per-address window`() {
        val services = testServices()
        repeat(5) {
            assertIs<LoginOutcome.Rejected>(
                services.auth.login(TEST_DEMO_EMAIL, "wrong-$it", "203.0.113.7"),
            )
        }
        assertIs<LoginOutcome.Throttled>(services.auth.login(TEST_DEMO_EMAIL, "wrong", "203.0.113.7"))
    }

    @Test
    fun `five failures trip the per-identifier window from different addresses`() {
        val services = testServices()
        repeat(5) {
            assertIs<LoginOutcome.Rejected>(
                services.auth.login(TEST_DEMO_EMAIL, "wrong-$it", "203.0.113.$it"),
            )
        }
        // A fresh address is still blocked because the account itself hit its window.
        assertIs<LoginOutcome.Throttled>(services.auth.login(TEST_DEMO_EMAIL, "wrong", "198.51.100.9"))
    }

    @Test
    fun `a successful sign-in clears both windows`() {
        val services = testServices()
        repeat(4) {
            assertIs<LoginOutcome.Rejected>(services.auth.login(TEST_DEMO_EMAIL, "wrong-$it", "203.0.113.7"))
        }
        assertIs<LoginOutcome.Success>(services.auth.login(TEST_DEMO_EMAIL, TEST_DEMO_PASSWORD, "203.0.113.7"))
        assertIs<LoginOutcome.Success>(services.auth.login(TEST_DEMO_EMAIL, TEST_DEMO_PASSWORD, "203.0.113.7"))
    }

    @Test
    fun `the limiter window expires`() {
        var now = 1_000_000L
        val clock = object : Clock() {
            override fun getZone() = java.time.ZoneOffset.UTC
            override fun withZone(zone: java.time.ZoneId) = this
            override fun instant() = java.time.Instant.ofEpochSecond(now)
        }
        val limiter = AttemptLimiter(limit = 5, windowSeconds = 300, clock = clock)
        repeat(5) { assertTrue(limiter.allow("ip:test")) }
        assertTrue(!limiter.allow("ip:test"), "the sixth attempt inside the window must be denied")
        now += 301
        assertTrue(limiter.allow("ip:test"), "the window must reset")
    }

    @Suppress("unused")
    private fun hasherReference() = PasswordHasher(4)
}
