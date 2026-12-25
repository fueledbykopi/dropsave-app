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
        val raw = cm.getCookie("https://www.instagram.com").orEmpty()
        if (raw.isBlank()) return false

        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_IG_COOKIE_HEADER, raw)
            .apply()

        val expiry = (System.currentTimeMillis() / 1000L) + 365L * 24L * 3600L
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        raw.split(";").forEach { part ->
            val trimmed = part.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val name = trimmed.substring(0, eqIdx).trim()
                val value = trimmed.substring(eqIdx + 1).trim()
                if (name.isNotEmpty()) {
                    sb.append(".instagram.com\tTRUE\t/\tTRUE\t$expiry\t$name\t$value\n")
                }
            }
        }
        getCookieFile(context).writeText(sb.toString())
        return raw.contains("sessionid")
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
