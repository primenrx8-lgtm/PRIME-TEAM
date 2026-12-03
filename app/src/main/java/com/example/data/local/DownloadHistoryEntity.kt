package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceUrl: String,
    val platformName: String,
    val title: String,
    val authorName: String,
    val thumbnailUrl: String?,
    val fileName: String,
    val mimeType: String,
    val localFilePath: String?,
    val publicUriString: String?,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val status: String,
    val errorMessage: String?,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)
