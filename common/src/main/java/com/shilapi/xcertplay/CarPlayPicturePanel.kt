package com.shilapi.xcertplay

import android.content.Context
import android.graphics.Color
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.widget.*
import com.shilapi.xcertplay.host.R

/** An in-activity overlay: no dimmed background, decoder restart, or stream negotiation. */
internal class CarPlayPicturePanel(context: Context, private val onThemeChange: () -> Unit = {}, close: () -> Unit) : LinearLayout(context) {
    private val prefs = CarPlayPicture.preferences(context)
    private val controls = mutableMapOf<String, Pair<TextView, SeekBar>>()
    private val original = Switch(context)
    private val picker = ProjectionThemePicker(context, compact = true) { syncControls() }
    private val ink = 0xFF122C4A.toInt()
    private val accent = 0xFF1261BB.toInt()
    private fun syncControls() {
        controls.forEach { (key, pair) ->
            pair.second.progress = CarPlayPicture.value(prefs, key) - CarPlayPicture.range(key).first
        }
        picker.refresh()
        onThemeChange()
    }
    private fun action(label: Int, primary: Boolean, click: () -> Unit) = Button(context).apply {
        text = context.getString(label)
        isAllCaps = false
        setTextColor(if (primary) Color.WHITE else accent)
        backgroundTintList = ColorStateList.valueOf(if (primary) accent else 0xFFE2EFFF.toInt())
        setOnClickListener { click() }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun text(value: String) = TextView(context).apply {
        text = value; textSize = 15f; setTextColor(ink)
    }
    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
            setColor(0xF9F5FAFF.toInt())
            setStroke(dp(1), 0xFFCCE1F8.toInt())
            cornerRadius = dp(18).toFloat()
        }
        isClickable = true
        addView(text(context.getString(R.string.picture_adjustments)).apply {
            textSize = 19f
            setPadding(dp(4), dp(4), 0, dp(6))
        })
        val rows = LinearLayout(context).apply { orientation = VERTICAL }
        val scroll = ScrollView(context).apply { addView(rows) }
        addView(scroll, LayoutParams(-1, 0, 1f))
        rows.addView(picker)
        rows.addView(text(context.getString(R.string.picture_live_hint)))
        val labels = listOf(R.string.picture_brightness, R.string.picture_contrast,
            R.string.picture_saturation, R.string.picture_warmth)
        CarPlayPicture.keys.forEachIndexed { index, key ->
            val label = text("")
            val range = CarPlayPicture.range(key)
            val slider = SeekBar(context).apply {
                max = range.last - range.first
                progressTintList = ColorStateList.valueOf(accent)
                thumbTintList = ColorStateList.valueOf(accent)
                progress = CarPlayPicture.value(prefs, key) - range.first
                contentDescription = context.getString(labels[index])
            }
            fun updateLabel(value: Int) { label.text = "${context.getString(labels[index])}: $value" }
            updateLabel(CarPlayPicture.value(prefs, key))
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: SeekBar, progress: Int, fromUser: Boolean) {
                    updateLabel(progress + range.first)
                    if (fromUser) {
                        prefs.edit().putInt(key, progress + range.first).apply()
                        picker.refresh()
                        onThemeChange()
                    }
                }
                override fun onStartTrackingTouch(seek: SeekBar) = Unit
                override fun onStopTrackingTouch(seek: SeekBar) = Unit
            })
            controls[key] = label to slider
            rows.addView(label)
            rows.addView(slider, LayoutParams(-1, dp(48)))
        }
        original.apply {
            text = context.getString(R.string.picture_show_original)
            setTextColor(ink)
            setOnCheckedChangeListener { _, checked ->
                CarPlayPicture.showOriginal(checked)
                picker.isEnabled = !checked
                controls.values.forEach { it.second.isEnabled = !checked }
            }
        }
        addView(original, LayoutParams(-1, dp(48)))
        val actions = LinearLayout(context)
        actions.addView(action(R.string.picture_reset, false) {
            original.isChecked = false
            CarPlayPicture.reset(prefs)
            syncControls()
        }, LayoutParams(0, dp(48), 1f))
        actions.addView(action(R.string.picture_done, true, close), LayoutParams(0, dp(48), 1f))
        addView(actions)
    }
}
