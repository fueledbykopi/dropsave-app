package com.dropsave.app.engine

import androidx.compose.ui.graphics.Color

enum class SocialPlatform(
    val displayName: String,
    val accentColor: Color,
    val shortTag: String,
    val folderSlug: String
) {
    TIKTOK("TikTok", Color(0xFFFF2D55), "TT", "TikTok"),
    INSTAGRAM("Instagram", Color(0xFFE1306C), "IG", "Instagram"),
    X("X / Twitter", Color(0xFF1D9BF0), "X", "Twitter_X"),
    YOUTUBE("YouTube", Color(0xFFFF3B30), "YT", "YouTube"),
    FACEBOOK("Facebook", Color(0xFF1877F2), "FB", "Facebook"),
    THREADS("Threads", Color(0xFF636366), "TH", "Threads"),
    REDDIT("Reddit", Color(0xFFFF5700), "RD", "Reddit"),
    PINTEREST("Pinterest", Color(0xFFE60023), "PI", "Pinterest"),
    TWITCH("Twitch", Color(0xFF9146FF), "TW", "Twitch"),
    OTHER("Video Link", Color(0xFF007AFF), "WEB", "Lainnya");

    companion object {
        private val URL_REGEX = Regex("(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)", RegexOption.IGNORE_CASE)
        private val IG_SHORTCODE_REGEX = Regex(
            "(?:instagram\\.com|instagr\\.am)/(?:[^/]+/)?(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)",
            RegexOption.IGNORE_CASE
        )

        fun extractFirstUrl(input: String): String? {
            return extractAllUrls(input).firstOrNull()
        }

        fun extractAllUrls(input: String): List<String> {
            return URL_REGEX.findAll(input)
                .map { it.value.trimEnd('.', ',', ';', ')', ']', '"', '\'') }
                .map { normalizeUrl(it) }
                .distinct()
                .toList()
        }

        fun normalizeUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            val lower = trimmed.lowercase()
            if ("instagram.com" in lower || "instagr.am" in lower) {
                val match = IG_SHORTCODE_REGEX.find(trimmed)
                if (match != null) {
                    val shortcode = match.groupValues[1]
                    val isReel = "/reel" in lower
                    val pathType = if (isReel) "reel" else "p"
                    return "https://www.instagram.com/$pathType/$shortcode/"
                }
            }
            return trimmed
        }

        fun extractInstagramShortcode(rawUrl: String): String? {
            return IG_SHORTCODE_REGEX.find(rawUrl)?.groupValues?.getOrNull(1)
        }

        fun detect(rawUrl: String): SocialPlatform {
            val lower = rawUrl.lowercase()
            return when {
                "tiktok.com" in lower -> TIKTOK
                "instagram.com" in lower || "instagr.am" in lower -> INSTAGRAM
                "x.com" in lower || "twitter.com" in lower || "t.co/" in lower -> X
                "youtube.com" in lower || "youtu.be" in lower -> YOUTUBE
                "facebook.com" in lower || "fb.watch" in lower || "fb.com" in lower -> FACEBOOK
                "threads.net" in lower || "threads.com" in lower -> THREADS
                "reddit.com" in lower || "redd.it" in lower -> REDDIT
                "pinterest." in lower || "pin.it" in lower -> PINTEREST
                "twitch.tv" in lower -> TWITCH
                else -> OTHER
            }
        }
    }
}

enum class DownloadQuality(
    val label: String,
    val isAudioOnly: Boolean = false,
    val targetShortSide: Int? = null,
    val targetFps: Int? = null,
    val crf: Int = 28,
    val audioBitrate: String = "32k"
) {
    BEST("Asli"),
    HD_720("720p"),
    SD_480("480p", targetShortSide = 480, targetFps = 15, crf = 28, audioBitrate = "32k"),
    LOW_360("360p", targetShortSide = 360, targetFps = 12, crf = 32, audioBitrate = "24k"),
    AUDIO_MP3("MP3", isAudioOnly = true)
}

data class MediaPreview(
    val url: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val durationSeconds: Int,
    val platform: SocialPlatform,
    val directVideoUrl: String? = null
)

data class SavedMediaItem(
    val id: Long,
    val contentUri: android.net.Uri,
    val title: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val isAudio: Boolean,
    val mimeType: String,
    val folderLabel: String = "DropSave"
)

enum class BatchItemStatus { QUEUED, DOWNLOADING, DONE, FAILED }

data class BatchDownloadItem(
    val id: String,
    val url: String,
    val platform: SocialPlatform,
    val status: BatchItemStatus = BatchItemStatus.QUEUED,
    val progress: Float = 0f,
    val methodUsed: String = "",
    val error: String? = null,
    val preview: MediaPreview? = null,
    val savedItem: SavedMediaItem? = null
)
