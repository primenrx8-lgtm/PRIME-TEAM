package com.example.data.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.local.DownloadHistoryDao
import com.example.data.local.DownloadHistoryEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.VideoPlatform
import com.example.data.preferences.PreferencesRepository
import com.example.data.remote.InspectionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ActiveDownloadState(
    val historyId: Long,
    val title: String,
    val fileName: String,
    val sourceUrl: String,
    val platformName: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val etaSeconds: Long?,
    val status: DownloadStatus,
    val errorMessage: String? = null
) {
    val progressFraction: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
}

class DownloadRepository(
    private val context: Context,
    private val dao: DownloadHistoryDao,
    private val preferencesRepository: PreferencesRepository,
    private val okHttpClient: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeDownloads = MutableStateFlow<Map<Long, ActiveDownloadState>>(emptyMap())
    val activeDownloads: StateFlow<Map<Long, ActiveDownloadState>> = _activeDownloads.asStateFlow()

    val historyFlow: Flow<List<DownloadHistoryEntity>> = dao.observeAll()

    private val runningJobs = ConcurrentHashMap<Long, Job>()
    private val runningCalls = ConcurrentHashMap<Long, Call>()

    suspend fun startAuthorizedDownload(preview: InspectionResult.OfficialPreview): Result<Long> {
        val mediaInfo = preview.directMediaInfo
        if (!preview.isDownloadPermitted || mediaInfo == null) {
            return Result.failure(IllegalStateException("This video is not permitted for direct download."))
        }

        return enqueueRealDownload(
            sourceUrl = preview.sourceUrl,
            platformName = preview.platform.displayName,
            title = preview.title,
            authorName = preview.authorName,
            thumbnailUrl = preview.thumbnailUrl,
            fileName = mediaInfo.fileName,
            mimeType = mediaInfo.mimeType,
            expectedTotalBytes = mediaInfo.contentLengthBytes
        )
    }

    suspend fun retryDownload(entity: DownloadHistoryEntity): Result<Long> {
        return enqueueRealDownload(
            sourceUrl = entity.sourceUrl,
            platformName = entity.platformName,
            title = entity.title,
            authorName = entity.authorName,
            thumbnailUrl = entity.thumbnailUrl,
            fileName = entity.fileName,
            mimeType = entity.mimeType,
            expectedTotalBytes = entity.totalBytes
        )
    }

    private suspend fun enqueueRealDownload(
        sourceUrl: String,
        platformName: String,
        title: String,
        authorName: String,
        thumbnailUrl: String?,
        fileName: String,
        mimeType: String,
        expectedTotalBytes: Long
    ): Result<Long> {
        val prefs = preferencesRepository.userPreferences.first()
        val networkError = validateNetwork(prefs.wifiOnly)
        if (networkError != null) {
            val failedEntity = DownloadHistoryEntity(
                sourceUrl = sourceUrl,
                platformName = platformName,
                title = title,
                authorName = authorName,
                thumbnailUrl = thumbnailUrl,
                fileName = fileName,
                mimeType = mimeType,
                localFilePath = null,
                publicUriString = null,
                totalBytes = expectedTotalBytes,
                downloadedBytes = 0L,
                status = DownloadStatus.FAILED.name,
                errorMessage = networkError
            )
            dao.insert(failedEntity)
            return Result.failure(IOException(networkError))
        }

        val initialEntity = DownloadHistoryEntity(
            sourceUrl = sourceUrl,
            platformName = platformName,
            title = title,
            authorName = authorName,
            thumbnailUrl = thumbnailUrl,
            fileName = fileName,
            mimeType = mimeType,
            localFilePath = null,
            publicUriString = null,
            totalBytes = expectedTotalBytes,
            downloadedBytes = 0L,
            status = DownloadStatus.QUEUED.name,
            errorMessage = null
        )
        val id = dao.insert(initialEntity)

        _activeDownloads.update { current ->
            current + (id to ActiveDownloadState(
                historyId = id,
                title = title,
                fileName = fileName,
                sourceUrl = sourceUrl,
                platformName = platformName,
                downloadedBytes = 0L,
                totalBytes = expectedTotalBytes,
                bytesPerSecond = 0L,
                etaSeconds = null,
                status = DownloadStatus.QUEUED
            ))
        }

        val job = scope.launch {
            executeStreamingDownload(id, initialEntity.copy(id = id), prefs.exportToPublicDownloads)
        }
        runningJobs[id] = job
        return Result.success(id)
    }

    private suspend fun executeStreamingDownload(
        id: Long,
        entity: DownloadHistoryEntity,
        exportPublic: Boolean
    ) {
        val downloadsDir = getInternalDownloadsDir()
        val uniqueFileName = "${id}_${entity.fileName}"
        val partFile = File(downloadsDir, "$uniqueFileName.part")
        val finalFile = File(downloadsDir, uniqueFileName)

        try {
            val request = Request.Builder()
                .url(entity.sourceUrl)
                .get()
                .build()

            val call = okHttpClient.newCall(request)
            runningCalls[id] = call

            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Server rejected download (HTTP ${response.code}).")
                }

                val contentType = response.header("Content-Type")
                    ?.substringBefore(';')
                    ?.trim()
                    ?.lowercase(Locale.US)
                    .orEmpty()

                val validVideo = contentType.startsWith("video/") ||
                    contentType == "application/octet-stream"
                if (!validVideo) {
                    throw IOException("Server returned '$contentType' instead of a direct video file.")
                }

                val body = response.body ?: throw IOException("Empty response stream from server.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: entity.totalBytes

                dao.update(
                    entity.copy(
                        totalBytes = totalBytes,
                        status = DownloadStatus.DOWNLOADING.name
                    )
                )

                _activeDownloads.update { map ->
                    val existing = map[id] ?: return@update map
                    map + (id to existing.copy(totalBytes = totalBytes, status = DownloadStatus.DOWNLOADING))
                }

                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)
                var lastEmitTime = System.currentTimeMillis()
                var bytesSinceLastEmit = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            bytesSinceLastEmit += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastEmitTime
                            if (elapsedMs >= 180L) {
                                val bps = (bytesSinceLastEmit * 1000L) / elapsedMs.coerceAtLeast(1L)
                                val eta = if (totalBytes > 0L && bps > 0L) {
                                    ((totalBytes - downloaded).coerceAtLeast(0L)) / bps
                                } else null

                                _activeDownloads.update { map ->
                                    val existing = map[id] ?: return@update map
                                    map + (id to existing.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        bytesPerSecond = bps,
                                        etaSeconds = eta,
                                        status = DownloadStatus.DOWNLOADING
                                    ))
                                }
                                lastEmitTime = now
                                bytesSinceLastEmit = 0L
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded == 0L) {
                    throw IOException("Downloaded file was 0 bytes.")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                val publicUri = if (exportPublic) {
                    exportToPublicDownloads(finalFile, entity.fileName, entity.mimeType)
                } else null

                val completedEntity = entity.copy(
                    localFilePath = finalFile.absolutePath,
                    publicUriString = publicUri,
                    totalBytes = downloaded,
                    downloadedBytes = downloaded,
                    status = DownloadStatus.COMPLETED.name,
                    errorMessage = null,
                    completedAt = System.currentTimeMillis()
                )
                dao.update(completedEntity)

                _activeDownloads.update { map ->
                    val existing = map[id] ?: return@update map
                    map + (id to existing.copy(
                        downloadedBytes = downloaded,
                        totalBytes = downloaded,
                        bytesPerSecond = 0L,
                        etaSeconds = 0L,
                        status = DownloadStatus.COMPLETED
                    ))
                }
            }
        } catch (e: CancellationException) {
            partFile.delete()
            dao.update(
                entity.copy(
                    status = DownloadStatus.CANCELED.name,
                    errorMessage = "Download canceled by user."
                )
            )
            _activeDownloads.update { map ->
                val existing = map[id] ?: return@update map
                map + (id to existing.copy(status = DownloadStatus.CANCELED, bytesPerSecond = 0L, etaSeconds = null))
            }
        } catch (e: Exception) {
            partFile.delete()
            val message = e.localizedMessage ?: "Download failed due to a network or server error."
            dao.update(
                entity.copy(
                    status = DownloadStatus.FAILED.name,
                    errorMessage = message
                )
            )
            _activeDownloads.update { map ->
                val existing = map[id] ?: return@update map
                map + (id to existing.copy(
                    status = DownloadStatus.FAILED,
                    bytesPerSecond = 0L,
                    etaSeconds = null,
                    errorMessage = message
                ))
            }
        } finally {
            runningCalls.remove(id)
            runningJobs.remove(id)
        }
    }

    fun cancelDownload(historyId: Long) {
        runningCalls[historyId]?.cancel()
        runningJobs[historyId]?.cancel()
    }

    fun dismissActiveDownload(historyId: Long) {
        _activeDownloads.update { it - historyId }
    }

    suspend fun deleteHistoryItem(item: DownloadHistoryEntity) {
        cancelDownload(item.id)
        item.localFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        _activeDownloads.update { it - item.id }
        dao.deleteById(item.id)
    }

    suspend fun clearHistory() {
        runningJobs.keys.toList().forEach { cancelDownload(it) }
        getInternalDownloadsDir().listFiles()?.forEach { runCatching { it.delete() } }
        _activeDownloads.value = emptyMap()
        dao.clearAll()
    }

    private fun getInternalDownloadsDir(): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun exportToPublicDownloads(sourceFile: File, displayName: String, mimeType: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PrimeDownloader")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun validateNetwork(wifiOnly: Boolean): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val network = cm.activeNetwork ?: return "No active internet connection."
        val caps = cm.getNetworkCapabilities(network) ?: return "Network unavailable."
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return "No internet access detected."
        }
        if (wifiOnly && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) {
            return "Wi-Fi Only mode is enabled in Settings. Connect to Wi-Fi or turn off Wi-Fi Only."
        }
        return null
    }

    fun getPlayableUri(item: DownloadHistoryEntity): Uri? {
        val localFile = item.localFilePath?.let { File(it) }
        if (localFile != null && localFile.exists()) {
            return runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    localFile
                )
            }.getOrNull()
        }
        return item.publicUriString?.let { Uri.parse(it) }
    }

    fun buildOpenVideoIntent(item: DownloadHistoryEntity): Intent? {
        val uri = getPlayableUri(item) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
