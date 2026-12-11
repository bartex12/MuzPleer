package com.example.muzpleer.util

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import android.widget.ImageView
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.example.muzpleer.R

/** Выбор цвета акцента: хранится номером в настройках, применяется накладкой темы AccentOverlayN. */
object ThemeManager {
    private const val PREFS = "theme_prefs"
    private const val KEY_ACCENT = "accent_index"
    private const val KEY_PANEL = "panel_index"
    //по умолчанию: жёлтый акцент (второй в ряду) и коричневые панели (восьмая пара)
    private const val DEFAULT_ACCENT = 1
    private const val DEFAULT_PANEL = 7

    val accentColorRes = intArrayOf(
        R.color.accent_1, R.color.accent_2, R.color.accent_3, R.color.accent_4,
        R.color.accent_5, R.color.accent_6, R.color.accent_7, R.color.accent_8,
        R.color.accent_9, R.color.accent_10, R.color.accent_11, R.color.accent_12
    )

    val accentOverlays = intArrayOf(
        R.style.AccentOverlay1, R.style.AccentOverlay2, R.style.AccentOverlay3,
        R.style.AccentOverlay4, R.style.AccentOverlay5, R.style.AccentOverlay6,
        R.style.AccentOverlay7, R.style.AccentOverlay8, R.style.AccentOverlay9,
        R.style.AccentOverlay10, R.style.AccentOverlay11, R.style.AccentOverlay12
    )

    //пары цветов панелей: основной (тулбар, плеер) и светлее (вкладки)
    val panelMainRes = intArrayOf(R.color.panel_1_main, R.color.panel_2_main, R.color.panel_3_main, R.color.panel_4_main, R.color.panel_5_main, R.color.panel_6_main, R.color.panel_7_main, R.color.panel_8_main)
    val panelLightRes = intArrayOf(R.color.panel_1_light, R.color.panel_2_light, R.color.panel_3_light, R.color.panel_4_light, R.color.panel_5_light, R.color.panel_6_light, R.color.panel_7_light, R.color.panel_8_light)
    val panelOverlays = intArrayOf(R.style.PanelOverlay1, R.style.PanelOverlay2, R.style.PanelOverlay3, R.style.PanelOverlay4, R.style.PanelOverlay5, R.style.PanelOverlay6, R.style.PanelOverlay7, R.style.PanelOverlay8)

    /** Выбранная на экране темы, но ещё не применённая пара панелей (null - нет). */
    @Volatile var pendingPanel: Int? = null

    fun getPanelIndex(context: Context): Int {
        val index = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_PANEL, DEFAULT_PANEL)
        return index.coerceIn(0, panelOverlays.size - 1)
    }

    fun setPanelIndex(context: Context, index: Int) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_PANEL, index).apply()
    }

    fun getAccentIndex(context: Context): Int {
        val index = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_ACCENT, DEFAULT_ACCENT)
        return index.coerceIn(0, accentOverlays.size - 1)
    }

    fun setAccentIndex(context: Context, index: Int) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_ACCENT, index).apply()
    }

    /** Накладываем выбранный акцент на тему экрана; вызывать после setTheme и до super.onCreate. */
    fun apply(activity: Activity) {
        activity.theme.applyStyle(accentOverlays[getAccentIndex(activity)], true)
        activity.theme.applyStyle(panelOverlays[getPanelIndex(activity)], true)
    }

    //снимок экрана перед пересозданием: показываем его поверх нового экрана и плавно убираем,
    //тогда мигание при смене темы не заметно
    private var snapshot: Bitmap? = null

    fun captureSnapshot(activity: Activity) {
        try {
            val decor = activity.window.decorView
            if (decor.width <= 0 || decor.height <= 0) return
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bitmap))
            snapshot = bitmap
        } catch (e: Exception) {
            snapshot = null
        }
    }

    /** Вызывать после setContentView нового экрана. */
    fun playCrossfade(activity: Activity) {
        val bitmap = snapshot ?: return
        snapshot = null
        val decor = activity.window.decorView as? ViewGroup
        if (decor == null) {
            bitmap.recycle()
            return
        }
        val overlay = ImageView(activity).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_XY
            isClickable = true //пока виден снимок, нажатия не проходят
        }
        decor.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay.animate()
            .alpha(0f)
            .setStartDelay(150)
            .setDuration(450)
            .withEndAction {
                decor.removeView(overlay)
                bitmap.recycle()
            }
            .start()
    }

    fun colorOf(context: Context, index: Int): Int =
        ContextCompat.getColor(context, accentColorRes[index])
}

/** Текущий цвет акцента из темы контекста. */
fun Context.accentColor(): Int {
    val value = TypedValue()
    return if (theme.resolveAttribute(R.attr.appAccent, value, true)) value.data
    else ContextCompat.getColor(this, R.color.colorSecondaryBlue)
}

/** Основной цвет панелей из темы контекста. */
fun Context.panelColor(): Int {
    val value = TypedValue()
    return if (theme.resolveAttribute(R.attr.appPanel, value, true)) value.data
    else ContextCompat.getColor(this, R.color.colorPrimaryBlack)
}

/** Светлый цвет панелей (для кнопок): выбранный на экране темы, ещё не применённый, или из темы контекста. */
fun Context.panelLightColor(): Int {
    ThemeManager.pendingPanel?.let { return ContextCompat.getColor(this, ThemeManager.panelLightRes[it]) }
    val value = TypedValue()
    return if (theme.resolveAttribute(R.attr.appPanelLight, value, true)) value.data
    else ContextCompat.getColor(this, R.color.panel_1_light)
}
