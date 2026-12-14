package com.solractabmx.solracmusic

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProjectStoreTest {
    @Test
    fun projectLyricsVersionsAndTracksPersist() = runBlocking {
        val directory = Files.createTempDirectory("solracmusic-projects").toFile()
        try {
            val url = "jdbc:sqlite:${directory.resolve("projects.db").absolutePath}"
            val store = ProjectStore(Database(url))
            val project = store.create("Mi canción", "Primera producción")
            val lyric = store.saveLyrics(project.id, "Coro", "es", "Vuelvo a empezar")
            assertEquals(1, lyric.revision)
            val second = store.saveLyrics(project.id, "Coro revisado", "es", "Hoy vuelvo a empezar")
            assertEquals(2, second.revision)
            val version = store.createVersion(project.id, "Demo 1", "Primera maqueta")
            assertEquals("Hoy vuelvo a empezar", version.lyricsSnapshot)
            val track = store.addTrack(project.id, version.id, "Voz principal", "vocal", 0, null)
            assertEquals(1, store.tracks(project.id, version.id).size)

            val reopened = ProjectStore(Database(url))
            assertNotNull(reopened.get(project.id))
            assertEquals(2, reopened.lyrics(project.id).size)
            assertEquals("Demo 1", reopened.versions(project.id).first().name)
            assertEquals(track.id, reopened.tracks(project.id, version.id).first().id)
            assertTrue(reopened.delete(project.id))
            assertEquals(null, reopened.get(project.id))
        } finally { directory.deleteRecursively() }
    }
}
