package com.solractabmx.solracmusic

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.*
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.http.content.*
import io.ktor.util.cio.*
import io.ktor.utils.io.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.util.UUID

private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module).start(wait = true)
}

fun Application.module() {
    val logger = log
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val workerUrl = System.getenv("AI_WORKER_URL")?.trimEnd('/') ?: ""
    val workerKey = System.getenv("AI_WORKER_API_KEY") ?: ""
    val publicBaseUrl = (System.getenv("PUBLIC_BASE_URL") ?: "http://localhost:$port").trimEnd('/')
    val artifactDir = File(System.getenv("ARTIFACT_DIR") ?: "./data/artifacts").apply { mkdirs() }
    val database = Database()
    val store = JobStore(database)
    val projects = ProjectStore(database)
    val assets = AssetStore(database, artifactDir)
    val worker = WorkerClient(workerUrl, workerKey)

    monitor.subscribe(ApplicationStarted) {
        val recovered = runBlocking { store.recoverInterruptedJobs() }
        logger.info("SolracMusic API started; recovered $recovered interrupted jobs")
    }
    monitor.subscribe(ApplicationStopped) { worker.close() }

    install(CallLogging)
    install(ContentNegotiation) {
        json(Json { prettyPrint = true; ignoreUnknownKeys = true; explicitNulls = false })
    }
    install(StatusPages) {
        exception<IllegalArgumentException> { call, cause ->
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to (cause.message ?: "Invalid request")))
        }
        exception<Throwable> { call, cause ->
            logger.error("Unhandled API error", cause)
            call.respond(HttpStatusCode.InternalServerError, mapOf("error" to "Internal server error"))
        }
    }

    routing {
        get("/health") {
            call.respond(HealthResponse("ok", "solracmusic-api", worker.configured))
        }


        // Music projects
        get("/api/v1/projects") {
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 50
            require(limit in 1..100) { "limit must be between 1 and 100" }
            call.respond(projects.list(limit))
        }

        post("/api/v1/projects") {
            val request = call.receive<CreateProjectRequest>()
            val name = request.name.trim()
            val description = request.description.trim()
            require(name.isNotEmpty() && name.length <= 120) { "name must contain 1..120 characters" }
            require(description.length <= 4000) { "description cannot exceed 4000 characters" }
            call.respond(HttpStatusCode.Created, projects.create(name, description))
        }

        get("/api/v1/projects/{projectId}") {
            val id = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val project = projects.get(id) ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            call.respond(project)
        }

        put("/api/v1/projects/{projectId}") {
            val id = call.parameters["projectId"] ?: return@put call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<UpdateProjectRequest>()
            val name = request.name.trim()
            val description = request.description.trim()
            require(name.isNotEmpty() && name.length <= 120) { "name must contain 1..120 characters" }
            require(description.length <= 4000) { "description cannot exceed 4000 characters" }
            val updated = projects.update(id, name, description)
                ?: return@put call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            call.respond(updated)
        }

        delete("/api/v1/projects/{projectId}") {
            val id = call.parameters["projectId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            if (projects.get(id) == null) return@delete call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            assets.list(id, 200).forEach { assets.delete(id, it.id) }
            projects.delete(id)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/api/v1/projects/{projectId}/assets") {
            val projectId = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (projects.get(projectId) == null) return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 100
            require(limit in 1..200) { "limit must be between 1 and 200" }
            call.respond(assets.list(projectId, limit).map { it.response(publicBaseUrl) })
        }

        post("/api/v1/projects/{projectId}/assets") {
            val projectId = call.parameters["projectId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            if (projects.get(projectId) == null) return@post call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            val temp = File.createTempFile("solracmusic-upload-", ".part", artifactDir)
            var versionId: String? = null
            var trackId: String? = null
            var originalName: String? = null
            var mediaType: String? = null
            var totalBytes = 0L
            try {
                val multipart = call.receiveMultipart(formFieldLimit = AssetStore.MAX_ASSET_BYTES)
                multipart.forEachPart { part ->
                    try {
                        when (part) {
                            is PartData.FormItem -> when (part.name) {
                                "versionId" -> versionId = part.value
                                "trackId" -> trackId = part.value
                            }
                            is PartData.FileItem -> {
                                require(originalName == null) { "Upload exactly one audio file per request" }
                                originalName = part.originalFileName?.substringAfterLast('/')?.substringAfterLast('\\')
                                mediaType = part.contentType?.toString()?.substringBefore(';')?.lowercase()
                                part.provider().copyAndClose(temp.writeChannel())
                                totalBytes = temp.length()
                                require(totalBytes <= AssetStore.MAX_ASSET_BYTES) { "Audio exceeds the 100 MB upload limit" }
                            }
                            else -> Unit
                        }
                    } finally { part.dispose() }
                }
                val name = originalName ?: throw IllegalArgumentException("An audio file is required")
                val type = mediaType ?: "application/octet-stream"
                val extension = name.substringAfterLast('.', "").lowercase()
                require(extension in AssetStore.ALLOWED_EXTENSIONS) { "Unsupported audio extension" }
                require(type in AssetStore.ALLOWED_MEDIA_TYPES) { "Unsupported audio media type" }
                require(totalBytes > 0) { "Audio file is empty" }
                val asset = assets.save(projectId, versionId, trackId, name, type, temp)
                call.respond(HttpStatusCode.Created, asset.response(publicBaseUrl))
            } finally { temp.delete() }
        }

        get("/api/v1/projects/{projectId}/assets/{assetId}/audio") {
            val projectId = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val assetId = call.parameters["assetId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val asset = assets.get(projectId, assetId)
                ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Asset not found"))
            val file = assets.safeFile(asset)
                ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Audio file not found"))
            val safeName = asset.originalName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
            val disposition = if (call.request.queryParameters["download"] == "true") "attachment" else "inline"
            call.response.headers.append("Content-Disposition", "$disposition; filename=\"$safeName\"")
            call.respondOutputStream(contentType = ContentType.parse(asset.mediaType)) {
                file.inputStream().use { it.copyTo(this) }
            }
        }

        delete("/api/v1/projects/{projectId}/assets/{assetId}") {
            val projectId = call.parameters["projectId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            val assetId = call.parameters["assetId"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            if (!assets.delete(projectId, assetId)) return@delete call.respond(HttpStatusCode.NotFound, mapOf("error" to "Asset not found"))
            call.respond(HttpStatusCode.NoContent)
        }

        get("/api/v1/projects/{projectId}/lyrics") {
            val id = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (projects.get(id) == null) return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            call.respond(projects.lyrics(id))
        }

        post("/api/v1/projects/{projectId}/lyrics") {
            val id = call.parameters["projectId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<SaveLyricsRequest>()
            require(request.title.isNotBlank() && request.title.length <= 200) { "title must contain 1..200 characters" }
            require(request.language.matches(Regex("^[a-zA-Z]{2,3}(-[a-zA-Z]{2,4})?$"))) { "language must be a valid language code" }
            require(request.content.length <= 100_000) { "lyrics cannot exceed 100000 characters" }
            call.respond(HttpStatusCode.Created, projects.saveLyrics(id, request.title.trim(), request.language, request.content))
        }

        get("/api/v1/projects/{projectId}/versions") {
            val id = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (projects.get(id) == null) return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            call.respond(projects.versions(id))
        }

        post("/api/v1/projects/{projectId}/versions") {
            val id = call.parameters["projectId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<CreateVersionRequest>()
            require(request.name.isNotBlank() && request.name.length <= 120) { "name must contain 1..120 characters" }
            require(request.notes.length <= 4000) { "notes cannot exceed 4000 characters" }
            call.respond(HttpStatusCode.Created, projects.createVersion(id, request.name.trim(), request.notes.trim()))
        }

        get("/api/v1/projects/{projectId}/versions/{versionId}/tracks") {
            val projectId = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val versionId = call.parameters["versionId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (projects.get(projectId) == null) return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            call.respond(projects.tracks(projectId, versionId))
        }

        post("/api/v1/projects/{projectId}/versions/{versionId}/tracks") {
            val projectId = call.parameters["projectId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val versionId = call.parameters["versionId"] ?: return@post call.respond(HttpStatusCode.BadRequest)
            val request = call.receive<CreateTrackRequest>()
            val name = request.name.trim()
            val kind = request.kind.trim().lowercase()
            require(name.isNotEmpty() && name.length <= 120) { "track name must contain 1..120 characters" }
            require(kind in setOf("vocal", "instrumental", "drums", "bass", "guitar", "keys", "effects", "other")) { "unsupported track kind" }
            require(request.position in 0..1000) { "position must be between 0 and 1000" }
            require(request.audioUrl == null || request.audioUrl.length <= 2048) { "audioUrl is too long" }
            call.respond(HttpStatusCode.Created, projects.addTrack(projectId, versionId, name, kind, request.position, request.audioUrl))
        }

        post("/api/v1/jobs/music") {
            val request = call.receive<CreateMusicJobRequest>()
            val prompt = request.prompt.trim()
            require(prompt.isNotEmpty()) { "prompt cannot be empty" }
            require(prompt.length <= 2000) { "prompt cannot exceed 2000 characters" }
            require(request.durationSeconds in 3..30) { "durationSeconds must be between 3 and 30" }
            val projectId = request.projectId?.trim()?.takeIf { it.isNotEmpty() }
            val versionId = request.versionId?.trim()?.takeIf { it.isNotEmpty() }
            if (versionId != null) require(projectId != null) { "versionId requires projectId" }
            if (projectId != null) require(projects.get(projectId) != null) { "Project not found" }
            if (versionId != null) require(projects.versions(projectId!!).any { it.id == versionId }) {
                "Version does not belong to this project"
            }
            require(worker.configured) { "AI worker is not configured on this server" }

            val now = Instant.now().toString()
            val job = MusicJob(
                id = UUID.randomUUID().toString(),
                prompt = prompt,
                durationSeconds = request.durationSeconds,
                createdAt = now,
                updatedAt = now,
                projectId = projectId,
                versionId = versionId
            )
            store.create(job)

            appScope.launch {
                store.update(job.id) {
                    it.status = "processing"
                    it.updatedAt = Instant.now().toString()
                }
                try {
                    val audio = worker.generateMusic(job.prompt, job.durationSeconds)
                    require(audio.size >= 44 && audio.size <= 100 * 1024 * 1024) {
                        "Worker returned an invalid or oversized audio file"
                    }
                    val destination = File(artifactDir, "${job.id}.wav")
                    destination.writeBytes(audio)
                    var generatedAssetId: String? = null
                    if (job.projectId != null) {
                        val asset = assets.save(job.projectId, job.versionId, null, "${job.id}.wav", "audio/wav", destination)
                        generatedAssetId = asset.id
                    }
                    store.update(job.id) {
                        it.status = "completed"
                        it.artifactPath = destination.canonicalPath
                        it.assetId = generatedAssetId
                        it.updatedAt = Instant.now().toString()
                    }
                } catch (error: Exception) {
                    logger.error("Music job ${job.id} failed", error)
                    store.update(job.id) {
                        it.status = "failed"
                        it.error = error.message?.take(500) ?: "Generation failed"
                        it.updatedAt = Instant.now().toString()
                    }
                }
            }

            call.response.headers.append("Location", "/api/v1/jobs/${job.id}")
            call.respond(HttpStatusCode.Accepted, job.response(publicBaseUrl))
        }

        get("/api/v1/projects/{projectId}/jobs") {
            val projectId = call.parameters["projectId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (projects.get(projectId) == null) return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Project not found"))
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 50
            require(limit in 1..100) { "limit must be between 1 and 100" }
            call.respond(store.byProject(projectId, limit).map { it.response(publicBaseUrl) })
        }

        get("/api/v1/jobs") {
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 20
            require(limit in 1..100) { "limit must be between 1 and 100" }
            call.respond(store.recent(limit).map { it.response(publicBaseUrl) })
        }

        get("/api/v1/jobs/{id}") {
            val id = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val job = store.get(id) ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Job not found"))
            call.respond(job.response(publicBaseUrl))
        }

        get("/api/v1/jobs/{id}/audio") {
            val id = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val job = store.get(id) ?: return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Job not found"))
            if (job.status != "completed" || job.artifactPath == null) {
                return@get call.respond(HttpStatusCode.Conflict, mapOf("error" to "Audio is not ready"))
            }
            val file = File(job.artifactPath!!)
            if (!file.isFile || !file.canonicalPath.startsWith(artifactDir.canonicalPath + File.separator)) {
                return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Audio file not found"))
            }
            call.response.headers.append("Content-Disposition", "inline; filename=\"${job.id}.wav\"")
            call.respondOutputStream(contentType = ContentType.parse("audio/wav")) {
                file.inputStream().use { it.copyTo(this) }
            }
        }
    }
}
