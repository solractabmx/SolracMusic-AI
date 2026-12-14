package com.solractabmx.solracmusic

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException

class Database(
    private val jdbcUrl: String = System.getenv("DB_URL") ?: "jdbc:sqlite:./data/solracmusic.db",
    private val username: String = System.getenv("DB_USER") ?: "",
    private val password: String = System.getenv("DB_PASSWORD") ?: ""
) {
    init {
        if (jdbcUrl.startsWith("jdbc:sqlite:")) {
            val rawPath = jdbcUrl.removePrefix("jdbc:sqlite:")
            if (rawPath.isNotBlank() && rawPath != ":memory:") File(rawPath).absoluteFile.parentFile?.mkdirs()
        }
        connection().use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("""CREATE TABLE IF NOT EXISTS music_jobs (
                    id VARCHAR(36) PRIMARY KEY, prompt TEXT NOT NULL, duration_seconds INTEGER NOT NULL,
                    created_at VARCHAR(40) NOT NULL, updated_at VARCHAR(40) NOT NULL, status VARCHAR(24) NOT NULL,
                    error TEXT, artifact_path TEXT, project_id VARCHAR(36), version_id VARCHAR(36), asset_id VARCHAR(36))""".trimIndent())
                statement.execute("""CREATE TABLE IF NOT EXISTS music_projects (
                    id VARCHAR(36) PRIMARY KEY, name VARCHAR(120) NOT NULL, description TEXT NOT NULL,
                    created_at VARCHAR(40) NOT NULL, updated_at VARCHAR(40) NOT NULL)""".trimIndent())
                statement.execute("""CREATE TABLE IF NOT EXISTS project_lyrics (
                    id VARCHAR(36) PRIMARY KEY, project_id VARCHAR(36) NOT NULL REFERENCES music_projects(id) ON DELETE CASCADE,
                    revision INTEGER NOT NULL, title VARCHAR(200) NOT NULL, language VARCHAR(16) NOT NULL,
                    content TEXT NOT NULL, created_at VARCHAR(40) NOT NULL, UNIQUE(project_id, revision))""".trimIndent())
                statement.execute("""CREATE TABLE IF NOT EXISTS project_versions (
                    id VARCHAR(36) PRIMARY KEY, project_id VARCHAR(36) NOT NULL REFERENCES music_projects(id) ON DELETE CASCADE,
                    version_number INTEGER NOT NULL, name VARCHAR(120) NOT NULL, notes TEXT NOT NULL,
                    lyrics_snapshot TEXT NOT NULL, created_at VARCHAR(40) NOT NULL, UNIQUE(project_id, version_number))""".trimIndent())
                statement.execute("""CREATE TABLE IF NOT EXISTS project_tracks (
                    id VARCHAR(36) PRIMARY KEY, project_id VARCHAR(36) NOT NULL REFERENCES music_projects(id) ON DELETE CASCADE,
                    version_id VARCHAR(36) NOT NULL REFERENCES project_versions(id) ON DELETE CASCADE,
                    name VARCHAR(120) NOT NULL, kind VARCHAR(40) NOT NULL, position INTEGER NOT NULL,
                    audio_url TEXT, created_at VARCHAR(40) NOT NULL)""".trimIndent())
                // Idempotent additive migration for databases created by earlier releases.
                val existingColumns = connection.metaData.getColumns(null, null, "music_jobs", null).use { rs ->
                    buildSet { while (rs.next()) add(rs.getString("COLUMN_NAME").lowercase()) }
                }
                if ("project_id" !in existingColumns) statement.execute("ALTER TABLE music_jobs ADD COLUMN project_id VARCHAR(36)")
                if ("version_id" !in existingColumns) statement.execute("ALTER TABLE music_jobs ADD COLUMN version_id VARCHAR(36)")
                if ("asset_id" !in existingColumns) statement.execute("ALTER TABLE music_jobs ADD COLUMN asset_id VARCHAR(36)")
                statement.execute("CREATE INDEX IF NOT EXISTS idx_music_jobs_project ON music_jobs(project_id, created_at)")
                statement.execute("CREATE INDEX IF NOT EXISTS idx_music_jobs_created_at ON music_jobs(created_at)")
                statement.execute("CREATE INDEX IF NOT EXISTS idx_project_lyrics_project ON project_lyrics(project_id, revision)")
                statement.execute("CREATE INDEX IF NOT EXISTS idx_project_versions_project ON project_versions(project_id, version_number)")
                statement.execute("""CREATE TABLE IF NOT EXISTS project_assets (
                    id VARCHAR(36) PRIMARY KEY,
                    project_id VARCHAR(36) NOT NULL REFERENCES music_projects(id) ON DELETE CASCADE,
                    version_id VARCHAR(36) REFERENCES project_versions(id) ON DELETE SET NULL,
                    track_id VARCHAR(36) REFERENCES project_tracks(id) ON DELETE SET NULL,
                    original_name VARCHAR(255) NOT NULL, media_type VARCHAR(100) NOT NULL,
                    size_bytes BIGINT NOT NULL, created_at VARCHAR(40) NOT NULL, storage_path TEXT NOT NULL
                )""".trimIndent())
                statement.execute("CREATE INDEX IF NOT EXISTS idx_project_assets_project ON project_assets(project_id, created_at)")
                statement.execute("CREATE INDEX IF NOT EXISTS idx_project_tracks_version ON project_tracks(version_id, position)")
            }
        }
    }

    fun connection(): Connection = DriverManager.getConnection(jdbcUrl, username, password).also { connection ->
        if (jdbcUrl.startsWith("jdbc:sqlite:")) connection.createStatement().use { it.execute("PRAGMA foreign_keys=ON") }
    }
}
