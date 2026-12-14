package com.solractabmx.solracmusic

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class JobStoreTest {
    @Test
    fun jobsSurviveStoreRestartAndCanBeUpdated() = runBlocking {
        val directory = Files.createTempDirectory("solracmusic-db").toFile()
        val databaseFile = directory.resolve("test.db")
        val url = "jdbc:sqlite:${databaseFile.absolutePath}"
        try {
            val firstStore = JobStore(Database(url))
            val now = Instant.now().toString()
            val job = MusicJob(
                id = UUID.randomUUID().toString(),
                prompt = "warm piano and strings",
                durationSeconds = 12,
                createdAt = now,
                updatedAt = now
            )
            firstStore.create(job)
            firstStore.update(job.id) {
                it.status = "completed"
                it.artifactPath = directory.resolve("song.wav").absolutePath
                it.updatedAt = Instant.now().toString()
            }

            val reopenedStore = JobStore(Database(url))
            val restored = assertNotNull(reopenedStore.get(job.id))
            assertEquals("completed", restored.status)
            assertEquals("warm piano and strings", restored.prompt)
            assertEquals(12, restored.durationSeconds)
            assertNotNull(restored.artifactPath)
            assertEquals(1, reopenedStore.recent(10).size)
            assertNull(reopenedStore.get("missing-job"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun projectHistoryIsIsolatedAndKeepsVersionReferences() = runBlocking {
        val directory = Files.createTempDirectory("solracmusic-project-jobs").toFile()
        val url = "jdbc:sqlite:${directory.resolve("test.db").absolutePath}"
        try {
            val database = Database(url)
            val projects = ProjectStore(database)
            val projectA = projects.create("Project A", "")
            val projectB = projects.create("Project B", "")
            val version = projects.createVersion(projectA.id, "Version 1", "")
            val store = JobStore(database)
            val now = Instant.now().toString()
            val linked = MusicJob(
                id = UUID.randomUUID().toString(), prompt = "cinematic strings", durationSeconds = 12,
                createdAt = now, updatedAt = now, projectId = projectA.id, versionId = version.id
            )
            val unrelated = MusicJob(
                id = UUID.randomUUID().toString(), prompt = "ambient piano", durationSeconds = 10,
                createdAt = now, updatedAt = now, projectId = projectB.id
            )
            store.create(linked)
            store.create(unrelated)
            val reopened = JobStore(Database(url))
            val history = reopened.byProject(projectA.id, 20)
            assertEquals(1, history.size)
            assertEquals(linked.id, history.single().id)
            assertEquals(version.id, history.single().versionId)
            assertEquals(projectA.id, history.single().projectId)
            assertEquals(projectB.id, reopened.byProject(projectB.id, 20).single().projectId)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun interruptedJobsAreMarkedFailedOnRestart() = runBlocking {
        val directory = Files.createTempDirectory("solracmusic-recovery").toFile()
        val url = "jdbc:sqlite:${directory.resolve("test.db").absolutePath}"
        try {
            val store = JobStore(Database(url))
            val now = Instant.now().toString()
            val job = MusicJob(
                id = UUID.randomUUID().toString(),
                prompt = "ambient electronic",
                durationSeconds = 8,
                createdAt = now,
                updatedAt = now,
                status = "processing"
            )
            store.create(job)
            assertEquals(1, store.recoverInterruptedJobs())
            assertEquals("failed", store.get(job.id)?.status)
        } finally {
            directory.deleteRecursively()
        }
    }
}
