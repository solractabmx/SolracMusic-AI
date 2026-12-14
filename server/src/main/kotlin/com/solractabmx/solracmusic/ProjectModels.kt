package com.solractabmx.solracmusic

import kotlinx.serialization.Serializable

@Serializable
data class CreateProjectRequest(val name: String, val description: String = "")

@Serializable
data class UpdateProjectRequest(val name: String, val description: String = "")

@Serializable
data class ProjectResponse(
    val id: String,
    val name: String,
    val description: String,
    val createdAt: String,
    val updatedAt: String
)

@Serializable
data class SaveLyricsRequest(
    val title: String = "Sin título",
    val language: String = "es",
    val content: String
)

@Serializable
data class LyricsResponse(
    val id: String,
    val projectId: String,
    val revision: Int,
    val title: String,
    val language: String,
    val content: String,
    val createdAt: String
)

@Serializable
data class CreateVersionRequest(val name: String, val notes: String = "")

@Serializable
data class VersionResponse(
    val id: String,
    val projectId: String,
    val number: Int,
    val name: String,
    val notes: String,
    val lyricsSnapshot: String,
    val createdAt: String
)

@Serializable
data class CreateTrackRequest(
    val name: String,
    val kind: String,
    val position: Int = 0,
    val audioUrl: String? = null
)

@Serializable
data class TrackResponse(
    val id: String,
    val projectId: String,
    val versionId: String,
    val name: String,
    val kind: String,
    val position: Int,
    val audioUrl: String?,
    val createdAt: String
)
