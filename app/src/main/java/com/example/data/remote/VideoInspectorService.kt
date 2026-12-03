package com.example.data.remote

import android.net.Uri
import com.example.data.local.VideoPlatform
import com.example.domain.UrlValidationResult
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

@JsonClass(generateAdapter = true)
data class OEmbedDto(
    @Json(name = "title") val title: String? = null,
    @Json(name = "author_name") val authorName: String? = null,
    @Json(name = "author_url") val authorUrl: String? = null,
    @Json(name = "thumbnail_url") val thumbnailUrl: String? = null,
    @Json(name = "provider_name") val providerName: String? = null
)

data class DirectMediaInfo(
    val fileName: String,
    val mimeType: String,
    val contentLengthBytes: Long,
    val supportsRange: Boolean
)

sealed interface InspectionResult {
    data class OfficialPreview(
        val platform: VideoPlatform,
        val sourceUrl: String,
        val host: String,
        val title: String,
        val authorName: String,
        val authorUrl: String?,
        val thumbnailUrl: String?,
        val providerLabel: String,
        val policySummary: String,
        val isDownloadPermitted: Boolean,
        val directMediaInfo: DirectMediaInfo? = null
    ) : InspectionResult

    data class UnsupportedLink(
        val platform: VideoPlatform,
        val sourceUrl: String,
        val host: String,
        val title: String,
        val reason: String
    ) : InspectionResult

    data class Error(val message: String) : InspectionResult
}

class VideoInspectorService(
    private val okHttpClient: OkHttpClient
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val oEmbedAdapter = moshi.adapter(OEmbedDto::class.java)

    suspend fun inspect(validUrl: UrlValidationResult.Valid): InspectionResult = withContext(Dispatchers.IO) {
        when (validUrl.platform) {
            VideoPlatform.YOUTUBE -> inspectYouTubeOEmbed(validUrl)
            VideoPlatform.TIKTOK -> inspectTikTokOEmbed(validUrl)
            VideoPlatform.FACEBOOK -> inspectFacebookPolicyCard(validUrl)
            VideoPlatform.DIRECT_MEDIA,
            VideoPlatform.OTHER_WEB -> inspectDirectOrWebLink(validUrl)
        }
    }

    private fun inspectYouTubeOEmbed(validUrl: UrlValidationResult.Valid): InspectionResult {
        val encoded = URLEncoder.encode(validUrl.normalizedUrl, StandardCharsets.UTF_8.name())
        val endpoint = "https://www.youtube.com/oembed?url=$encoded&format=json"
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .get()
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return InspectionResult.UnsupportedLink(
                        platform = VideoPlatform.YOUTUBE,
                        sourceUrl = validUrl.normalizedUrl,
                        host = validUrl.host,
                        title = validUrl.subLabel ?: "YouTube Video",
                        reason = when (response.code) {
                            401, 403 -> "The video owner disabled official embedding or restricted access (HTTP ${response.code}). Open the original video directly on YouTube."
                            404 -> "This YouTube video was not found or is private (HTTP 404)."
                            else -> "YouTube oEmbed returned HTTP ${response.code}. You can still open the original link."
                        }
                    )
                }

                val body = response.body?.string()
                val dto = body?.let { runCatching { oEmbedAdapter.fromJson(it) }.getOrNull() }
                if (dto == null || dto.title.isNullOrBlank()) {
                    return InspectionResult.UnsupportedLink(
                        platform = VideoPlatform.YOUTUBE,
                        sourceUrl = validUrl.normalizedUrl,
                        host = validUrl.host,
                        title = validUrl.subLabel ?: "YouTube Video",
                        reason = "Official metadata could not be parsed for this YouTube URL. Open the original video directly."
                    )
                }

                InspectionResult.OfficialPreview(
                    platform = VideoPlatform.YOUTUBE,
                    sourceUrl = validUrl.normalizedUrl,
                    host = validUrl.host,
                    title = dto.title,
                    authorName = dto.authorName ?: "YouTube Creator",
                    authorUrl = dto.authorUrl,
                    thumbnailUrl = dto.thumbnailUrl,
                    providerLabel = validUrl.subLabel ?: (dto.providerName ?: "YouTube"),
                    policySummary = "Official YouTube oEmbed preview loaded. Direct stream extraction is disabled to respect YouTube Terms & DRM. Open in YouTube to watch or use official offline features.",
                    isDownloadPermitted = false
                )
            }
        } catch (e: IOException) {
            InspectionResult.Error("Network error while reaching YouTube oEmbed: ${e.localizedMessage ?: "Check your connection."}")
        }
    }

    private fun inspectTikTokOEmbed(validUrl: UrlValidationResult.Valid): InspectionResult {
        val encoded = URLEncoder.encode(validUrl.normalizedUrl, StandardCharsets.UTF_8.name())
        val endpoint = "https://www.tiktok.com/oembed?url=$encoded"
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .get()
            .build()

        return try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return InspectionResult.UnsupportedLink(
                        platform = VideoPlatform.TIKTOK,
                        sourceUrl = validUrl.normalizedUrl,
                        host = validUrl.host,
                        title = validUrl.subLabel ?: "TikTok Video",
                        reason = "TikTok official oEmbed is unavailable for this link (HTTP ${response.code}). Open the original video directly in TikTok."
                    )
                }

                val body = response.body?.string()
                val dto = body?.let { runCatching { oEmbedAdapter.fromJson(it) }.getOrNull() }
                if (dto == null) {
                    return InspectionResult.UnsupportedLink(
                        platform = VideoPlatform.TIKTOK,
                        sourceUrl = validUrl.normalizedUrl,
                        host = validUrl.host,
                        title = validUrl.subLabel ?: "TikTok Video",
                        reason = "Official TikTok metadata was unavailable for this link. Open the original video directly."
                    )
                }

                InspectionResult.OfficialPreview(
                    platform = VideoPlatform.TIKTOK,
                    sourceUrl = validUrl.normalizedUrl,
                    host = validUrl.host,
                    title = dto.title?.takeIf { it.isNotBlank() } ?: "TikTok Video",
                    authorName = dto.authorName ?: "TikTok Creator",
                    authorUrl = dto.authorUrl,
                    thumbnailUrl = dto.thumbnailUrl,
                    providerLabel = validUrl.subLabel ?: "TikTok",
                    policySummary = "Official TikTok oEmbed preview loaded. Stream scraping is disabled to respect creator permissions and platform policy. Open in TikTok to use official Save options.",
                    isDownloadPermitted = false
                )
            }
        } catch (e: IOException) {
            InspectionResult.Error("Network error while reaching TikTok oEmbed: ${e.localizedMessage ?: "Check your connection."}")
        }
    }

    private fun inspectFacebookPolicyCard(validUrl: UrlValidationResult.Valid): InspectionResult {
        // Facebook's Graph oEmbed requires an authenticated Meta App Access Token and prohibits scraping.
        return InspectionResult.OfficialPreview(
            platform = VideoPlatform.FACEBOOK,
            sourceUrl = validUrl.normalizedUrl,
            host = validUrl.host,
            title = validUrl.subLabel ?: "Facebook Video",
            authorName = validUrl.host,
            authorUrl = null,
            thumbnailUrl = null,
            providerLabel = validUrl.subLabel ?: "Facebook",
            policySummary = "Facebook restricts unauthenticated metadata and third-party stream extraction under Meta platform rules. Open the original link in Facebook to view or save content you own.",
            isDownloadPermitted = false
        )
    }

    private fun inspectDirectOrWebLink(validUrl: UrlValidationResult.Valid): InspectionResult {
        val headRequest = Request.Builder()
            .url(validUrl.normalizedUrl)
            .head()
            .build()

        return try {
            val response = okHttpClient.newCall(headRequest).execute()
            val finalResponse = if (response.code == 405 || response.code == 501) {
                response.close()
                val rangeRequest = Request.Builder()
                    .url(validUrl.normalizedUrl)
                    .header("Range", "bytes=0-0")
                    .get()
                    .build()
                okHttpClient.newCall(rangeRequest).execute()
            } else {
                response
            }

            finalResponse.use { res ->
                if (!res.isSuccessful) {
                    return InspectionResult.UnsupportedLink(
                        platform = validUrl.platform,
                        sourceUrl = validUrl.normalizedUrl,
                        host = validUrl.host,
                        title = "Link on ${validUrl.host}",
                        reason = "Server responded with HTTP ${res.code}. Direct download is unavailable; open the original link in your browser."
                    )
                }

                val rawContentType = res.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
                val finalUrl = res.request.url.toString()
                val fileName = deriveFileName(
                    contentDisposition = res.header("Content-Disposition"),
                    url = finalUrl,
                    mimeType = rawContentType
                )

                val isVideoMime = rawContentType.startsWith("video/")
                val isBinaryVideo = rawContentType == "application/octet-stream" && hasVideoExtension(fileName)

                if (!isVideoMime && !isBinaryVideo) {
                    return InspectionResult.UnsupportedLink(
                        platform = VideoPlatform.OTHER_WEB,
                        sourceUrl = finalUrl,
                        host = validUrl.host,
                        title = "Web Page (${validUrl.host})",
                        reason = "This URL serves '${rawContentType.ifEmpty { "web content" }}' rather than a direct permitted video file. Open the original page instead."
                    )
                }

                val contentRangeTotal = res.header("Content-Range")
                    ?.substringAfter('/', "")
                    ?.toLongOrNull()
                val contentLength = contentRangeTotal ?: res.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = res.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                val mimeType = if (isVideoMime) rawContentType else "video/mp4"

                InspectionResult.OfficialPreview(
                    platform = VideoPlatform.DIRECT_MEDIA,
                    sourceUrl = finalUrl,
                    host = Uri.parse(finalUrl).host ?: validUrl.host,
                    title = fileName,
                    authorName = Uri.parse(finalUrl).host ?: validUrl.host,
                    authorUrl = null,
                    thumbnailUrl = null,
                    providerLabel = "Verified Direct Media (${mimeType.substringAfter('/').uppercase(Locale.US)})",
                    policySummary = "Direct media stream verified via official HTTP headers. Confirm ownership or download permission below to save this video.",
                    isDownloadPermitted = true,
                    directMediaInfo = DirectMediaInfo(
                        fileName = fileName,
                        mimeType = mimeType,
                        contentLengthBytes = contentLength,
                        supportsRange = acceptRanges
                    )
                )
            }
        } catch (e: IOException) {
            InspectionResult.Error("Unable to reach server: ${e.localizedMessage ?: "Check your internet connection."}")
        }
    }

    private fun deriveFileName(contentDisposition: String?, url: String, mimeType: String): String {
        if (!contentDisposition.isNullOrBlank()) {
            val match = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";]+)\"?", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            val extracted = match?.groupValues?.getOrNull(1)?.trim()
            if (!extracted.isNullOrBlank()) {
                return sanitizeFileName(extracted)
            }
        }

        val lastSegment = Uri.parse(url).lastPathSegment?.takeIf { it.isNotBlank() }
        if (!lastSegment.isNullOrBlank() && lastSegment.contains('.')) {
            return sanitizeFileName(lastSegment)
        }

        val ext = when (mimeType) {
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/3gpp" -> "3gp"
            else -> "mp4"
        }
        return "prime_video_${System.currentTimeMillis()}.$ext"
    }

    private fun hasVideoExtension(fileName: String): Boolean {
        val lower = fileName.lowercase(Locale.US)
        return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mov") ||
            lower.endsWith(".m4v") || lower.endsWith(".3gp")
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
    }
}
