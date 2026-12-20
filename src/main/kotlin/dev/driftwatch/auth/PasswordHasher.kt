package dev.driftwatch.auth

import org.mindrot.jbcrypt.BCrypt

/**
 * bcrypt with a work factor of 12. The same instance is used by the seed and by login, so a
 * seeded demo account is verified by exactly the code path a real user goes through.
 */
class PasswordHasher(private val cost: Int = 12) {

    fun hash(password: String): String = BCrypt.hashpw(password, BCrypt.gensalt(cost))

    fun verify(password: String, storedHash: String): Boolean =
        runCatching { BCrypt.checkpw(password, storedHash) }.getOrDefault(false)
}
