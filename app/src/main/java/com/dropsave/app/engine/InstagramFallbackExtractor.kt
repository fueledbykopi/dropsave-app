package com.dropsave.app.engine

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class ExtractedMedia(
    val videoUrl: String,
    val thumbnailUrl: String?,
    val title: String,
    val uploader: String,
    val methodLabel: String
)

object InstagramFallbackExtractor {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val BOT_UA =
        "Mozilla/5.0 (compatible; Discordbot/2.0; +https://discordapp.com)"

    fun resolveRedirects(rawUrl: String): String {
        return try {
            var current = rawUrl
            repeat(5) {
                val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", MOBILE_UA)
                }
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (code in 300..399 && !location.isNullOrBlank()) {
                    current = if (location.startsWith("http")) location else URL(URL(current), location).toString()
                } else {
                    return SocialPlatform.normalizeUrl(current)
                }
            }
            SocialPlatform.normalizeUrl(current)
        } catch (_: Exception) {
            SocialPlatform.normalizeUrl(rawUrl)
        }
    }

    /**
     * Mencoba beberapa metode alternatif untuk Instagram (dan preview) secara berurutan:
     * 1. Instagram Embed Captioned (/embed/captioned/)
     * 2. Instagram GraphQL Public API (xdt_shortcode_media)
     * 3. Instagram Direct HTML + Cookies (jika login)
     * 4. Embed Mirror Fallback (ddinstagram / vxinstagram / kkinstagram)
     */
    fun extractAllStrategies(context: Context, rawUrl: String): ExtractedMedia? {
        val resolved = resolveRedirects(rawUrl)
        val shortcode = SocialPlatform.extractInstagramShortcode(resolved) ?: return null
        val cookieHeader = CookieHelper.getCookieHeader(context)

        // Strategy A: Instagram Embed Captioned
        tryEmbedEndpoint(shortcode, cookieHeader)?.let { return it }

        // Strategy B: Instagram GraphQL Public Query
        tryGraphQlEndpoint(shortcode, cookieHeader)?.let { return it }

        // Strategy C: Direct Web Page HTML (with cookies if available)
        tryDirectHtml(resolved, shortcode, cookieHeader)?.let { return it }

        // Strategy D: Embed Mirrors (ddinstagram / vxinstagram / kkinstagram)
        for (mirrorHost in listOf("ddinstagram.com", "vxinstagram.com", "kkinstagram.com")) {
            tryMirrorHost(mirrorHost, shortcode)?.let { return it }
        }

        return null
    }

    /**
     * Ambil preview thumbnail cepat tanpa harus lewat yt-dlp (sangat membantu saat IG dibatasi).
     */
    fun fetchFastPreview(context: Context, rawUrl: String): MediaPreview? {
        val platform = SocialPlatform.detect(rawUrl)
        if (platform == SocialPlatform.INSTAGRAM) {
            val extracted = extractAllStrategies(context, rawUrl)
            if (extracted != null) {
                return MediaPreview(
                    url = rawUrl,
                    title = extracted.title,
                    uploader = extracted.uploader,
                    thumbnailUrl = extracted.thumbnailUrl,
                    durationSeconds = 0,
                    platform = SocialPlatform.INSTAGRAM,
                    directVideoUrl = extracted.videoUrl
                )
            }
            // Minimal thumbnail scrape from embed/mirror even if video URL wasn't found
            val resolved = resolveRedirects(rawUrl)
            val shortcode = SocialPlatform.extractInstagramShortcode(resolved)
            if (shortcode != null) {
                val html = httpGet("https://www.instagram.com/p/$shortcode/embed/captioned/", DESKTOP_UA, CookieHelper.getCookieHeader(context))
                if (!html.isNullOrBlank()) {
                    val thumb = extractFirstMatch(html, Regex("\"display_url\"\\s*:\\s*\"([^\"]+)\""))
                        ?: extractMetaTag(html, "og:image")
                    if (!thumb.isNullOrBlank()) {
                        return MediaPreview(
                            url = resolved,
                            title = "Instagram Reel $shortcode",
                            uploader = "Instagram",
                            thumbnailUrl = unescapeUrl(thumb),
                            durationSeconds = 0,
                            platform = SocialPlatform.INSTAGRAM
                        )
                    }
                }
            }
            return null
        }

        // Generic OpenGraph preview for TikTok/FB/X/YouTube/etc.
        val html = httpGet(rawUrl, DESKTOP_UA, "") ?: return null
        val ogImage = extractMetaTag(html, "og:image")
        val ogTitle = extractMetaTag(html, "og:title")
        if (!ogImage.isNullOrBlank() || !ogTitle.isNullOrBlank()) {
            return MediaPreview(
                url = rawUrl,
                title = decodeHtml(ogTitle ?: "Video ${platform.displayName}"),
                uploader = platform.displayName,
                thumbnailUrl = ogImage?.let { decodeHtml(it) },
                durationSeconds = 0,
                platform = platform
            )
        }
        return null
    }

    private fun tryEmbedEndpoint(shortcode: String, cookieHeader: String): ExtractedMedia? {
        val urls = listOf(
            "https://www.instagram.com/reel/$shortcode/embed/captioned/",
            "https://www.instagram.com/p/$shortcode/embed/captioned/"
        )
        for (embedUrl in urls) {
            val html = httpGet(
                url = embedUrl,
                userAgent = DESKTOP_UA,
                cookieHeader = cookieHeader,
                extraHeaders = mapOf(
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "en-US,en;q=0.9",
                    "Sec-Fetch-Mode" to "navigate"
                )
            ) ?: continue

            val videoUrl = extractFirstMatch(html, Regex("\"video_url\"\\s*:\\s*\"([^\"]+)\""))
                ?: extractFirstMatch(html, Regex("\\\\\"video_url\\\\\"\\s*:\\s*\\\\\"([^\\\\\"]+)\\\\\""))
                ?: extractFirstMatch(html, Regex("<video[^>]+src=\"([^\"]+)\""))
            if (!videoUrl.isNullOrBlank()) {
                val thumb = extractFirstMatch(html, Regex("\"display_url\"\\s*:\\s*\"([^\"]+)\""))
                    ?: extractFirstMatch(html, Regex("\\\\\"display_url\\\\\"\\s*:\\s*\\\\\"([^\\\\\"]+)\\\\\""))
                    ?: extractMetaTag(html, "og:image")
                val user = extractFirstMatch(html, Regex("\"username\"\\s*:\\s*\"([^\"]+)\""))
                    ?: "Instagram"
                return ExtractedMedia(
                    videoUrl = unescapeUrl(videoUrl),
                    thumbnailUrl = thumb?.let { unescapeUrl(it) },
                    title = "IG_${user}_$shortcode",
                    uploader = "@$user",
                    methodLabel = "IG Embed"
                )
            }
        }
        return null
    }

    private fun tryGraphQlEndpoint(shortcode: String, cookieHeader: String): ExtractedMedia? {
        val docIds = listOf("8845758582119845", "10015901848480474")
        val variables = JSONObject().apply {
            put("shortcode", shortcode)
            put("fetch_tagged_user_count", JSONObject.NULL)
            put("hoisted_comment_id", JSONObject.NULL)
            put("hoisted_reply_id", JSONObject.NULL)
        }.toString()

        for (docId in docIds) {
            try {
                val body = "variables=${URLEncoder.encode(variables, "UTF-8")}&doc_id=$docId"
                val conn = (URL("https://www.instagram.com/graphql/query").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("User-Agent", DESKTOP_UA)
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("X-IG-App-ID", "936619743392459")
                    setRequestProperty("X-ASBD-ID", "129477")
                    setRequestProperty("X-FB-LSD", "AVqbxe3J_YA")
                    setRequestProperty("Referer", "https://www.instagram.com/reel/$shortcode/")
                    if (cookieHeader.isNotBlank()) {
                        setRequestProperty("Cookie", cookieHeader)
                    }
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val videoUrl = extractFirstMatch(text, Regex("\"video_url\"\\s*:\\s*\"([^\"]+)\""))
                    if (!videoUrl.isNullOrBlank()) {
                        val thumb = extractFirstMatch(text, Regex("\"display_url\"\\s*:\\s*\"([^\"]+)\""))
                            ?: extractFirstMatch(text, Regex("\"thumbnail_src\"\\s*:\\s*\"([^\"]+)\""))
                        val user = extractFirstMatch(text, Regex("\"username\"\\s*:\\s*\"([^\"]+)\""))
                            ?: "Instagram"
                        return ExtractedMedia(
                            videoUrl = unescapeUrl(videoUrl),
                            thumbnailUrl = thumb?.let { unescapeUrl(it) },
                            title = "IG_${user}_$shortcode",
                            uploader = "@$user",
                            methodLabel = "IG GraphQL"
                        )
                    }
                } else {
                    conn.disconnect()
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun tryDirectHtml(url: String, shortcode: String, cookieHeader: String): ExtractedMedia? {
        val html = httpGet(
            url = url,
            userAgent = MOBILE_UA,
            cookieHeader = cookieHeader,
            extraHeaders = mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Referer" to "https://www.instagram.com/"
            )
        ) ?: return null

        val videoUrl = extractMetaTag(html, "og:video")
            ?: extractMetaTag(html, "og:video:secure_url")
            ?: extractFirstMatch(html, Regex("\"video_url\"\\s*:\\s*\"([^\"]+)\""))
        if (!videoUrl.isNullOrBlank()) {
            val thumb = extractMetaTag(html, "og:image")
                ?: extractFirstMatch(html, Regex("\"display_url\"\\s*:\\s*\"([^\"]+)\""))
            return ExtractedMedia(
                videoUrl = unescapeUrl(videoUrl),
                thumbnailUrl = thumb?.let { unescapeUrl(it) },
                title = "IG_$shortcode",
                uploader = "Instagram",
                methodLabel = if (cookieHeader.isNotBlank()) "IG Session" else "IG Direct"
            )
        }
        return null
    }

    private fun tryMirrorHost(host: String, shortcode: String): ExtractedMedia? {
        val mirrorUrl = "https://$host/reel/$shortcode/"
        val html = httpGet(mirrorUrl, BOT_UA, "") ?: return null

        val rawVideo = extractMetaTag(html, "og:video")
            ?: extractMetaTag(html, "og:video:secure_url")
            ?: extractMetaTag(html, "twitter:player:stream")
        if (!rawVideo.isNullOrBlank()) {
            val resolvedVideo = if (rawVideo.startsWith("/")) "https://$host$rawVideo" else rawVideo
            val thumb = extractMetaTag(html, "og:image")?.let {
                if (it.startsWith("/")) "https://$host$it" else it
            }
            val title = decodeHtml(extractMetaTag(html, "og:title") ?: "IG_$shortcode")
            return ExtractedMedia(
                videoUrl = decodeHtml(resolvedVideo),
                thumbnailUrl = thumb?.let { decodeHtml(it) },
                title = title.take(60),
                uploader = "Instagram",
                methodLabel = "Mirror ($host)"
            )
        }
        return null
    }

    fun downloadDirectStream(
        videoUrl: String,
        destFile: File,
        cookieHeader: String,
        customUserAgent: String? = null,
        onProgress: (Float) -> Unit
    ): File {
        var currentUrl = videoUrl
        var conn: HttpURLConnection? = null
        val ua = customUserAgent?.takeIf { it.isNotBlank() } ?: DESKTOP_UA
        repeat(6) {
            val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Referer", "https://snapsave.app/")
                if (cookieHeader.isNotBlank()) {
                    setRequestProperty("Cookie", cookieHeader)
                }
            }
            val code = c.responseCode
            val loc = c.getHeaderField("Location")
            if (code in 300..399 && !loc.isNullOrBlank()) {
                c.disconnect()
                currentUrl = if (loc.startsWith("http")) loc else URL(URL(currentUrl), loc).toString()
            } else {
                conn = c
                return@repeat
            }
        }

        val activeConn = conn ?: throw IllegalStateException("Gagal membuka stream video.")
        try {
            if (activeConn.responseCode !in 200..299) {
                throw IllegalStateException("Server menolak unduhan (HTTP ${activeConn.responseCode}).")
            }
            val contentType = activeConn.contentType.orEmpty().lowercase()
            if ("text/html" in contentType) {
                throw IllegalStateException("Link mengembalikan halaman HTML, bukan file video.")
            }

            val totalBytes = activeConn.contentLengthLong
            var downloaded = 0L
            val buffer = ByteArray(32 * 1024)
            activeConn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            onProgress(((downloaded.toFloat() / totalBytes.toFloat()) * 100f).coerceIn(0f, 100f))
                        }
                    }
                }
            }
            if (destFile.length() < 10_000L) {
                throw IllegalStateException("File video terlalu kecil / rusak.")
            }
            onProgress(100f)
            return destFile
        } finally {
            activeConn.disconnect()
        }
    }

    private fun httpGet(
        url: String,
        userAgent: String,
        cookieHeader: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                if (cookieHeader.isNotBlank()) {
                    setRequestProperty("Cookie", cookieHeader)
                }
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

    private fun extractMetaTag(html: String, property: String): String? {
        val p1 = Regex(
            "<meta[^>]+(?:property|name)=[\"']${Regex.escape(property)}[\"'][^>]+content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        )
        val p2 = Regex(
            "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']${Regex.escape(property)}[\"']",
            RegexOption.IGNORE_CASE
        )
        return p1.find(html)?.groupValues?.getOrNull(1)
            ?: p2.find(html)?.groupValues?.getOrNull(1)
    }

    private fun extractFirstMatch(text: String, regex: Regex): String? {
        return regex.find(text)?.groupValues?.getOrNull(1)
    }

    private fun unescapeUrl(raw: String): String {
        return decodeHtml(
            raw.replace("\\u0026", "&")
                .replace("\\u0025", "%")
                .replace("\\/", "/")
                .replace("\\\\", "\\")
        )
    }

    private fun decodeHtml(raw: String): String {
        return raw.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
