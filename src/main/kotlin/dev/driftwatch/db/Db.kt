package dev.driftwatch.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Statement
import java.sql.Timestamp
import java.time.Instant

/**
 * Connection pool for the embedded H2 database.
 *
 * Queries go through plain JDBC with bound parameters (no string-built SQL); the schema itself is
 * declared with Exposed [org.jetbrains.exposed.sql.Table] objects so it can be created and migrated
 * idempotently by `SchemaUtils.createMissingTablesAndColumns`.
 */
class Db(val jdbcUrl: String) : AutoCloseable {

    val dataSource: HikariDataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = this@Db.jdbcUrl
            driverClassName = "org.h2.Driver"
            username = "sa"
            password = ""
            maximumPoolSize = 8
            minimumIdle = 1
            poolName = "driftwatch-pool"
            // Fail fast instead of hanging the boot when the database cannot be opened.
            connectionTimeout = 10_000
        },
    )

    fun <T> read(block: (Connection) -> T): T = dataSource.connection.use(block)

    fun <T> transaction(block: (Connection) -> T): T = dataSource.connection.use { connection ->
        connection.autoCommit = false
        try {
            val result = block(connection)
            connection.commit()
            result
        } catch (error: Throwable) {
            connection.rollback()
            throw error
        } finally {
            connection.autoCommit = true
        }
    }

    override fun close() {
        dataSource.close()
    }
}

fun Connection.prepare(sql: String, params: List<Any?>): PreparedStatement {
    val statement = prepareStatement(sql)
    params.forEachIndexed { index, value ->
        when (value) {
            null -> statement.setNull(index + 1, java.sql.Types.VARCHAR)
            is Instant -> statement.setTimestamp(index + 1, Timestamp.from(value))
            else -> statement.setObject(index + 1, value)
        }
    }
    return statement
}

fun <T> Connection.query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> =
    prepare(sql, params.toList()).use { statement ->
        statement.executeQuery().use { rows ->
            buildList { while (rows.next()) add(map(rows)) }
        }
    }

fun <T> Connection.queryOne(sql: String, vararg params: Any?, map: (ResultSet) -> T): T? =
    prepare(sql, params.toList()).use { statement ->
        statement.executeQuery().use { rows -> if (rows.next()) map(rows) else null }
    }

fun Connection.update(sql: String, vararg params: Any?): Int =
    prepare(sql, params.toList()).use { it.executeUpdate() }

/** Inserts a row and returns the generated primary key (never assumes an id). */
fun Connection.insert(sql: String, vararg params: Any?): Long =
    prepareStatement(sql, Statement.RETURN_GENERATED_KEYS).use { statement ->
        params.forEachIndexed { index, value ->
            when (value) {
                null -> statement.setNull(index + 1, java.sql.Types.VARCHAR)
                is Instant -> statement.setTimestamp(index + 1, Timestamp.from(value))
                else -> statement.setObject(index + 1, value)
            }
        }
        statement.executeUpdate()
        statement.generatedKeys.use { keys ->
            check(keys.next()) { "insert did not return a generated key" }
            keys.getLong(1)
        }
    }

fun ResultSet.instantOrNull(column: String): Instant? =
    getTimestamp(column)?.toInstant()
