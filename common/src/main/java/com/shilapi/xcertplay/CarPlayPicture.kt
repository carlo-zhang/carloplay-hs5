package com.shilapi.xcertplay

import android.content.Context
import android.content.SharedPreferences
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.TextureView
import com.shilapi.xcertplay.host.R

/** Pixel adjustments for CarPlay video textures, not Android or OEM UI. */
internal object CarPlayPicture {
    const val BRIGHTNESS = "brightness"
    const val CONTRAST = "contrast"
    const val SATURATION = "saturation"
    const val WARMTH = "warmth"
    val keys = listOf(BRIGHTNESS, CONTRAST, SATURATION, WARMTH)
    /** A preset is a single edit to the existing controls. Never replace saved adjustments at startup. */
    enum class Theme(val label: Int, val values: List<Int>, val sky: Int, val ridge: Int, val ink: Int) {
        ORIGINAL(R.string.projection_classic, listOf(0, 100, 100, 0), 0xFFEAF4FF.toInt(), 0xFF96C7F9.toInt(), 0xFF1261BB.toInt()),
        GLACIER(R.string.projection_blue, listOf(1, 104, 103, -23), 0xFFD5F6FF.toInt(), 0xFF59C5EA.toInt(), 0xFF006D99.toInt()),
        DAYLIGHT(R.string.projection_day, listOf(4, 108, 110, 4), 0xFFFFF0CD.toInt(), 0xFFFFC26A.toInt(), 0xFF995011.toInt()),
        DUSK(R.string.projection_soft, listOf(-6, 94, 91, 24), 0xFF152742.toInt(), 0xFF375985.toInt(), 0xFF95C9FF.toInt()),
    }

    fun theme(prefs: SharedPreferences): Theme? {
        val levels = keys.map { value(prefs, it) }
        return Theme.entries.firstOrNull { it.values == levels }
    }

    fun hasCustom(prefs: SharedPreferences) = keys.all { prefs.contains("custom_$it") }

    fun select(prefs: SharedPreferences, preset: Theme) {
        val editor = prefs.edit()
        if (theme(prefs) == null) keys.forEach { editor.putInt("custom_$it", value(prefs, it)) }
        keys.forEachIndexed { i, key -> editor.putInt(key, preset.values[i]) }
        editor.apply()
    }

    fun restoreCustom(prefs: SharedPreferences) {
        if (!hasCustom(prefs)) return
        val editor = prefs.edit()
        keys.forEach { editor.putInt(it, prefs.getInt("custom_$it", defaultValue(it)).coerceIn(range(it))) }
        editor.apply()
    }

    private val previewListeners = mutableSetOf<() -> Unit>()
    private var originalPreview = false

    /** Transient A/B comparison; never written to preferences or left on after panel closure. */
    fun showOriginal(show: Boolean) {
        originalPreview = show
        previewListeners.toList().forEach { it() }
    }

    class Binding(private val view: TextureView) : java.io.Closeable {
        private var closed = false
        private val prefs = preferences(view.context)
        private val update: () -> Unit = { if (!closed) apply(view, prefs) }
        private val handler = android.os.Handler(android.os.Looper.getMainLooper())
        private val refresh = Runnable { update() }
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in keys) {
                handler.removeCallbacks(refresh)
                handler.post(refresh)
            }
        }
        init {
            prefs.registerOnSharedPreferenceChangeListener(listener)
            previewListeners.add(update)
            update()
        }
        override fun close() {
            closed = true
            handler.removeCallbacks(refresh)
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            previewListeners.remove(update)
        }
    }

    fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences("carplay_picture", Context.MODE_PRIVATE)

    fun reset(prefs: SharedPreferences) {
        select(prefs, Theme.ORIGINAL)
    }

    fun defaultValue(key: String): Int = if (key == CONTRAST || key == SATURATION) 100 else 0
    fun range(key: String): IntRange = when (key) {
        BRIGHTNESS -> -50..50
        WARMTH -> -100..100
        else -> 0..200
    }
    fun value(prefs: SharedPreferences, key: String): Int =
        prefs.getInt(key, defaultValue(key)).coerceIn(range(key))

    fun matrix(prefs: SharedPreferences): ColorMatrix {
        val contrast = value(prefs, CONTRAST) / 100f
        val brightness = value(prefs, BRIGHTNESS) * 255f / 100f
        val offset = 127.5f * (1f - contrast) + brightness
        val warmth = value(prefs, WARMTH) / 100f * 0.2f
        return ColorMatrix().apply {
            setSaturation(value(prefs, SATURATION) / 100f)
            postConcat(ColorMatrix(floatArrayOf(
                contrast, 0f, 0f, 0f, offset,
                0f, contrast, 0f, 0f, offset,
                0f, 0f, contrast, 0f, offset,
                0f, 0f, 0f, 1f, 0f,
            )))
            postConcat(ColorMatrix().apply { setScale(1f + warmth, 1f, 1f - warmth, 1f) })
        }
    }

    fun apply(view: TextureView, prefs: SharedPreferences) {
        val neutral = originalPreview || keys
            .all { value(prefs, it) == defaultValue(it) }
        view.setLayerPaint(if (neutral) null else Paint().apply {
            colorFilter = ColorMatrixColorFilter(matrix(prefs))
        })
    }
}
