package com.dropsave.app.engine

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class NativeExtractedStream(
    val mediaUrl: String,
    val title: String,
    val isAudio: Boolean,
    val methodLabel: String,
    val referer: String? = null
)

/**
 * 100% Pure Native HTTP extractor for TikTok, Instagram, X/Twitter, Facebook, Reddit, Threads & Pinterest.
 * Zero Python, zero FFmpeg, < 1 MB RAM.
 */
object NativeSocialExtractor {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun extract(context: Context, rawUrl: String, platform: SocialPlatform, quality: DownloadQuality): NativeExtractedStream? {
        return when (platform) {
            SocialPlatform.INSTAGRAM -> extractInstagram(context, rawUrl)
            SocialPlatform.TIKTOK -> extractTikTok(rawUrl, quality)
            SocialPlatform.X -> extractTwitterX(rawUrl, quality)
            SocialPlatform.FACEBOOK -> extractFacebook(rawUrl, quality)
            SocialPlatform.REDDIT -> extractReddit(rawUrl)
            else -> extractGenericOpenGraph(rawUrl, platform)
        }
    }

    private fun extractInstagram(context: Context, rawUrl: String): NativeExtractedStream? {
        val ig = InstagramFallbackExtractor.extractAllStrategies(context, rawUrl) ?: return null
        return NativeExtractedStream(
            mediaUrl = ig.videoUrl,
            title = ig.title,
            isAudio = false,
            methodLabel = ig.methodLabel,
            referer = "https://www.instagram.com/"
        )
    }

    private fun extractTikTok(rawUrl: String, quality: DownloadQuality): NativeExtractedStream? {
        val encoded = URLEncoder.encode(rawUrl, "UTF-8")
        val apiUrl = "https://www.tikwm.com/api/?url=$encoded&hd=1"
        val jsonStr = httpGet(apiUrl) ?: return null
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        if (root.optInt("code", -1) != 0) return null
        val data = root.optJSONObject("data") ?: return null

        val id = data.optString("id").ifBlank { System.currentTimeMillis().toString() }
        val author = data.optJSONObject("author")?.optString("unique_id").orEmpty()
        val title = if (author.isNotBlank()) "TikTok_${author}_$id" else "TikTok_$id"

        if (quality.isAudioOnly) {
            val music = data.optString("music").takeIf { it.startsWith("http") }
                ?: data.optJSONObject("music_info")?.optString("play")?.takeIf { it.startsWith("http") }
            if (music != null) {
                return NativeExtractedStream(
                    mediaUrl = music,
                    title = title,
                    isAudio = true,
                    methodLabel = "TikWM Audio"
                )
            }
        }

        val hdUrl = data.optString("hdplay").takeIf { it.startsWith("http") }
        val sdUrl = data.optString("play").takeIf { it.startsWith("http") }
        val chosen = if (quality == DownloadQuality.SD) (sdUrl ?: hdUrl) else (hdUrl ?: sdUrl)
        if (chosen != null) {
            return NativeExtractedStream(
                mediaUrl = chosen,
                title = title,
                isAudio = false,
                methodLabel = if (chosen == hdUrl) "TikWM HD" else "TikWM No-WM"
            )
        }
        return null
    }

    private fun extractTwitterX(rawUrl: String, quality: DownloadQuality): NativeExtractedStream? {
        val resolved = InstagramFallbackExtractor.resolveRedirects(rawUrl)
        val tweetId = SocialPlatform.extractTweetId(resolved) ?: return null
        val jsonStr = httpGet("https://api.fxtwitter.com/status/$tweetId") ?: return null
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val tweet = root.optJSONObject("tweet") ?: return null
        val author = tweet.optJSONObject("author")?.optString("screen_name").orEmpty()
        val videos = tweet.optJSONObject("media")?.optJSONArray("videos") ?: return null
        if (videos.length() == 0) return null

        val v0 = videos.getJSONObject(0)
        var bestUrl = v0.optString("url")
        val variants = v0.optJSONArray("variants")
        if (variants != null && variants.length() > 0) {
            val mp4s = mutableListOf<Pair<Int, String>>()
            for (i in 0 until variants.length()) {
                val item = variants.getJSONObject(i)
                val u = item.optString("url")
                if (u.contains(".mp4")) {
                    mp4s.add(item.optInt("bitrate", 0) to u)
                }
            }
            if (mp4s.isNotEmpty()) {
                bestUrl = if (quality == DownloadQuality.SD) {
                    mp4s.minByOrNull { it.first }?.second ?: bestUrl
                } else {
                    mp4s.maxByOrNull { it.first }?.second ?: bestUrl
                }
            }
        }

        if (bestUrl.startsWith("http")) {
            val title = if (author.isNotBlank()) "X_${author}_$tweetId" else "X_$tweetId"
            return NativeExtractedStream(
                mediaUrl = bestUrl,
                title = title,
                isAudio = false,
                methodLabel = "FxTwitter HD"
            )
        }
        return null
    }

    private fun extractFacebook(rawUrl: String, quality: DownloadQuality): NativeExtractedStream? {
        val resolved = InstagramFallbackExtractor.resolveRedirects(rawUrl)
        val html = httpGet(
            resolved,
            extraHeaders = mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Sec-Fetch-Mode" to "navigate"
            )
        ) ?: return null

        val hd = findFirst(html, Regex("\"playable_url_quality_hd\"\\s*:\\s*\"([^\"]+)\""))
            ?: findFirst(html, Regex("\"browser_native_hd_url\"\\s*:\\s*\"([^\"]+)\""))
        val sd = findFirst(html, Regex("\"playable_url\"\\s*:\\s*\"([^\"]+)\""))
            ?: findFirst(html, Regex("\"browser_native_sd_url\"\\s*:\\s*\"([^\"]+)\""))
            ?: findMeta(html, "og:video")

        val chosen = if (quality == DownloadQuality.SD) (sd ?: hd) else (hd ?: sd)
        if (!chosen.isNullOrBlank()) {
            val clean = unescape(chosen)
            if (clean.startsWith("http")) {
                return NativeExtractedStream(
                    mediaUrl = clean,
                    title = "Facebook_${System.currentTimeMillis()}",
                    isAudio = false,
                    methodLabel = if (chosen == hd) "FB Direct HD" else "FB Direct",
                    referer = "https://www.facebook.com/"
                )
            }
        }
        return null
    }

    private fun extractReddit(rawUrl: String): NativeExtractedStream? {
        val resolved = InstagramFallbackExtractor.resolveRedirects(rawUrl).substringBefore("?").trimEnd('/')
        val jsonStr = httpGet("$resolved.json") ?: return null
        val fallbackUrl = findFirst(jsonStr, Regex("\"fallback_url\"\\s*:\\s*\"([^\"]+)\"")) ?: return null
        val clean = unescape(fallbackUrl)
        if (clean.startsWith("http")) {
            return NativeExtractedStream(
                mediaUrl = clean,
                title = "Reddit_${System.currentTimeMillis()}",
                isAudio = false,
                methodLabel = "Reddit Direct"
            )
        }
        return null
    }

    private fun extractGenericOpenGraph(rawUrl: String, platform: SocialPlatform): NativeExtractedStream? {
        val html = httpGet(rawUrl) ?: return null
        val video = findMeta(html, "og:video:secure_url")
            ?: findMeta(html, "og:video")
            ?: findFirst(html, Regex("\"video_url\"\\s*:\\s*\"([^\"]+)\""))
            ?: findFirst(html, Regex("(https://[^\"'\\s]+\\.mp4[^\"'\\s]*)"))
        if (!video.isNullOrBlank()) {
            val clean = unescape(video)
            if (clean.startsWith("http")) {
                return NativeExtractedStream(
                    mediaUrl = clean,
                    title = "${platform.folderSlug}_${System.currentTimeMillis()}",
                    isAudio = false,
                    methodLabel = "${platform.displayName} Direct"
                )
            }
        }
        return null
    }

    private fun httpGet(url: String, extraHeaders: Map<String, String> = emptyMap()): String? {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", DESKTOP_UA)
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            val text = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
            conn.disconnect()
            text
        } catch (_: Exception) {
            null
        }
    }

    private fun findFirst(text: String, regex: Regex): String? {
        return regex.find(text)?.groupValues?.getOrNull(1)
    }

    private fun findMeta(html: String, prop: String): String? {
        val p1 = Regex("<meta[^>]+(?:property|name)=[\"']${Regex.escape(prop)}[\"'][^>]+content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        val p2 = Regex("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']${Regex.escape(prop)}[\"']", RegexOption.IGNORE_CASE)
        return p1.find(html)?.groupValues?.getOrNull(1) ?: p2.find(html)?.groupValues?.getOrNull(1)
    }

    private fun unescape(raw: String): String {
        return raw.replace("\\u0026", "&")
            .replace("\\u0025", "%")
            .replace("\\/", "/")
            .replace("\\\\", "\\")
            .replace("&amp;", "&")
    }
}
