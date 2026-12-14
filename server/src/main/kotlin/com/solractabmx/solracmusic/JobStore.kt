package com.solractabmx.solracmusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.ResultSet

class JobStore(private val database: Database) {
    private val lock = Any()

    suspend fun create(job: MusicJob): MusicJob = withContext(Dispatchers.IO) {
        synchronized(lock) {
            database.connection().use { connection ->
                connection.prepareStatement(
                    """INSERT INTO music_jobs
                    (id, prompt, duration_seconds, created_at, updated_at, status, error, artifact_path, project_id, version_id, asset_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""".trimIndent()
                ).use { statement ->
                    statement.setString(1, job.id)
                    statement.setString(2, job.prompt)
                    statement.setInt(3, job.durationSeconds)
                    statement.setString(4, job.createdAt)
                    statement.setString(5, job.updatedAt)
                    statement.setString(6, job.status)
                    statement.setString(7, job.error)
                    statement.setString(8, job.artifactPath)
                    statement.setString(9, job.projectId)
                    statement.setString(10, job.versionId)
                    statement.setString(11, job.assetId)
                    statement.executeUpdate()
                }
            }
            job
        }
    }

    suspend fun get(id: String): MusicJob? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            database.connection().use { connection ->
                connection.prepareStatement("SELECT * FROM music_jobs WHERE id = ?").use { statement ->
                    statement.setString(1, id)
                    statement.executeQuery().use { result ->
                        if (result.next()) result.toMusicJob() else null
                    }
                }
            }
        }
    }

    suspend fun update(id: String, block: (MusicJob) -> Unit): MusicJob? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            database.connection().use { connection ->
                connection.autoCommit = false
                try {
                    val job = connection.prepareStatement("SELECT * FROM music_jobs WHERE id = ?").use { statement ->
                        statement.setString(1, id)
                        statement.executeQuery().use { result ->
                            if (result.next()) result.toMusicJob() else null
                        }
                    } ?: run {
                        connection.rollback()
                        return@synchronized null
                    }
                    block(job)
                    connection.prepareStatement(
                        """UPDATE music_jobs SET prompt=?, duration_seconds=?, updated_at=?,
                        status=?, error=?, artifact_path=?, asset_id=? WHERE id=?""".trimIndent()
                    ).use { statement ->
                        statement.setString(1, job.prompt)
                        statement.setInt(2, job.durationSeconds)
                        statement.setString(3, job.updatedAt)
                        statement.setString(4, job.status)
                        statement.setString(5, job.error)
                        statement.setString(6, job.artifactPath)
                        statement.setString(7, job.assetId)
                        statement.setString(8, job.id)
                        statement.executeUpdate()
                    }
                    connection.commit()
                    job
                } catch (error: Throwable) {
                    connection.rollback()
                    throw error
                } finally {
                    connection.autoCommit = true
                }
            }
        }
    }

    suspend fun recent(limit: Int): List<MusicJob> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            database.connection().use { connection ->
                connection.prepareStatement("SELECT * FROM music_jobs ORDER BY created_at DESC LIMIT ?").use { statement ->
                    statement.setInt(1, limit)
                    statement.executeQuery().use { result ->
                        buildList { while (result.next()) add(result.toMusicJob()) }
                    }
                }
            }
        }
    }

    suspend fun byProject(projectId: String, limit: Int): List<MusicJob> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            database.connection().use { connection ->
                connection.prepareStatement("SELECT * FROM music_jobs WHERE project_id=? ORDER BY created_at DESC LIMIT ?").use { statement ->
                    statement.setString(1, projectId)
                    statement.setInt(2, limit)
                    statement.executeQuery().use { result ->
                        buildList { while (result.next()) add(result.toMusicJob()) }
                    }
                }
            }
        }
    }
    suspend fun recoverInterruptedJobs(): Int = withContext(Dispatchers.IO) {
        synchronized(lock) {
            database.connection().use { connection ->
                connection.prepareStatement(
                    """UPDATE music_jobs
                    SET status='failed', error='Server restarted while this job was processing', updated_at=?
                    WHERE status IN ('queued', 'processing')""".trimIndent()
                ).use { statement ->
                    statement.setString(1, java.time.Instant.now().toString())
                    statement.executeUpdate()
                }
            }
        }
    }

    private fun ResultSet.toMusicJob() = MusicJob(
        id = getString("id"),
        prompt = getString("prompt"),
        durationSeconds = getInt("duration_seconds"),
        createdAt = getString("created_at"),
        updatedAt = getString("updated_at"),
        status = getString("status"),
        error = getString("error"),
        artifactPath = getString("artifact_path"),
        projectId = getString("project_id"),
        versionId = getString("version_id"),
        assetId = getString("asset_id")
    )
}
