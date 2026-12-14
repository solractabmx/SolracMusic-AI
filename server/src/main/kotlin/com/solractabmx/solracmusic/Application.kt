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
    val store = JobStore(Database())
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

        post("/api/v1/jobs/music") {
            val request = call.receive<CreateMusicJobRequest>()
            val prompt = request.prompt.trim()
            require(prompt.isNotEmpty()) { "prompt cannot be empty" }
            require(prompt.length <= 2000) { "prompt cannot exceed 2000 characters" }
            require(request.durationSeconds in 3..30) { "durationSeconds must be between 3 and 30" }
            require(worker.configured) { "AI worker is not configured on this server" }

            val now = Instant.now().toString()
            val job = MusicJob(
                id = UUID.randomUUID().toString(),
                prompt = prompt,
                durationSeconds = request.durationSeconds,
                createdAt = now,
                updatedAt = now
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
                    store.update(job.id) {
                        it.status = "completed"
                        it.artifactPath = destination.canonicalPath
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
