package com.dropsave.app.engine

import android.content.Context
import android.webkit.CookieManager
import java.io.File

object CookieHelper {
    private const val PREF_NAME = "dropsave_prefs"
    private const val KEY_IG_COOKIE_HEADER = "ig_cookie_header"
    private const val COOKIE_FILE_NAME = "ig_cookies.txt"

    fun getCookieFile(context: Context): File = File(context.filesDir, COOKIE_FILE_NAME)

    fun hasInstagramCookies(context: Context): Boolean {
        val file = getCookieFile(context)
        return file.exists() && file.length() > 40 && getCookieHeader(context).contains("sessionid")
    }

    fun getCookieHeader(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_IG_COOKIE_HEADER, "")
            .orEmpty()
    }

    fun syncFromWebView(context: Context): Boolean {
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookieMap = linkedMapOf<String, String>()
        listOf("https://www.instagram.com", "https://instagram.com", "https://m.instagram.com").forEach { url ->
            cm.getCookie(url).orEmpty().split(";").forEach { part ->
                val trimmed = part.trim()
                val eqIdx = trimmed.indexOf('=')
                if (eqIdx > 0) {
                    val name = trimmed.substring(0, eqIdx).trim()
                    val value = trimmed.substring(eqIdx + 1).trim()
                    if (name.isNotEmpty()) cookieMap[name] = value
                }
            }
        }
        if (cookieMap.isEmpty()) return false

        val raw = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_IG_COOKIE_HEADER, raw)
            .apply()

        val expiry = (System.currentTimeMillis() / 1000L) + 365L * 24L * 3600L
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        cookieMap.forEach { (name, value) ->
            sb.append(".instagram.com\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
        }
        getCookieFile(context).writeText(sb.toString())
        return cookieMap.containsKey("sessionid")
    }

    fun clearInstagramCookies(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_IG_COOKIE_HEADER)
            .apply()
        getCookieFile(context).delete()
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }
}
