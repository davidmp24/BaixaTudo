package com.baixatube.app.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadMode {
    SIMULTANEOUS,
    VIDEO_ONLY,
    MP3_ONLY,
    AUDIO_CUT
}

enum class DownloadStatus {
    QUEUED,
    EXTRACTING,
    DOWNLOADING_VIDEO,
    CONVERTING_MP3,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String = "",
    val sourceUrl: String = "",
    val thumbnailUrl: String = "",
    val mode: DownloadMode,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Int = 0,
    val videoPath: String? = null,
    val audioPath: String? = null,
    val durationSeconds: Long = 0,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
