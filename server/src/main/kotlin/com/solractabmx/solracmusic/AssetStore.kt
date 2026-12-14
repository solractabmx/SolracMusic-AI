package com.solractabmx.solracmusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

data class ProjectAsset(
    val id: String,
    val projectId: String,
    val versionId: String?,
    val trackId: String?,
    val originalName: String,
    val mediaType: String,
    val sizeBytes: Long,
    val createdAt: String,
    val storagePath: String
) {
    fun response(baseUrl: String) = ProjectAssetResponse(
        id, projectId, versionId, trackId, originalName, mediaType, sizeBytes,
        createdAt, "$baseUrl/api/v1/projects/$projectId/assets/$id/audio"
    )
}

class AssetStore(private val database: Database, private val artifactDir: File) {
    suspend fun save(
        projectId: String,
        versionId: String?,
        trackId: String?,
        originalName: String,
        mediaType: String,
        source: File
    ): ProjectAsset = withContext(Dispatchers.IO) {
        require(source.isFile) { "Uploaded audio file is missing" }
        val extension = originalName.substringAfterLast('.', "").lowercase()
        require(extension in ALLOWED_EXTENSIONS) { "Unsupported audio extension" }
        require(mediaType in ALLOWED_MEDIA_TYPES) { "Unsupported audio media type" }
        require(source.length() in 1..MAX_ASSET_BYTES) { "Audio must be between 1 byte and 100 MB" }

        val id = UUID.randomUUID().toString()
        val projectDirectory = File(artifactDir, "projects/$projectId").canonicalFile
        val root = artifactDir.canonicalFile
        require(projectDirectory.path.startsWith(root.path + File.separator)) { "Invalid project storage path" }
        projectDirectory.mkdirs()
        val destination = File(projectDirectory, "$id.$extension").canonicalFile
        require(destination.path.startsWith(projectDirectory.path + File.separator)) { "Invalid asset destination" }

        val now = Instant.now().toString()
        database.connection().use { c ->
            c.autoCommit = false
            try {
                val projectExists = c.prepareStatement("SELECT 1 FROM music_projects WHERE id=?").use {
                    it.setString(1, projectId); it.executeQuery().use { rs -> rs.next() }
                }
                require(projectExists) { "Project not found" }
                if (versionId != null) {
                    val valid = c.prepareStatement("SELECT 1 FROM project_versions WHERE id=? AND project_id=?").use {
                        it.setString(1, versionId); it.setString(2, projectId); it.executeQuery().use { rs -> rs.next() }
                    }
                    require(valid) { "Version does not belong to this project" }
                }
                if (trackId != null) {
                    val valid = c.prepareStatement("SELECT 1 FROM project_tracks WHERE id=? AND project_id=?").use {
                        it.setString(1, trackId); it.setString(2, projectId); it.executeQuery().use { rs -> rs.next() }
                    }
                    require(valid) { "Track does not belong to this project" }
                }
                source.copyTo(destination, overwrite = false)
                val asset = ProjectAsset(id, projectId, versionId, trackId, originalName.take(255), mediaType,
                    destination.length(), now, destination.canonicalPath)
                c.prepareStatement(
                    """INSERT INTO project_assets
                    (id,project_id,version_id,track_id,original_name,media_type,size_bytes,created_at,storage_path)
                    VALUES(?,?,?,?,?,?,?,?,?)""".trimIndent()
                ).use {
                    it.setString(1, asset.id); it.setString(2, asset.projectId); it.setString(3, asset.versionId)
                    it.setString(4, asset.trackId); it.setString(5, asset.originalName); it.setString(6, asset.mediaType)
                    it.setLong(7, asset.sizeBytes); it.setString(8, asset.createdAt); it.setString(9, asset.storagePath)
                    it.executeUpdate()
                }
                c.prepareStatement("UPDATE music_projects SET updated_at=? WHERE id=?").use {
                    it.setString(1, now); it.setString(2, projectId); it.executeUpdate()
                }
                c.commit()
                asset
            } catch (error: Throwable) {
                c.rollback()
                destination.delete()
                throw error
            } finally {
                c.autoCommit = true
            }
        }
    }

    suspend fun get(projectId: String, assetId: String): ProjectAsset? = withContext(Dispatchers.IO) {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM project_assets WHERE project_id=? AND id=?").use {
                it.setString(1, projectId); it.setString(2, assetId)
                it.executeQuery().use { rs -> if (rs.next()) rs.asset() else null }
            }
        }
    }

    suspend fun list(projectId: String, limit: Int = 100): List<ProjectAsset> = withContext(Dispatchers.IO) {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM project_assets WHERE project_id=? ORDER BY created_at DESC LIMIT ?").use {
                it.setString(1, projectId); it.setInt(2, limit)
                it.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.asset()) } }
            }
        }
    }

    suspend fun delete(projectId: String, assetId: String): Boolean = withContext(Dispatchers.IO) {
        val asset = get(projectId, assetId) ?: return@withContext false
        val deleted = database.connection().use { c ->
            c.prepareStatement("DELETE FROM project_assets WHERE project_id=? AND id=?").use {
                it.setString(1, projectId); it.setString(2, assetId); it.executeUpdate() > 0
            }
        }
        if (deleted) safeFile(asset)?.delete()
        deleted
    }

    fun safeFile(asset: ProjectAsset): File? {
        return try {
            val root = artifactDir.canonicalFile
            val file = File(asset.storagePath).canonicalFile
            if (file.path.startsWith(root.path + File.separator) && file.isFile) file else null
        } catch (_: Exception) { null }
    }

    private fun ResultSet.asset() = ProjectAsset(
        getString("id"), getString("project_id"), getString("version_id"), getString("track_id"),
        getString("original_name"), getString("media_type"), getLong("size_bytes"),
        getString("created_at"), getString("storage_path")
    )

    companion object {
        const val MAX_ASSET_BYTES = 100L * 1024L * 1024L
        val ALLOWED_EXTENSIONS = setOf("wav", "mp3", "flac", "ogg", "m4a", "aac")
        val ALLOWED_MEDIA_TYPES = setOf(
            "audio/wav", "audio/x-wav", "audio/mpeg", "audio/flac",
            "audio/ogg", "audio/mp4", "audio/aac", "application/octet-stream"
        )
    }
}
