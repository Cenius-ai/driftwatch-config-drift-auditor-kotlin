package dev.driftwatch.auth

import dev.driftwatch.config.AppConfig
import dev.driftwatch.model.User
import dev.driftwatch.repo.UserRepo
import io.ktor.http.Cookie
import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.request.path
import io.ktor.server.response.respondRedirect
import dev.driftwatch.web.respondLoginScreen
import io.ktor.util.AttributeKey
import java.security.MessageDigest
import java.time.Clock
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

const val SESSION_COOKIE = "dw_session"
const val CSRF_COOKIE = "driftwatch_csrf"

val PrincipalKey: AttributeKey<User> = AttributeKey("driftwatch.principal")
val CsrfTokenKey: AttributeKey<String> = AttributeKey("driftwatch.csrf")

/**
 * Stateless session cookies: `base64url(userId:expiryEpochSeconds).hmacSha256`.
 *
 * The signature key comes from configuration: SESSION_SECRET is validated at startup (a value
 * that is too short or a placeholder aborts the boot, and production refuses to start without
 * one). In development only, a missing key is generated once and persisted with mode 600, so no
 * forgeable constant ever ships in the repository. A cookie that fails verification is treated as
 * anonymous and cleared, never trusted.
 */
class SessionService(
    secret: ByteArray,
    private val ttlSeconds: Long,
    private val clock: Clock,
) {
    private val key = SecretKeySpec(secret, "HmacSHA256")

    fun issue(userId: Long): String {
        val payload = "$userId:${clock.instant().epochSecond + ttlSeconds}"
        val encoded = encoder.encodeToString(payload.toByteArray(Charsets.UTF_8))
        return "$encoded.${sign(encoded)}"
    }

    fun verify(token: String?): Long? {
        if (token.isNullOrBlank()) return null
        val separator = token.lastIndexOf('.')
        if (separator <= 0 || separator == token.length - 1) return null
        val encoded = token.substring(0, separator)
        val signature = token.substring(separator + 1)
        val expected = sign(encoded)
        if (!MessageDigest.isEqual(
                expected.toByteArray(Charsets.UTF_8),
                signature.toByteArray(Charsets.UTF_8),
            )
        ) {
            return null
        }
        val payload = runCatching { String(decoder.decode(encoded), Charsets.UTF_8) }.getOrNull() ?: return null
        val userId = payload.substringBefore(':').toLongOrNull() ?: return null
        val expiry = payload.substringAfter(':', "").toLongOrNull() ?: return null
        if (expiry <= clock.instant().epochSecond) return null
        return userId
    }

    private fun sign(value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return encoder.encodeToString(mac.doFinal(value.toByteArray(Charsets.UTF_8)))
    }

    private companion object {
        val encoder: java.util.Base64.Encoder = java.util.Base64.getUrlEncoder().withoutPadding()
        val decoder: java.util.Base64.Decoder = java.util.Base64.getUrlDecoder()
    }
}

fun sessionCookie(value: String, config: AppConfig, maxAgeSeconds: Long): Cookie = Cookie(
    name = SESSION_COOKIE,
    value = value,
    maxAge = maxAgeSeconds.toInt(),
    path = "/",
    httpOnly = true,
    secure = config.secureCookies,
    extensions = mapOf("SameSite" to "Lax"),
)

fun clearedSessionCookie(config: AppConfig): Cookie =
    Cookie(
        name = SESSION_COOKIE,
        value = "",
        maxAge = 0,
        path = "/",
        httpOnly = true,
        secure = config.secureCookies,
        extensions = mapOf("SameSite" to "Lax"),
    )

fun ApplicationCall.currentUser(): User? = attributes.getOrNull(PrincipalKey)

fun ApplicationCall.requireUser(): User =
    currentUser() ?: error("authenticated route reached without a principal")

/**
 * Deny-by-default gate: every path is authenticated except an explicit public allowlist, so a
 * route added later cannot accidentally become public. Unauthenticated hits are redirected to
 * /login with the originally requested path preserved.
 */
fun Application.configureAuthGate(config: AppConfig, sessionService: SessionService, userRepo: UserRepo) {
    install(createApplicationPlugin("AuthGate") {
        onCall { call ->
            val token = call.request.cookies[SESSION_COOKIE]
            val userId = sessionService.verify(token)
            val user = userId?.let { userRepo.findById(it) }
            if (user != null) {
                call.attributes.put(PrincipalKey, user)
            } else if (token != null) {
                // Signature failed, session expired or the account is gone: clear the broken cookie
                // so the user is not stuck bouncing between a login form and a dead session.
                call.response.cookies.append(clearedSessionCookie(config))
            }

            val path = call.request.path()
            if (isPublicPath(path) || user != null) return@onCall

            // The front door renders the sign-in screen itself (HTTP 200, real HTML) instead of an
            // empty redirect; every other path bounces to /login with the target preserved.
            if (path == "/") {
                call.respondLoginScreen(
                    csrfToken = call.attributes.getOrNull(CsrfTokenKey).orEmpty(),
                    expired = token != null,
                )
                return@onCall
            }

            val expired = if (token != null) "&expired=1" else ""
            call.respondRedirect("/login?next=" + encodeQueryValue(path) + expired)
        }
    })
}

/**
 * The only routes that may be reached without a session: the sign-in screen, the liveness probe and
 * the static assets the sign-in screen needs. Everything else — reads and writes alike — is gated.
 */
private val publicPaths = setOf("/login", "/healthz")

internal fun isPublicPath(path: String): Boolean =
    publicPaths.contains(path) || path.startsWith("/static/")

/** Percent-encodes a value for a query string without pulling in extra dependencies. */
internal fun encodeQueryValue(value: String): String =
    java.net.URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

/** Only same-origin absolute paths are accepted as post-login targets. */
internal fun safeNextPath(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    if (!raw.startsWith("/") || raw.startsWith("//")) return null
    if (raw.startsWith("/login")) return null
    return raw.take(300)
}

internal fun isStateChanging(method: HttpMethod): Boolean =
    method == HttpMethod.Post || method == HttpMethod.Put || method == HttpMethod.Patch ||
        method == HttpMethod.Delete
