package dev.driftwatch.auth

import dev.driftwatch.model.User
import dev.driftwatch.repo.UserRepo
import java.util.Locale

sealed interface LoginOutcome {
    data class Success(val user: User) : LoginOutcome
    data class Rejected(val message: String) : LoginOutcome
    data class Throttled(val message: String) : LoginOutcome
}

/**
 * Credential verification with two independent throttle windows: one keyed by the client address
 * and one keyed by the identifier being tried, five failures each per five minutes.
 *
 * A distributed attack spread over many addresses still trips the per-account window, and hammering
 * one account from one address trips both.
 */
class AuthService(
    private val userRepo: UserRepo,
    private val hasher: PasswordHasher,
    private val ipLimiter: AttemptLimiter,
    private val identifierLimiter: AttemptLimiter,
) {
    /**
     * One generic failure message for unknown identifiers and wrong passwords alike, so the login
     * form cannot be used to enumerate accounts.
     */
    fun login(identifier: String, password: String, clientAddress: String): LoginOutcome {
        val normalizedIdentifier = identifier.trim().lowercase(Locale.ROOT)
        val ipKey = "ip:$clientAddress"
        val identifierKey = "id:$normalizedIdentifier"

        if (!ipLimiter.allow(ipKey) || !identifierLimiter.allow(identifierKey)) {
            return LoginOutcome.Throttled(
                "Too many sign-in attempts. Wait five minutes, then try again.",
            )
        }
        if (identifier.isBlank() || password.isEmpty()) {
            return LoginOutcome.Rejected("Enter both your username (or email) and password.")
        }
        val credentials = userRepo.findCredentials(identifier)
            ?: return LoginOutcome.Rejected(INVALID_CREDENTIALS)
        if (!hasher.verify(password, credentials.second)) {
            return LoginOutcome.Rejected(INVALID_CREDENTIALS)
        }
        // Only a successful sign-in clears both windows.
        ipLimiter.reset(ipKey)
        identifierLimiter.reset(identifierKey)
        return LoginOutcome.Success(credentials.first)
    }

    private companion object {
        const val INVALID_CREDENTIALS = "Those credentials did not match an operator account."
    }
}
