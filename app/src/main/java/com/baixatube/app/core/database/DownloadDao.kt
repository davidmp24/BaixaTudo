package com.baixatube.app.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: DownloadEntity): Long

    @Update
    suspend fun update(item: DownloadEntity)

    @Delete
    suspend fun delete(item: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, progress = :progress, errorMessage = :error WHERE id = :id")
    suspend fun updateProgress(id: Long, status: DownloadStatus, progress: Int, error: String? = null)

    @Query("UPDATE downloads SET status = :status, progress = 100, videoPath = :videoPath, audioPath = :audioPath, title = :title, author = :author, thumbnailUrl = :thumb, durationSeconds = :duration WHERE id = :id")
    suspend fun markCompleted(
        id: Long,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        videoPath: String?,
        audioPath: String?,
        title: String,
        author: String,
        thumb: String,
        duration: Long
    )
}
