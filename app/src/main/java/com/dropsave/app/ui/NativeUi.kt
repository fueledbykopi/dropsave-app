package com.dropsave.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsetsController
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

data class NativePalette(
    val isDark: Boolean,
    val bg: Int,
    val surface: Int,
    val surfaceElevated: Int,
    val pill: Int,
    val divider: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textTertiary: Int,
    val accent: Int,
    val accentSoft: Int,
    val igPink: Int,
    val igPinkSoft: Int,
    val success: Int,
    val successSoft: Int,
    val danger: Int,
    val dangerSoft: Int
)

object NativeUi {

    fun palette(context: Context): NativePalette {
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (isDark) {
            NativePalette(
                isDark = true,
                bg = 0xFF0B0C10.toInt(),
                surface = 0xFF15171E.toInt(),
                surfaceElevated = 0xFF1D2029.toInt(),
                pill = 0xFF232734.toInt(),
                divider = 0xFF2A2E3B.toInt(),
                textPrimary = 0xFFF5F6FA.toInt(),
                textSecondary = 0xFF9EA4B8.toInt(),
                textTertiary = 0xFF6B7285.toInt(),
                accent = 0xFF0A84FF.toInt(),
                accentSoft = 0x260A84FF,
                igPink = 0xFFE1306C.toInt(),
                igPinkSoft = 0x28E1306C,
                success = 0xFF30D158.toInt(),
                successSoft = 0x2430D158,
                danger = 0xFFFF453A.toInt(),
                dangerSoft = 0x26FF453A
            )
        } else {
            NativePalette(
                isDark = false,
                bg = 0xFFF2F3F7.toInt(),
                surface = 0xFFFFFFFF.toInt(),
                surfaceElevated = 0xFFFFFFFF.toInt(),
                pill = 0xFFE9ECF2.toInt(),
                divider = 0xFFE0E4EC.toInt(),
                textPrimary = 0xFF111318.toInt(),
                textSecondary = 0xFF5A6173.toInt(),
                textTertiary = 0xFF8C93A6.toInt(),
                accent = 0xFF007AFF.toInt(),
                accentSoft = 0x1A007AFF,
                igPink = 0xFFE1306C.toInt(),
                igPinkSoft = 0x1CE1306C,
                success = 0xFF28A745.toInt(),
                successSoft = 0x1A28A745,
                danger = 0xFFFF3B30.toInt(),
                dangerSoft = 0x1AFF3B30
            )
        }
    }

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    fun roundedBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 14,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Int = 0
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fillColor)
            if (strokeWidthDp > 0 && strokeColor != Color.TRANSPARENT) {
                setStroke(dp(context, strokeWidthDp), strokeColor)
            }
        }
    }

    fun rippleBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 14,
        rippleColor: Int = 0x33888888,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Int = 0
    ): Drawable {
        val content = roundedBg(context, fillColor, radiusDp, strokeColor, strokeWidthDp)
        val mask = roundedBg(context, Color.WHITE, radiusDp)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    fun applyEdgeToEdge(activity: Activity, root: View, palette: NativePalette) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = activity.window.insetsController
            val appearance = if (palette.isDark) 0 else {
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            }
            controller?.setSystemBarsAppearance(
                appearance,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        } else {
            @Suppress("DEPRECATION")
            if (!palette.isDark) {
                activity.window.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            insets
        }
    }
}
