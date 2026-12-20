package dev.driftwatch.repo

import dev.driftwatch.db.Db
import dev.driftwatch.db.insert
import dev.driftwatch.db.query
import dev.driftwatch.db.queryOne
import dev.driftwatch.db.update
import dev.driftwatch.model.User
import java.time.Instant
import java.util.Locale

class UserRepo(private val db: Db) {

    fun count(): Int = db.read { connection ->
        connection.queryOne("SELECT COUNT(*) FROM users") { it.getInt(1) } ?: 0
    }

    fun findById(id: Long): User? = db.read { connection ->
        connection.queryOne(
            "SELECT id, email, username, display_name, operator_role AS role FROM users WHERE id = ?",
            id,
        ) { row ->
            User(
                id = row.getLong("id"),
                email = row.getString("email"),
                username = row.getString("username"),
                displayName = row.getString("display_name"),
                role = row.getString("role"),
            )
        }
    }

    /** Looks a principal up by email OR username so either identifier works on the login form. */
    fun findCredentials(identifier: String): Pair<User, String>? = db.read { connection ->
        connection.queryOne(
            """
            SELECT id, email, username, display_name, operator_role AS role, password_hash
            FROM users
            WHERE LOWER(email) = ? OR LOWER(username) = ?
            """.trimIndent(),
            identifier.trim().lowercase(Locale.ROOT),
            identifier.trim().lowercase(Locale.ROOT),
        ) { row ->
            User(
                id = row.getLong("id"),
                email = row.getString("email"),
                username = row.getString("username"),
                displayName = row.getString("display_name"),
                role = row.getString("role"),
            ) to row.getString("password_hash")
        }
    }

    fun existsByEmailOrUsername(email: String, username: String): Boolean = db.read { connection ->
        val found = connection.queryOne(
            "SELECT 1 FROM users WHERE LOWER(email) = ? OR LOWER(username) = ?",
            email.lowercase(Locale.ROOT),
            username.lowercase(Locale.ROOT),
        ) { true }
        found == true
    }

    fun create(
        email: String,
        username: String,
        displayName: String,
        passwordHash: String,
        role: String,
        createdAt: Instant,
    ): Long = db.read { connection ->
        connection.insert(
            """
            INSERT INTO users (email, username, display_name, password_hash, operator_role, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            email.lowercase(Locale.ROOT),
            username.lowercase(Locale.ROOT),
            displayName,
            passwordHash,
            role,
            createdAt,
        )
    }

    fun touchPassword(id: Long, passwordHash: String): Int = db.read { connection ->
        connection.update("UPDATE users SET password_hash = ? WHERE id = ?", passwordHash, id)
    }
}
