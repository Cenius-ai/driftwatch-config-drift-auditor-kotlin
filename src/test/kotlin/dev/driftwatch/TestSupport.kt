package dev.driftwatch

import dev.driftwatch.auth.PasswordHasher
import dev.driftwatch.config.AppConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.request
import io.ktor.client.statement.bodyAsText
import io.ktor.client.request.get
import io.ktor.http.ContentType
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.http.formUrlEncode
import java.net.URLEncoder
import java.nio.file.Files
import java.time.Clock
import java.util.UUID

const val TEST_DEMO_EMAIL = "cenius@cenius.ai"
const val TEST_DEMO_PASSWORD = "cenius"

/** A fresh in-memory H2 database per test, seeded through the real boot path. */
fun testConfig(rateLimit: Int = 5): AppConfig = AppConfig(
    port = 0,
    databaseUrl = "jdbc:h2:mem:driftwatch-${UUID.randomUUID()};DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
    dataDir = Files.createTempDirectory("driftwatch-test"),
    sessionSecret = "test-only-session-secret-0123456789abcdef".toByteArray(),
    sessionTtlSeconds = 3600,
    secureCookies = false,
    appEnv = "test",
    loginRateLimit = rateLimit,
    loginRateWindowSeconds = 300,
    seedData = true,
)

/** Cheap bcrypt for tests; the production boot uses the default cost of 12. */
fun testServices(config: AppConfig = testConfig()): AppServices =
    buildServices(config, Clock.systemUTC(), PasswordHasher(4))

/** Reads the CSRF token the rendered form carries, exactly like a browser would. */
suspend fun HttpClient.csrfToken(path: String): String {
    val html = get(path).bodyAsText()
    return Regex("name=\"_csrf\" value=\"([^\"]+)\"")
        .find(html)
        ?.groupValues
        ?.get(1)
        ?: error("no CSRF token rendered on $path")
}

suspend fun HttpClient.submit(
    path: String,
    csrf: String?,
    fields: Map<String, String>,
    origin: String? = null,
): HttpResponse {
    val parameters = Parameters.build {
        if (csrf != null) append("_csrf", csrf)
        fields.forEach { (key, value) -> append(key, value) }
    }
    return post(path) {
        contentType(ContentType.Application.FormUrlEncoded)
        if (origin != null) header("Origin", origin)
        setBody(parameters.formUrlEncode())
    }
}

suspend fun HttpClient.login(
    identifier: String = TEST_DEMO_EMAIL,
    password: String = TEST_DEMO_PASSWORD,
): HttpResponse {
    val csrf = csrfToken("/login")
    return submit("/login", csrf, mapOf("identifier" to identifier, "password" to password))
}

/** Path of the response's final URL (redirects are followed by the test client). */
fun HttpResponse.path(): String = request.url.encodedPath

fun HttpResponse.location(): String? = headers["Location"]

fun String.locationPath(): String = substringBefore("?")

fun String.locationParam(name: String): String? =
    substringAfter("?", "").split("&").firstOrNull { it.startsWith("$name=") }?.substringAfter("=")

fun HttpResponse.queryParam(name: String): String? = request.url.parameters[name]

fun String.urlEncode(): String = URLEncoder.encode(this, Charsets.UTF_8).replace("+", "%20")

