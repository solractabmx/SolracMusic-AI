package com.solractabmx.solracmusic

import kotlinx.serialization.Serializable

@Serializable
data class CreateMusicJobRequest(
    val prompt: String,
    val durationSeconds: Int = 12,
    val projectId: String? = null,
    val versionId: String? = null
)

@Serializable
data class JobResponse(
    val id: String,
    val type: String,
    val status: String,
    val prompt: String,
    val durationSeconds: Int,
    val createdAt: String,
    val updatedAt: String,
    val error: String? = null,
    val audioUrl: String? = null,
    val projectId: String? = null,
    val versionId: String? = null,
    val assetId: String? = null
)

@Serializable
data class HealthResponse(
    val status: String,
    val service: String,
    val workerConfigured: Boolean
)

data class MusicJob(
    val id: String,
    val prompt: String,
    val durationSeconds: Int,
    val createdAt: String,
    var updatedAt: String,
    var status: String = "queued",
    var error: String? = null,
    var artifactPath: String? = null,
    val projectId: String? = null,
    val versionId: String? = null,
    var assetId: String? = null
) {
    fun response(baseUrl: String) = JobResponse(
        id = id,
        type = "music",
        status = status,
        prompt = prompt,
        durationSeconds = durationSeconds,
        createdAt = createdAt,
        updatedAt = updatedAt,
        error = error,
        audioUrl = if (status == "completed") {
            if (projectId != null && assetId != null) "$baseUrl/api/v1/projects/$projectId/assets/$assetId/audio"
            else "$baseUrl/api/v1/jobs/$id/audio"
        } else null,
        projectId = projectId,
        versionId = versionId,
        assetId = assetId
    )
}
