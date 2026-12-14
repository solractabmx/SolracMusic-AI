package com.solractabmx.solracmusic

import kotlinx.serialization.Serializable

@Serializable
data class ProjectAssetResponse(
    val id: String,
    val projectId: String,
    val versionId: String?,
    val trackId: String?,
    val originalName: String,
    val mediaType: String,
    val sizeBytes: Long,
    val createdAt: String,
    val audioUrl: String
)
