package com.solractabmx.solracmusic

import java.io.File
import java.sql.Connection
import java.sql.DriverManager

class Database(
    private val jdbcUrl: String = System.getenv("DB_URL") ?: "jdbc:sqlite:./data/solracmusic.db",
    private val username: String = System.getenv("DB_USER") ?: "",
    private val password: String = System.getenv("DB_PASSWORD") ?: ""
) {
    init {
        if (jdbcUrl.startsWith("jdbc:sqlite:")) {
            val rawPath = jdbcUrl.removePrefix("jdbc:sqlite:")
            if (rawPath.isNotBlank() && rawPath != ":memory:") {
                File(rawPath).absoluteFile.parentFile?.mkdirs()
            }
        }
        DriverManager.getConnection(jdbcUrl, username, password).use { connection ->
            connection.createStatement().use { statement ->
                if (jdbcUrl.startsWith("jdbc:sqlite:")) {
                    statement.execute("PRAGMA journal_mode=WAL")
                    statement.execute("PRAGMA foreign_keys=ON")
                }
                statement.execute(
                    """
                    CREATE TABLE IF NOT EXISTS music_jobs (
                        id VARCHAR(36) PRIMARY KEY,
                        prompt TEXT NOT NULL,
                        duration_seconds INTEGER NOT NULL,
                        created_at VARCHAR(40) NOT NULL,
                        updated_at VARCHAR(40) NOT NULL,
                        status VARCHAR(24) NOT NULL,
                        error TEXT,
                        artifact_path TEXT
                    )
                    """.trimIndent()
                )
                statement.execute("CREATE INDEX IF NOT EXISTS idx_music_jobs_created_at ON music_jobs(created_at)")
            }
        }
    }

    fun connection(): Connection = DriverManager.getConnection(jdbcUrl, username, password)
}
