package com.example.model

import java.util.UUID

data class UserCustomPlaylist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val tracks: List<AudioTrackItem> = emptyList()
)
