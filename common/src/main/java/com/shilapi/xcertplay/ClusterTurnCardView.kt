package com.shilapi.xcertplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.view.View
import androidx.core.content.ContextCompat
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.airplay.ClusterTurnCardOverlay
import com.shilapi.xcertplay.hud.ClusterTurnGuidance

/**
 * Next maneuver and trip summary on the HS5 instrument map.
 * Maneuver glyphs are Material Symbols (Apache 2.0), tinted the system blue; the roundabout
 * exit number sits in a small badge on the glyph.
 */
internal class ClusterTurnCardView(context: Context) : View(context) {
    private var guidance: ClusterTurnGuidance? = null
    private var night = false
    private var xPercent = ClusterTurnCardOverlay.DEFAULT_X_PERCENT
    private var yPercent = ClusterTurnCardOverlay.DEFAULT_Y_PERCENT
    private var sizePercent = ClusterTurnCardOverlay.DEFAULT_SIZE_PERCENT

    private val accent get() = if (night) Color.rgb(129, 195, 255) else Color.rgb(18, 97, 187)
    private var songInset = 0
    private var distance = ""
    private var road = ""
    private var summary = ""
    /** Card opacity as percent; 100 keeps the historical fully-opaque look available. */
    private var opacityPercent = 85
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f
    }

    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val distancePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(179, 199, 199, 204); typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(224, 235, 235, 240); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val rect = RectF()
    private var glyph: Drawable? = null
    private var glyphTag: Int = -1

    init {
        visibility = GONE
        applyPalette()
    }

    fun setLayout(xPercent: Int, yPercent: Int, sizePercent: Int) {
        this.xPercent = xPercent
        this.yPercent = yPercent
        this.sizePercent = sizePercent
        invalidate()
    }

    /** Percent 20..100 of the card's background alpha; text stays readable at any value. */
    fun setOpacity(percent: Int) {
        val next = percent.coerceIn(20, 100)
        if (next == opacityPercent) return
        opacityPercent = next
        applyPalette()
        invalidate()
    }

    fun setNightMode(night: Boolean) {
        if (night == this.night) return
        this.night = night
        glyph?.setTint(accent)
        applyPalette()
        invalidate()
    }

    private fun applyPalette() {
        val alpha = (opacityPercent * 255 / 100).coerceIn(51, 255)
        if (night) {
            glassPaint.color = Color.argb(alpha, 10, 29, 51)
            chipPaint.color = Color.argb((alpha * 0.18f).toInt().coerceAtLeast(12), 255, 255, 255)
            strokePaint.color = Color.argb((alpha * 0.16f).toInt().coerceAtLeast(10), 255, 255, 255)
            distancePaint.color = Color.argb(255, 240, 242, 246)
            roadPaint.color = Color.rgb(187, 211, 238)
            infoPaint.color = Color.argb(224, 226, 228, 236)
        } else {
            glassPaint.color = Color.argb(alpha, 249, 252, 255)
            chipPaint.color = Color.argb(alpha, 222, 239, 255)
            strokePaint.color = Color.argb(alpha / 2, 120, 169, 223)
            distancePaint.color = Color.rgb(18, 44, 74)
            roadPaint.color = Color.rgb(45, 77, 113)
            infoPaint.color = Color.rgb(18, 65, 118)
        }
        badgePaint.color = accent
        badgeTextPaint.color = if (night) Color.rgb(10, 29, 51) else Color.WHITE
    }

    fun setGuidance(next: ClusterTurnGuidance?) {
        if (guidance == next) return
        guidance = next
        distance = next?.let(::distanceLabel).orEmpty()
        road = next?.let(::roadLabel).orEmpty()
        summary = next?.let { infoParts(it).joinToString("   ·   ") }.orEmpty()
        contentDescription = listOf(distance, road, summary).filter { it.isNotBlank() }.joinToString(" · ")
        visibility = if (next == null || (glyphRes(next.icon) == 0 && contentDescription.isNullOrBlank())) GONE else VISIBLE
        bringToFront()
        invalidate()
    }

    /** Reserve the song row only when both fit. This does not change the map or its decoder. */
    fun setSongInset(pixels: Int): Boolean {
        val next = pixels.coerceAtLeast(0)
        if (next != songInset) {
            songInset = next
            invalidate()
        }
        if (visibility != VISIBLE || width <= 0 || height <= 0) return true
        return placement().songFits
    }

    internal data class Placement(
        val card: ClusterTurnCardOverlay.CardRect, val stripTop: Int, val stripHeight: Int, val songFits: Boolean,
    )

    internal fun placement(): Placement {
        val card = ClusterTurnCardOverlay.card(width, height, xPercent, yPercent, sizePercent)
        val gap = if (summary.isEmpty()) 0 else (card.height / 20).coerceAtLeast(1)
        val stripHeight = if (summary.isEmpty()) 0 else (card.height * 2 / 5).coerceAtLeast(34)
            .coerceAtMost((height - card.height - gap).coerceAtLeast(0))
        val room = (height - card.height - gap - stripHeight).coerceAtLeast(0)
        val songFits = songInset <= room
        val top = minOf(card.top, if (songFits) room - songInset else room)
        return Placement(card.copy(top = top), top + card.height + gap, stripHeight, songFits)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1),
            MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val next = guidance ?: return
        if (width <= 0 || height <= 0 || visibility != VISIBLE) return
        val placement = placement()
        val card = placement.card
        val h = card.height.toFloat()
        val w = card.width.toFloat()
        if (glyphRes(next.icon) == 0 && distance.isEmpty() && road.isEmpty()) {
            if (placement.stripHeight > 0) drawInfoStrip(canvas, placement)
            return
        }

        val radius = h * 0.30f
        rect.set(card.left.toFloat(), card.top.toFloat(), card.left + w, card.top + h)
        canvas.drawRoundRect(rect, radius, radius, glassPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        val chip = h * 0.76f
        val hasIcon = glyphRes(next.icon) != 0
        val iconOnly = distance.isEmpty() && road.isEmpty()
        val chipLeft = card.left + if (iconOnly) (w - chip) / 2f else h * 0.12f
        val chipTop = card.top + (h - chip) / 2f
        if (hasIcon) {
            rect.set(chipLeft, chipTop, chipLeft + chip, chipTop + chip)
            canvas.drawRoundRect(rect, chip * 0.26f, chip * 0.26f, chipPaint)
            drawGlyph(canvas, next, chipLeft, chipTop, chip, next.roundaboutExit.takeIf { it in 1..19 })
        }
        val textLeft = if (hasIcon) chipLeft + chip + h * 0.14f else card.left + h * 0.15f
        val textWidth = card.left + w - h * 0.10f - textLeft
        if (textWidth <= 0f) return
        distancePaint.textSize = h * 0.29f
        roadPaint.textSize = h * if (distance.isEmpty()) 0.22f else 0.18f
        if (distance.isNotEmpty()) {
            canvas.drawText(ellipsize(distance, textWidth, distancePaint),
                textLeft, card.top + h * (if (road.isEmpty()) 0.60f else 0.44f), distancePaint)
        }
        if (road.isNotEmpty()) {
            canvas.drawText(
                ellipsize(road, textWidth, roadPaint),
                textLeft, card.top + h * (if (distance.isEmpty()) 0.58f else 0.74f), roadPaint,
            )
        }
        if (placement.stripHeight > 0) drawInfoStrip(canvas, placement)
    }

    /** The arrival/duration/distance pill that hangs under the card, like the stock nav bar. */
    private fun drawInfoStrip(canvas: Canvas, placement: Placement) {
        val left = placement.card.left
        val width = placement.card.width
        val h = placement.stripHeight.toFloat()
        val top = placement.stripTop.toFloat()
        infoPaint.textSize = h * 0.42f
        val text = summary
        val textWidth = paintMeasure(text)
        // Wider than the card is fine: the strip centers on the card and may reach the panel edges.
        // left is an absolute panel coordinate, so every clamp below uses the panel width, never
        // the card width — clamping against the card width is what threw the strip to panel-left.
        val maxStrip = (this.width - (dp(8f) * 2).toInt()).coerceAtLeast(1)
        val stripWidth = maxOf(width, (textWidth + h * 0.9f).toInt()).coerceAtMost(maxStrip)
        val stripLeft = (left + width / 2f - stripWidth / 2f).toInt()
            .coerceIn(4, (this.width - stripWidth - 4).coerceAtLeast(4))
        rect.set(stripLeft.toFloat(), top.toFloat(), (stripLeft + stripWidth).toFloat(), top + h)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, glassPaint)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, strokePaint)
        val draw = if (textWidth <= stripWidth - h * 0.6f) text else ellipsize(text, stripWidth - h * 0.6f, infoPaint)
        val drawWidth = paintMeasure(draw)
        val centerX = stripLeft + stripWidth / 2f
        canvas.drawText(draw, centerX - drawWidth / 2f, top + h * 0.69f, infoPaint)
    }

    private fun paintMeasure(text: String): Float = infoPaint.measureText(text)

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun infoParts(next: ClusterTurnGuidance): List<String> {
        val parts = mutableListOf<String>()
        next.arrivalEpochSeconds?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.let { epoch ->
            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epoch * 1000L))
            parts += context.getString(R.string.turn_card_info_arrival, time)
        }
        next.remainingMeters?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.let { meters ->
            val label = if (meters < 1000) context.getString(R.string.turn_card_distance_m, meters.toInt())
                else context.getString(R.string.turn_card_info_km, meters / 1000.0)
            parts += context.getString(R.string.turn_card_remaining, label)
        }
        next.remainingSeconds?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.let { total ->
            val totalMinutes = (total + 59) / 60
            val hours = totalMinutes / 60
            val minutes = totalMinutes % 60
            parts += if (hours > 0) {
                context.getString(R.string.turn_card_info_duration_hm, hours.toInt(), minutes.toInt())
            } else {
                context.getString(R.string.turn_card_info_duration_m, minutes.toInt())
            }
        }
        return parts
    }

    /** Draws the tinted Material Symbols glyph; the roundabout exit number gets a corner badge. */
    private fun drawGlyph(canvas: Canvas, next: ClusterTurnGuidance, left: Float, top: Float, side: Float, exit: Int?) {
        if (next.icon == 0) return
        val resId = glyphRes(next.icon)
        if (resId != glyphTag) {
            glyph = ContextCompat.getDrawable(context, resId)?.mutate()?.apply { setTint(accent) }
            glyphTag = resId
        }
        val inset = side * 0.10f
        glyph?.setBounds(
            (left + inset).toInt(), (top + inset).toInt(),
            (left + side - inset).toInt(), (top + side - inset).toInt(),
        )
        glyph?.draw(canvas)
        if (exit != null) {
            val d = side * 0.42f
            val cx = left + side - d / 2f
            val cy = top + side - d / 2f
            canvas.drawCircle(cx, cy, d / 2f, badgePaint)
            badgeTextPaint.textSize = d * if (exit >= 10) 0.50f else 0.62f
            val textY = cy - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(exit.toString(), cx, textY, badgeTextPaint)
        }
    }

    private fun glyphRes(icon: Int): Int = when (icon) {
        2 -> R.drawable.ic_turn_card_turn_left
        3 -> R.drawable.ic_turn_card_turn_right
        4 -> R.drawable.ic_turn_card_turn_slight_left
        5 -> R.drawable.ic_turn_card_turn_slight_right
        6 -> R.drawable.ic_turn_card_turn_sharp_left
        7 -> R.drawable.ic_turn_card_turn_sharp_right
        8 -> R.drawable.ic_turn_card_u_turn_left
        19 -> R.drawable.ic_turn_card_u_turn_right
        9 -> R.drawable.ic_turn_card_straight
        11, 12 -> R.drawable.ic_turn_card_roundabout_right
        17, 18 -> R.drawable.ic_turn_card_roundabout_left
        15 -> R.drawable.ic_turn_card_sports_score
        else -> 0
    }

    private fun distanceLabel(next: ClusterTurnGuidance): String {
        val meters = next.distanceMeters ?: return ""
        return when {
            meters < 0 -> ""
            meters == 0 -> if (next.icon in 2..8 || next.icon in 11..12 || next.icon in 17..19)
                context.getString(R.string.turn_card_now) else ""
            meters < 1000 -> context.getString(R.string.turn_card_distance_m, meters)
            else -> context.getString(R.string.turn_card_distance_km, meters / 1000.0)
        }
    }

    private fun roadLabel(next: ClusterTurnGuidance): String =
        if (next.road.isBlank() && next.roundaboutExit in 1..19) {
            context.getString(R.string.turn_card_exit, next.roundaboutExit)
        } else {
            next.road
        }

    private fun ellipsize(text: String, maxWidth: Float, paint: Paint): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = paint.breakText(text, true, (maxWidth - paint.measureText(ellipsis)).coerceAtLeast(0f), null)
        while (end > 0 && paint.measureText(text.take(end) + ellipsis) > maxWidth) end--
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        return if (end == 0) ellipsis else text.take(end) + ellipsis
    }
}
