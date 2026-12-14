package com.solractabmx.solracmusic

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AssetStoreTest {
    @Test
    fun audioAssetsPersistAndAreScopedToTheirProject() = runBlocking {
        val directory = Files.createTempDirectory("solracmusic-assets").toFile()
        try {
            val database = Database("jdbc:sqlite:${directory.resolve("test.db").absolutePath}")
            val projects = ProjectStore(database)
            val project = projects.create("Demo", "")
            val secondProject = projects.create("Other", "")
            val version = projects.createVersion(project.id, "v1", "")
            val source = directory.resolve("sample.wav").apply { writeBytes(ByteArray(128) { it.toByte() }) }
            val store = AssetStore(database, directory.resolve("artifacts"))
            val asset = store.save(project.id, version.id, null, "demo.wav", "audio/wav", source)

            assertEquals(1, store.list(project.id).size)
            assertNotNull(store.get(project.id, asset.id))
            assertEquals(null, store.get(secondProject.id, asset.id))
            assertTrue(store.safeFile(asset)?.isFile == true)
            assertTrue(store.delete(project.id, asset.id))
            assertEquals(null, store.get(project.id, asset.id))
        } finally {
            directory.deleteRecursively()
        }
    }
}
