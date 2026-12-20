package dev.driftwatch.config

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom

/** Thrown when configuration is present but unusable; the message is printed and boot stops. */
class ConfigException(message: String) : RuntimeException(message)

/**
 * Runtime configuration.
 *
 * Every value has a working default so a freshly cloned project boots with no `.env` at all.
 * [sessionSecret] is the one exception: it is validated rather than defaulted.
 *  - present, 32+ characters and not a placeholder  -> used as-is;
 *  - present but too short or a known placeholder   -> startup aborts with an actionable message;
 *  - missing in production                          -> startup aborts with an actionable message;
 *  - missing in development                         -> a random key is generated once and persisted
 *    under the data directory (mode 600) so sessions survive restarts and no published constant
 *    ever signs a cookie.
 */
data class AppConfig(
    val port: Int,
    val databaseUrl: String,
    val dataDir: Path,
    val sessionSecret: ByteArray,
    val sessionTtlSeconds: Long,
    val secureCookies: Boolean,
    val appEnv: String,
    val loginRateLimit: Int,
    val loginRateWindowSeconds: Long,
    val seedData: Boolean,
) {
    val isProduction: Boolean get() = appEnv.equals("production", ignoreCase = true)

    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)
}

object AppConfigLoader {

    // H2 2.x rejects AUTO_SERVER together with DB_CLOSE_ON_EXIT, so AUTO_SERVER alone is used:
    // it lets a second JVM attach instead of failing with "Database may be already in use".
    const val DEFAULT_DATABASE_URL = "jdbc:h2:file:./data/driftwatch;AUTO_SERVER=TRUE"
    const val SESSION_SECRET_MIN_LENGTH = 32
    private const val SESSION_SECRET_FILE = "session.secret"

    fun load(projectDir: File = File(".")): AppConfig = fromEnvironment(environment(projectDir), projectDir)

    /** Testable entrypoint: builds a config from an explicit environment map. */
    fun fromEnvironment(env: Map<String, String>, projectDir: File = File(".")): AppConfig {
        // Relative DATA_DIR values resolve against the project directory, not the process cwd.
        val dataDir = projectDir.toPath()
            .resolve(env["DATA_DIR"] ?: "./data")
            .toAbsolutePath()
            .normalize()
        Files.createDirectories(dataDir)

        val appEnv = env["APP_ENV"] ?: "development"
        val port = env["PORT"]?.toIntOrNull() ?: 8080

        return AppConfig(
            port = port,
            databaseUrl = env["DATABASE_URL"]?.takeIf { it.isNotBlank() } ?: DEFAULT_DATABASE_URL,
            dataDir = dataDir,
            sessionSecret = resolveSessionSecret(env["SESSION_SECRET"], dataDir, appEnv),
            sessionTtlSeconds = (env["SESSION_TTL_HOURS"]?.toLongOrNull() ?: 12L) * 3600L,
            secureCookies = appEnv.equals("production", ignoreCase = true),
            appEnv = appEnv,
            loginRateLimit = env["LOGIN_RATE_LIMIT"]?.toIntOrNull() ?: 5,
            loginRateWindowSeconds = env["LOGIN_RATE_WINDOW_SECONDS"]?.toLongOrNull() ?: 300L,
            seedData = (env["SEED_DEMO_DATA"] ?: "true").toBoolean(),
        )
    }

    /**
     * Reads the process environment with an optional project `.env` layered underneath it.
     * Real environment variables always win over the file.
     */
    fun environment(projectDir: File): Map<String, String> {
        val fromFile = readDotEnv(File(projectDir, ".env"))
        return fromFile + System.getenv()
    }

    private fun readDotEnv(file: File): Map<String, String> {
        if (!file.isFile) return emptyMap()
        return file.readLines()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
            .associate { line ->
                val key = line.substringBefore('=').trim()
                val raw = line.substringAfter('=').trim()
                val value = raw.removeSurrounding("\"").removeSurrounding("'")
                key to value
            }
    }

    private fun resolveSessionSecret(raw: String?, dataDir: Path, appEnv: String): ByteArray {
        val configured = raw?.trim().orEmpty()
        val production = appEnv.equals("production", ignoreCase = true)

        if (configured.isNotEmpty()) {
            if (isPlaceholder(configured)) {
                throw ConfigException(
                    "SESSION_SECRET is still a placeholder value. Generate a real key with " +
                        "`openssl rand -hex 32` (32+ characters) and set it in the environment or .env.",
                )
            }
            if (configured.length < SESSION_SECRET_MIN_LENGTH) {
                throw ConfigException(
                    "SESSION_SECRET is only ${configured.length} characters; at least " +
                        "$SESSION_SECRET_MIN_LENGTH are required. Generate one with `openssl rand -hex 32`.",
                )
            }
            return configured.toByteArray(Charsets.UTF_8)
        }

        if (production) {
            throw ConfigException(
                "SESSION_SECRET is required when APP_ENV=production, but it is not set. " +
                    "Generate one with `openssl rand -hex 32` and provide it through the environment " +
                    "or .env (never commit it).",
            )
        }

        // Development convenience: generate once, persist it, and tell the operator what happened.
        val secretFile = dataDir.resolve(SESSION_SECRET_FILE)
        if (Files.isRegularFile(secretFile)) {
            val stored = Files.readString(secretFile).trim()
            if (stored.length >= SESSION_SECRET_MIN_LENGTH) return stored.toByteArray(Charsets.UTF_8)
        }

        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex()
        Files.writeString(secretFile, fresh)
        runCatching {
            Files.setPosixFilePermissions(secretFile, PosixFilePermissions.fromString("rw-------"))
        }
        System.err.println(
            "SESSION_SECRET is not set (APP_ENV=$appEnv). Generated a 32-byte key and stored it at " +
                "$secretFile (mode 600). Set SESSION_SECRET explicitly for production.",
        )
        return fresh.toByteArray(Charsets.UTF_8)
    }

    private val placeholders = setOf(
        "changeme",
        "change-me",
        "secret",
        "dev-secret",
        "session-secret",
        "your-session-secret-here",
        "replace-me",
    )

    private fun isPlaceholder(value: String): Boolean {
        val lowered = value.lowercase()
        return lowered in placeholders ||
            lowered.contains("changeme") ||
            lowered.contains("placeholder") ||
            lowered.startsWith("your-")
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
