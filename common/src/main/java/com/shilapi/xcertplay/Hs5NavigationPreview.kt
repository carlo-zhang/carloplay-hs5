package com.shilapi.xcertplay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.shilapi.xcertplay.host.R
import com.shilapi.xcertplay.hud.ClusterTurnGuidance

/** A local example rendered on the same 1920 x 720 canvas as the HS5. Never sent to the cluster. */
internal class Hs5NavigationPreview(context: Context) : View(context) {
    private val card = ClusterTurnCardView(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF(0f, 0f, 1920f, 720f)
    private val route = Path().apply {
        moveTo(960f, 720f)
        lineTo(960f, 320f)
        quadTo(960f, 270f, 1010f, 270f)
        lineTo(1920f, 270f)
    }
    private val marker = Path().apply {
        moveTo(960f, 377f)
        lineTo(922f, 467f)
        lineTo(960f, 452f)
        lineTo(998f, 467f)
        close()
    }
    init {
        contentDescription = context.getString(R.string.hs5_navigation_preview)
        card.setGuidance(ClusterTurnGuidance(3, 0, 350, context.getString(R.string.hs5_preview_road),
            System.currentTimeMillis() / 1000 + 900, 900, 8700))
        card.measure(MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(720, MeasureSpec.EXACTLY))
        card.layout(0, 0, 1920, 720)
        update()
    }

    fun update() {
        card.setLayout(AirPlayPersistence.loadClusterTurnCardOverlayXPercent(context),
            AirPlayPersistence.loadClusterTurnCardOverlayYPercent(context),
            AirPlayPersistence.loadClusterTurnCardOverlaySizePercent(context))
        card.setOpacity(AirPlayPersistence.loadClusterTurnCardOpacityPercent(context))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width / bounds.width(), height / bounds.height())
        if (scale <= 0f) return
        canvas.save()
        canvas.translate((width - bounds.width() * scale) / 2, (height - bounds.height() * scale) / 2)
        canvas.scale(scale, scale)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFDCE9F7.toInt()
        canvas.drawRoundRect(bounds, 54f, 54f, paint)
        paint.color = 0xFFEDF5FD.toInt()
        paint.strokeWidth = 22f
        for (x in 150..1750 step 255) canvas.drawLine(x.toFloat(), 0f, x + 135f, 720f, paint)
        for (y in 105..700 step 160) canvas.drawLine(0f, y.toFloat(), 1920f, y - 30f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 26f
        paint.color = 0xFF5099EE.toInt()
        canvas.drawPath(route, paint)
        paint.style = Paint.Style.FILL
        paint.color = 0xFF105BB0.toInt()
        canvas.drawPath(marker, paint)
        paint.textSize = 42f
        paint.color = 0xFF355474.toInt()
        canvas.drawText(context.getString(R.string.hs5_preview_title), 52f, 659f, paint)
        card.draw(canvas)
        canvas.restore()
    }
}
