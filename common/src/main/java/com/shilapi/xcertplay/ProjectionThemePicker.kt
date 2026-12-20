package com.shilapi.xcertplay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.shilapi.xcertplay.host.R

/** A compact preview of each tone, usable even before a phone is connected. */
internal class ProjectionThemePicker(
    context: Context,
    compact: Boolean,
    private val changed: () -> Unit = {},
) : LinearLayout(context) {
    private val prefs = CarPlayPicture.preferences(context)
    private val heading = TextView(context)
    private val restore = TextView(context)
    private val swatches = linkedMapOf<CarPlayPicture.Theme, TextView>()
    private val accent = 0xFF1261BB.toInt()
    private val ink = 0xFF122C4A.toInt()
    private val outline = 0xFFD0E1F5.toInt()
    private fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()

    private var initialized = false
    private var lastSelection: CarPlayPicture.Theme? = null
    private var restoreAvailable = false

    init {
        orientation = VERTICAL
        heading.apply {
            textSize = 16f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        restore.apply {
            text = context.getString(R.string.projection_restore_custom)
            setTextColor(accent)
            textSize = 14f
            gravity = Gravity.CENTER
            isFocusable = true
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener {
                if (!isEnabled) return@setOnClickListener
                CarPlayPicture.restoreCustom(prefs)
                refresh()
                changed()
            }
        }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(heading, LayoutParams(0, -2, 1f))
            addView(restore, LayoutParams(-2, dp(46)))
            minimumHeight = dp(46)
        })
        for (group in CarPlayPicture.Theme.entries.chunked(if (compact) 2 else 4)) {
            val line = LinearLayout(context)
            for ((index, theme) in group.withIndex()) {
                val swatch = object : TextView(context) {
                    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
                    private val ridge = Path()
                    private val bounds = RectF()
                    override fun onDraw(canvas: Canvas) {
                        val margin = dp(6).toFloat()
                        val w = width - 2 * margin
                        val h = height - dp(40).toFloat()
                        if (w > 0 && h > 0) {
                            canvas.save()
                            canvas.translate(margin, margin)
                            ridge.rewind()
                            bounds.set(0f, 0f, w, h)
                            ridge.addRoundRect(bounds, margin, margin, Path.Direction.CW)
                            canvas.clipPath(ridge)
                            canvas.drawColor(theme.sky)
                            brush.color = if (theme == CarPlayPicture.Theme.DUSK) theme.ink else Color.WHITE
                            canvas.drawCircle(w * .72f, h * .39f, h * .20f, brush)
                            ridge.rewind()
                            ridge.moveTo(0f, h * .73f)
                            ridge.quadTo(w * .20f, h * .18f, w * .54f, h * .66f)
                            ridge.quadTo(w * .80f, h, w, h * .37f)
                            ridge.lineTo(w, h)
                            ridge.lineTo(0f, h)
                            ridge.close()
                            brush.color = theme.ridge
                            canvas.drawPath(ridge, brush)
                            ridge.rewind()
                            ridge.moveTo(0f, h)
                            ridge.cubicTo(w * .29f, h * .88f, w * .57f, h * .39f, w, h * .89f)
                            ridge.lineTo(w, h)
                            ridge.close()
                            brush.color = theme.ink
                            canvas.drawPath(ridge, brush)
                            canvas.restore()
                        }
                        super.onDraw(canvas)
                    }
                }.apply {
                    textSize = 15f
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    setPadding(0, 0, 0, dp(7))
                    isFocusable = true
                    setOnClickListener {
                        if (!isEnabled) return@setOnClickListener
                        CarPlayPicture.select(prefs, theme)
                        refresh()
                        changed()
                    }
                }
                swatches[theme] = swatch
                line.addView(swatch, LayoutParams(0, dp(if (compact) 72 else 90), 1f).apply {
                    if (index > 0) marginStart = dp(10)
                })
            }
            addView(line, LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        refresh()
    }

    fun refresh() {
        val selected = CarPlayPicture.theme(prefs)
        val canRestore = selected != null && CarPlayPicture.hasCustom(prefs)
        if (initialized && selected == lastSelection && canRestore == restoreAvailable) return
        initialized = true
        lastSelection = selected
        restoreAvailable = canRestore
        heading.text = context.getString(R.string.projection_theme) + if (selected == null)
            " · " + context.getString(R.string.projection_custom) else ""
        restore.visibility = if (canRestore) VISIBLE else GONE
        for ((theme, view) in swatches) {
            val active = theme == selected
            view.isSelected = active
            view.text = (if (active) "✓  " else "") + context.getString(theme.label)
            view.setTextColor(if (active) accent else ink)
            view.background = RippleDrawable(ColorStateList.valueOf(0x211261BB), GradientDrawable().apply {
                setColor(if (active) 0xFFEAF4FF.toInt() else Color.WHITE)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(if (active) 2 else 1), if (active) accent else outline)
            }, null)
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        restore.isEnabled = enabled
        swatches.values.forEach { it.isEnabled = enabled }
        alpha = if (enabled) 1f else .50f
    }
}
