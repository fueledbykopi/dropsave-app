package com.dropsave.app.engine

import androidx.compose.ui.graphics.Color

enum class SocialPlatform(
    val displayName: String,
    val accentColor: Color,
    val shortTag: String
) {
    TIKTOK("TikTok", Color(0xFFFF2D55), "TT"),
    INSTAGRAM("Instagram", Color(0xFFE1306C), "IG"),
    X("X / Twitter", Color(0xFF1D9BF0), "X"),
    YOUTUBE("YouTube", Color(0xFFFF3B30), "YT"),
    FACEBOOK("Facebook", Color(0xFF1877F2), "FB"),
    THREADS("Threads", Color(0xFF636366), "TH"),
    REDDIT("Reddit", Color(0xFFFF5700), "RD"),
    PINTEREST("Pinterest", Color(0xFFE60023), "PI"),
    TWITCH("Twitch", Color(0xFF9146FF), "TW"),
    OTHER("Video Link", Color(0xFF007AFF), "WEB");

    companion object {
        private val URL_REGEX = Regex("(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)", RegexOption.IGNORE_CASE)

        fun extractFirstUrl(input: String): String? {
            return URL_REGEX.find(input.trim())?.value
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
    val isAudioOnly: Boolean = false
) {
    BEST("Terbaik"),
    HD_1080("1080p"),
    HD_720("720p"),
    AUDIO_MP3("MP3", isAudioOnly = true)
}

data class MediaPreview(
    val url: String,
    val title: String,
    val uploader: String,
    val thumbnailUrl: String?,
    val durationSeconds: Int,
    val platform: SocialPlatform
)

data class SavedMediaItem(
    val id: Long,
    val contentUri: android.net.Uri,
    val title: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val isAudio: Boolean,
    val mimeType: String
)
