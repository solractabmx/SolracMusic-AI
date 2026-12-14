package com.solractabmx.solracmusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

class ProjectStore(private val database: Database) {
    suspend fun create(name: String, description: String): ProjectResponse = io {
        val now = Instant.now().toString()
        val project = ProjectResponse(UUID.randomUUID().toString(), name, description, now, now)
        database.connection().use { c ->
            c.prepareStatement("INSERT INTO music_projects(id,name,description,created_at,updated_at) VALUES(?,?,?,?,?)").use {
                it.setString(1, project.id); it.setString(2, name); it.setString(3, description)
                it.setString(4, now); it.setString(5, now); it.executeUpdate()
            }
        }
        project
    }

    suspend fun get(id: String): ProjectResponse? = io {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM music_projects WHERE id=?").use {
                it.setString(1, id); it.executeQuery().use { rs -> if (rs.next()) rs.project() else null }
            }
        }
    }

    suspend fun list(limit: Int = 50): List<ProjectResponse> = io {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM music_projects ORDER BY updated_at DESC LIMIT ?").use {
                it.setInt(1, limit); it.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.project()) } }
            }
        }
    }

    suspend fun update(id: String, name: String, description: String): ProjectResponse? = io {
        val now = Instant.now().toString()
        database.connection().use { c ->
            c.prepareStatement("UPDATE music_projects SET name=?,description=?,updated_at=? WHERE id=?").use {
                it.setString(1,name); it.setString(2,description); it.setString(3,now); it.setString(4,id)
                if (it.executeUpdate() == 0) null else c.prepareStatement("SELECT * FROM music_projects WHERE id=?").use { q ->
                    q.setString(1,id); q.executeQuery().use { rs -> if(rs.next()) rs.project() else null }
                }
            }
        }
    }

    suspend fun delete(id: String): Boolean = io {
        database.connection().use { c ->
            c.prepareStatement("DELETE FROM music_projects WHERE id=?").use { it.setString(1,id); it.executeUpdate() > 0 }
        }
    }

    suspend fun saveLyrics(projectId: String, title: String, language: String, content: String): LyricsResponse = io {
        database.connection().use { c ->
            c.autoCommit = false
            try {
                requireProject(c, projectId)
                val revision = c.prepareStatement("SELECT COALESCE(MAX(revision),0)+1 FROM project_lyrics WHERE project_id=?").use {
                    it.setString(1,projectId); it.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
                }
                val item = LyricsResponse(UUID.randomUUID().toString(),projectId,revision,title,language,content,Instant.now().toString())
                c.prepareStatement("INSERT INTO project_lyrics(id,project_id,revision,title,language,content,created_at) VALUES(?,?,?,?,?,?,?)").use {
                    it.setString(1,item.id); it.setString(2,projectId); it.setInt(3,revision); it.setString(4,title)
                    it.setString(5,language); it.setString(6,content); it.setString(7,item.createdAt); it.executeUpdate()
                }
                c.prepareStatement("UPDATE music_projects SET updated_at=? WHERE id=?").use {
                    it.setString(1,item.createdAt); it.setString(2,projectId); it.executeUpdate()
                }
                c.commit(); item
            } catch (e: Throwable) { c.rollback(); throw e } finally { c.autoCommit = true }
        }
    }

    suspend fun lyrics(projectId: String): List<LyricsResponse> = io {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM project_lyrics WHERE project_id=? ORDER BY revision DESC").use {
                it.setString(1,projectId); it.executeQuery().use { rs -> buildList { while(rs.next()) add(rs.lyrics()) } }
            }
        }
    }

    suspend fun createVersion(projectId: String, name: String, notes: String): VersionResponse = io {
        database.connection().use { c ->
            c.autoCommit = false
            try {
                requireProject(c,projectId)
                val number = c.prepareStatement("SELECT COALESCE(MAX(version_number),0)+1 FROM project_versions WHERE project_id=?").use {
                    it.setString(1,projectId); it.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
                }
                val snapshot = c.prepareStatement("SELECT content FROM project_lyrics WHERE project_id=? ORDER BY revision DESC LIMIT 1").use {
                    it.setString(1,projectId); it.executeQuery().use { rs -> if(rs.next()) rs.getString(1) else "" }
                }
                val item = VersionResponse(UUID.randomUUID().toString(),projectId,number,name,notes,snapshot,Instant.now().toString())
                c.prepareStatement("INSERT INTO project_versions(id,project_id,version_number,name,notes,lyrics_snapshot,created_at) VALUES(?,?,?,?,?,?,?)").use {
                    it.setString(1,item.id); it.setString(2,projectId); it.setInt(3,number); it.setString(4,name)
                    it.setString(5,notes); it.setString(6,snapshot); it.setString(7,item.createdAt); it.executeUpdate()
                }
                c.commit(); item
            } catch (e: Throwable) { c.rollback(); throw e } finally { c.autoCommit = true }
        }
    }

    suspend fun versions(projectId: String): List<VersionResponse> = io {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM project_versions WHERE project_id=? ORDER BY version_number DESC").use {
                it.setString(1,projectId); it.executeQuery().use { rs -> buildList { while(rs.next()) add(rs.version()) } }
            }
        }
    }

    suspend fun addTrack(projectId: String, versionId: String, name: String, kind: String, position: Int, audioUrl: String?): TrackResponse = io {
        database.connection().use { c ->
            val valid = c.prepareStatement("SELECT 1 FROM project_versions WHERE id=? AND project_id=?").use {
                it.setString(1,versionId); it.setString(2,projectId); it.executeQuery().use { rs -> rs.next() }
            }
            require(valid) { "Version does not belong to this project" }
            val item = TrackResponse(UUID.randomUUID().toString(),projectId,versionId,name,kind,position,audioUrl,Instant.now().toString())
            c.prepareStatement("INSERT INTO project_tracks(id,project_id,version_id,name,kind,position,audio_url,created_at) VALUES(?,?,?,?,?,?,?,?)").use {
                it.setString(1,item.id); it.setString(2,projectId); it.setString(3,versionId); it.setString(4,name)
                it.setString(5,kind); it.setInt(6,position); it.setString(7,audioUrl); it.setString(8,item.createdAt); it.executeUpdate()
            }
            item
        }
    }

    suspend fun tracks(projectId: String, versionId: String): List<TrackResponse> = io {
        database.connection().use { c ->
            c.prepareStatement("SELECT * FROM project_tracks WHERE project_id=? AND version_id=? ORDER BY position,id").use {
                it.setString(1,projectId); it.setString(2,versionId); it.executeQuery().use { rs -> buildList { while(rs.next()) add(rs.track()) } }
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
    private fun requireProject(c: Connection, id: String) {
        val found = c.prepareStatement("SELECT 1 FROM music_projects WHERE id=?").use {
            it.setString(1,id); it.executeQuery().use { rs -> rs.next() }
        }
        require(found) { "Project not found" }
    }
    private fun ResultSet.project() = ProjectResponse(getString("id"),getString("name"),getString("description"),getString("created_at"),getString("updated_at"))
    private fun ResultSet.lyrics() = LyricsResponse(getString("id"),getString("project_id"),getInt("revision"),getString("title"),getString("language"),getString("content"),getString("created_at"))
    private fun ResultSet.version() = VersionResponse(getString("id"),getString("project_id"),getInt("version_number"),getString("name"),getString("notes"),getString("lyrics_snapshot"),getString("created_at"))
    private fun ResultSet.track() = TrackResponse(getString("id"),getString("project_id"),getString("version_id"),getString("name"),getString("kind"),getInt("position"),getString("audio_url"),getString("created_at"))
}
