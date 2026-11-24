/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import com.android.launcher3.dragndrop.DragView
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR
import com.android.launcher3.util.Themes
import kotlin.math.hypot

class FolderHoldRing(private val host: DragView) : Drawable() {

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Themes.getColorAccent(host.context)
        }
    private val oval = RectF()
    private var startTime = 0L
    private var duration = 1L

    fun start(duration: Long) {
        val cx = host.width / 2f
        val cy = host.height / 2f
        val side = minOf(host.width, host.height) * ICON_VISIBLE_AREA_FACTOR
        val radius = shapeRadius(side) + side * 0.07f
        paint.strokeWidth = side * 0.09f
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius)
        this.duration = duration
        startTime = SystemClock.uptimeMillis()
        host.setTopDrawable(this)
    }

    fun remove() {
        host.setTopDrawable(null)
    }

    private fun shapeRadius(side: Float): Float {
        val measure =
            PathMeasure(ThemeManager.INSTANCE.get(host.context).iconShape.getPath(side), true)
        val length = measure.length
        val pos = FloatArray(2)
        var radius = side / 2
        var d = 0f
        while (d < length) {
            measure.getPosTan(d, pos, null)
            radius = maxOf(radius, hypot(pos[0] - side / 2, pos[1] - side / 2))
            d++
        }
        return radius
    }

    override fun draw(canvas: Canvas) {
        val fraction =
            ((SystemClock.uptimeMillis() - startTime) / duration.toFloat()).coerceIn(0f, 1f)
        canvas.drawArc(oval, -90f, 360f * fraction, false, paint)
        if (fraction < 1f) host.postInvalidateOnAnimation()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
