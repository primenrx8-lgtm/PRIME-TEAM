package com.example.domain

import com.example.data.local.VideoPlatform
import java.net.URI
import java.util.Locale

enum class InvalidUrlReason {
    EMPTY,
    INSECURE_HTTP,
    MALFORMED
}

sealed interface UrlValidationResult {
    data class Valid(
        val normalizedUrl: String,
        val host: String,
        val platform: VideoPlatform,
        val subLabel: String?
    ) : UrlValidationResult

    data class Invalid(val reason: InvalidUrlReason) : UrlValidationResult
}

object UrlClassifier {

    private val videoExtensions = setOf(".mp4", ".webm", ".mov", ".m4v", ".3gp")

    fun classify(rawInput: String): UrlValidationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Invalid(InvalidUrlReason.EMPTY)
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return UrlValidationResult.Invalid(InvalidUrlReason.MALFORMED)
        }

        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme == "http") {
            return UrlValidationResult.Invalid(InvalidUrlReason.INSECURE_HTTP)
        }
        if (scheme != "https") {
            return UrlValidationResult.Invalid(InvalidUrlReason.MALFORMED)
        }

        val host = uri.host?.lowercase(Locale.US)?.trim()
        if (host.isNullOrEmpty() || !host.contains('.')) {
            return UrlValidationResult.Invalid(InvalidUrlReason.MALFORMED)
        }

        val path = uri.path?.lowercase(Locale.US).orEmpty()

        val (platform, subLabel) = when {
            isYouTubeHost(host) -> {
                val label = when {
                    path.contains("/shorts/") -> "YouTube Shorts"
                    path.contains("/live/") -> "YouTube Live"
                    host == "music.youtube.com" -> "YouTube Music"
                    else -> "YouTube Video"
                }
                VideoPlatform.YOUTUBE to label
            }
            isTikTokHost(host) -> {
                val label = when {
                    host.startsWith("vm.") || host.startsWith("vt.") -> "TikTok Short Link"
                    path.contains("/video/") -> "TikTok Video"
                    else -> "TikTok Link"
                }
                VideoPlatform.TIKTOK to label
            }
            isFacebookHost(host) -> {
                val label = when {
                    path.contains("/reel/") || path.contains("/reels/") -> "Facebook Reel"
                    path.contains("/watch") || host == "fb.watch" -> "Facebook Watch"
                    else -> "Facebook Video"
                }
                VideoPlatform.FACEBOOK to label
            }
            videoExtensions.any { path.endsWith(it) } -> {
                val ext = videoExtensions.first { path.endsWith(it) }.removePrefix(".").uppercase(Locale.US)
                VideoPlatform.DIRECT_MEDIA to "Direct $ext Stream"
            }
            else -> VideoPlatform.OTHER_WEB to "External Web Link"
        }

        return UrlValidationResult.Valid(
            normalizedUrl = trimmed,
            host = host,
            platform = platform,
            subLabel = subLabel
        )
    }

    private fun isYouTubeHost(host: String): Boolean {
        return host == "youtu.be" ||
            host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" ||
            host.endsWith(".youtube-nocookie.com")
    }

    private fun isTikTokHost(host: String): Boolean {
        return host == "tiktok.com" || host.endsWith(".tiktok.com")
    }

    private fun isFacebookHost(host: String): Boolean {
        return host == "facebook.com" ||
            host.endsWith(".facebook.com") ||
            host == "fb.watch" ||
            host == "fb.com" ||
            host.endsWith(".fb.com")
    }
}
