package dev.driftwatch.auth

import dev.driftwatch.config.AppConfig
import dev.driftwatch.web.respondErrorPage
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.ParametersBuilder
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.request.contentType
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.util.AttributeKey
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.slf4j.LoggerFactory

val FormParametersKey: AttributeKey<Parameters> = AttributeKey("driftwatch.form")

private const val MAX_FORM_BYTES = 64 * 1024

/** The parsed body of a state-changing request, captured once by the FormBody plugin. */
fun ApplicationCall.form(): Parameters = attributes.getOrNull(FormParametersKey) ?: Parameters.Empty

/**
 * Signed double-submit CSRF tokens.
 *
 * The token is `nonce.hmac(nonce)`, mirrored into an HttpOnly SameSite=Lax cookie. Because the
 * signature is keyed with the server secret a cross-site attacker can neither read the cookie nor
 * mint a valid token, and every non-GET request carries a token that must match the cookie.
 */
class CsrfService(secret: ByteArray) {
    private val key = SecretKeySpec(secret, "HmacSHA256")
    private val random = SecureRandom()

    fun newToken(): String {
        val nonce = ByteArray(18).also { random.nextBytes(it) }.toHex()
        return "$nonce.${sign(nonce)}"
    }

    fun isValid(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        val separator = token.lastIndexOf('.')
        if (separator <= 0 || separator == token.length - 1) return false
        val nonce = token.substring(0, separator)
        val signature = token.substring(separator + 1)
        val expected = sign(nonce)
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            signature.toByteArray(Charsets.UTF_8),
        )
    }

    private fun sign(nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(nonce.toByteArray(Charsets.UTF_8)).toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/**
 * Parses url-encoded form bodies exactly once per call so the CSRF guard and the handlers see the
 * same values. Anything that is not a bounded form body is rejected before it reaches a handler.
 */
fun Application.configureFormParsing() {
    install(createApplicationPlugin("FormBody") {
        onCall { call ->
            if (!isStateChanging(call.request.httpMethod)) {
                call.attributes.put(FormParametersKey, Parameters.Empty)
                return@onCall
            }
            val contentType = call.request.contentType()
            if (contentType.contentType != "application" || contentType.contentSubtype != "x-www-form-urlencoded") {
                call.respondText(
                    "This endpoint only accepts application/x-www-form-urlencoded requests.",
                    ContentType.Text.Plain,
                    HttpStatusCode.UnsupportedMediaType,
                )
                return@onCall
            }
            val body = call.receiveText()
            if (body.toByteArray(Charsets.UTF_8).size > MAX_FORM_BYTES) {
                call.respondText("Request body too large.", ContentType.Text.Plain, HttpStatusCode.PayloadTooLarge)
                return@onCall
            }
            call.attributes.put(FormParametersKey, parseUrlEncoded(body))
        }
    })
}

/**
 * Applies to every state-changing request by method, not by a hand-maintained path list, so a new
 * POST route is protected the moment it is added. A rejection renders the application's own error
 * page (inside the console shell when the caller is signed in).
 */
fun Application.configureCsrfGuard(csrf: CsrfService, config: AppConfig) {
    install(createApplicationPlugin("CsrfGuard") {
        onCall { call ->
            val existing = call.request.cookies[CSRF_COOKIE]
            val token = if (existing != null && csrf.isValid(existing)) existing else csrf.newToken()
            if (token != existing) {
                call.response.cookies.append(
                    io.ktor.http.Cookie(
                        name = CSRF_COOKIE,
                        value = token,
                        path = "/",
                        httpOnly = true,
                        secure = config.secureCookies,
                        extensions = mapOf("SameSite" to "Lax"),
                    ),
                )
            }
            call.attributes.put(CsrfTokenKey, token)

            if (!isStateChanging(call.request.httpMethod)) return@onCall

            val submitted = call.form()["_csrf"]
            val cookieToken = existing
            val tokenValid = submitted != null && cookieToken != null &&
                csrf.isValid(submitted) && constantTimeEquals(submitted, cookieToken)
            if (!tokenValid) {
                reject(call, "The security token for this form was missing or has expired.")
                return@onCall
            }
            if (!sameOrigin(call)) {
                log.warn("rejected cross-origin form submission to {}", call.request.path())
                reject(call, "That form was submitted from another origin.")
            }
        }
    })
}

private val log = LoggerFactory.getLogger("dev.driftwatch.auth.Csrf")

private suspend fun reject(call: ApplicationCall, reason: String) {
    call.respondErrorPage(
        user = call.currentUser(),
        csrfToken = call.attributes.getOrNull(CsrfTokenKey).orEmpty(),
        status = HttpStatusCode.Forbidden,
        heading = "Request rejected",
        message = "$reason Nothing was changed — reload the page and submit the form again.",
    )
}

private fun sameOrigin(call: ApplicationCall): Boolean {
    val origin = call.request.headers["Origin"] ?: return true
    if (origin.isBlank() || origin == "null") return false
    val host = call.request.headers["Host"] ?: return false
    val withoutScheme = origin.substringAfter("://", origin)
    return withoutScheme.equals(host, ignoreCase = true)
}

internal fun constantTimeEquals(left: String, right: String): Boolean =
    MessageDigest.isEqual(left.toByteArray(Charsets.UTF_8), right.toByteArray(Charsets.UTF_8))

/** Small helpers so handlers never build query strings by hand. */
fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

fun parseUrlEncoded(body: String): Parameters {
    val builder: ParametersBuilder = ParametersBuilder()
    if (body.isBlank()) return builder.build()
    body.split('&').forEach { pair ->
        if (pair.isEmpty()) return@forEach
        val name = pair.substringBefore('=')
        val value = if (pair.contains('=')) pair.substringAfter('=') else ""
        builder.append(
            URLDecoder.decode(name, Charsets.UTF_8),
            URLDecoder.decode(value, Charsets.UTF_8),
        )
    }
    return builder.build()
}
