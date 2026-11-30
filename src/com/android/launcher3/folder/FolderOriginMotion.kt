/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ArgbEvaluator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import com.android.app.animation.Interpolators.LINEAR
import com.android.internal.rr.RemixMotion
import com.android.launcher3.Flags
import com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_FOLDER_ANIM
import com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.folder.ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getBubbleTextView
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getPreviewIconsOnPage
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.resetLauncherScale
import com.android.launcher3.graphics.PathWrapper
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Themes
import com.android.launcher3.views.BaseDragLayer
import com.android.launcher3.views.ClipPathView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class FolderOriginMotion(private val folder: Folder) : FolderAnimationCreator {

    private val panel = Track()
    private val tint = Track()
    private val chrome = Track()
    private val backdrop = Track()
    private val stack = Track()
    private val icons = ArrayList<Track>()
    private val labels = ArrayList<Track>()
    private var resume = false
    private val forget = Runnable { resume = false }

    override fun createAnimatorSet(isOpening: Boolean): AnimatorSet {
        val reversing = resume
        resume = false
        MAIN_EXECUTOR.handler.removeCallbacks(forget)
        val set = AnimatorSet()
        val lp = folder.layoutParams as? BaseDragLayer.LayoutParams ?: return set
        val content = folder.content
        val footer = folder.mFooter
        val icon = folder.folderIcon
        val delegate = folder.mLauncherDelegate
        val launcher =
            delegate.launcher?.takeIf {
                Flags.enableLauncherIconShapes() &&
                    Flags.enableExpressiveFolderExpansion() &&
                    !icon.usesWorkspacePreviewLayout()
            }
        if (launcher != null) resetLauncherScale(delegate)
        icon.previewItemManager.recomputePreviewDrawingParams()
        val rule = icon.layoutRule
        val previewBackground = icon.mBackground
        val firstPage = getPreviewIconsOnPage(folder, 0)
        val baseSize =
            firstPage.firstOrNull()?.let { getBubbleTextView(it).iconSize.toFloat() } ?: 0f
        val dragLayer = folder.mActivityContext.dragLayer
        val iconPos = Rect()
        val bounds = RectF()
        val dragScale = dragLayer.getDescendantRectRelativeToSelf(icon, iconPos)
        previewBackground.getScaledBounds(bounds)
        val snapshot =
            if (icon.usesWorkspacePreviewLayout()) {
                icon.previewItemManager
                    .calculateWorkspacePreviewSnapshotForPage(content.currentPage)
            } else {
                null
            }
        val previewSize =
            when {
                snapshot == null -> rule.iconSize * rule.scaleForItem(firstPage.size, 0)
                snapshot.items.isEmpty() || snapshot.regularItemSize <= 0f ->
                    icon.previewItemManager.mIconSize.toFloat()
                else -> snapshot.regularItemSize
            }
        val scale = previewSize / baseSize * dragScale
        if (baseSize <= 0f || scale <= 0f || lp.width <= 0 || lp.height <= 0) return set

        val rtl = Utilities.isRtl(folder.resources)
        val width = bounds.width() * dragScale
        val height = bounds.height() * dragScale
        val previewOffsetX = if (rtl) (lp.width * scale - width).toInt() else 0
        val padX = (content.paddingLeft * scale).toInt()
        val padY = (content.paddingTop * scale).toInt()
        val dx =
            (iconPos.left + folder.paddingLeft + (bounds.left * dragScale).roundToInt() - padX -
                    previewOffsetX - lp.x)
                .toFloat()
        val dy =
            (iconPos.top + folder.paddingTop + (bounds.top * dragScale).roundToInt() - padY - lp.y)
                .toFloat()
        val offsetX = padX + previewOffsetX
        val startRect =
            Rect(offsetX, padY, (offsetX + width).roundToInt(), (padY + height).roundToInt())
        val background = folder.background as? GradientDrawable
        val endRadius = background?.cornerRadius ?: 0f
        var page = if (isOpening) content.currentPage else content.destinationPage
        if (rtl) page = content.pageCount - 1 - page
        val left = page * lp.width
        val extra =
            (folder.mActivityContext.deviceProfile.folderProfile.folderIconSizePx / scale *
                    EXTRA_REVEAL)
                .toInt()
        val contentStart =
            Rect(
                (left + startRect.left / scale).toInt() - extra,
                (startRect.top / scale).toInt() - extra,
                (left + startRect.right / scale).toInt() + extra,
                (startRect.bottom / scale).toInt() + extra,
            )
        val shape = ThemeManager.INSTANCE.get(folder.context).folderShape
        val shell =
            shape.createRevealAnimator(
                Clip(folder, folder.context),
                startRect,
                Rect(0, 0, lp.width, lp.height),
                previewBackground.drawnCornerRadius * dragScale,
                endRadius,
                false,
            )
        val inner =
            shape.createRevealAnimator(
                Clip(content, folder.context),
                contentStart,
                Rect(left, 0, left + lp.width, lp.height),
                endRadius,
                false,
            )
        shell.interpolator = LINEAR
        inner.interpolator = LINEAR
        val contentHeight = folder.contentAreaHeight.toFloat()
        val footerDy = contentHeight * scale - contentHeight
        val thumbnail = icon.hasCustomThumbnail()
        val previewColor = previewBackground.bgColor
        val fromColor =
            if (thumbnail) ColorUtils.setAlphaComponent(previewColor, 0) else previewColor
        val toColor = Themes.getAttrColor(folder.context, R.attr.folderBackgroundColor)
        background?.mutate()
        folder.pivotX = 0f
        folder.pivotY = 0f
        content.pivotX = 0f
        content.pivotY = 0f
        footer.pivotX = 0f
        footer.pivotY = 0f

        val folderScale = scale / dragScale
        val itemOffsetX = (previewOffsetX / dragScale).toInt()
        val onFirstPage = content.currentPage == 0
        val placements = snapshot?.items
        val stacked = snapshot?.stack?.items.orEmpty()
        val legacy =
            if (placements == null) {
                getPreviewIconsOnPage(folder, if (onFirstPage) 0 else content.currentPage)
            } else {
                emptyList()
            }
        val count = placements?.size ?: legacy.size
        val firstCount = if (onFirstPage) count else MAX_NUM_ITEMS_IN_PREVIEW
        val legacyX = previewBackground.previewLeft - bounds.left + itemOffsetX
        val legacyY = previewBackground.previewTop - bounds.top
        val cells = content.getPageAt(content.currentPage)?.shortcutsAndWidgets
        val params = PreviewItemDrawingParams(0f, 0f, 0f)
        val flights = ArrayList<Flight>()
        val small = ArrayList<Flight>()
        for (i in 0 until count) {
            val placement = placements?.get(i)
            val view =
                (if (placement != null) folder.getViewForInfo(placement.item) else legacy[i])
                    ?: continue
            val viewLp = view.layoutParams as? CellLayoutLayoutParams ?: continue
            viewLp.isLockedToGrid = true
            cells?.setupLp(view)
            val size: Float
            val x: Float
            val y: Float
            if (placement != null) {
                size = placement.bounds.width()
                x = placement.bounds.left - bounds.left + itemOffsetX
                y = placement.bounds.top - bounds.top
            } else {
                size = rule.iconSize * rule.scaleForItem(firstCount, 0)
                rule.computePreviewItemDrawingParams(i, firstCount, params)
                x = params.transX + legacyX
                y = params.transY + legacyY
            }
            val viewSize = getBubbleTextView(view).iconSize.toFloat()
            if (viewSize <= 0f) continue
            val start = size / viewSize / folderScale
            val iconLeft = (viewLp.width - viewSize) / 2f
            val flight =
                Flight(
                    view,
                    x / folderScale - view.pivotX - start * (iconLeft - view.pivotX) - viewLp.x,
                    y / folderScale - view.pivotY - start * (view.paddingTop - view.pivotY) -
                        viewLp.y,
                    start,
                )
            flights.add(flight)
            if (placement != null && placement.item in stacked) small.add(flight)
        }

        val flown = flights.map { it.view }
        val spots = flown.mapNotNull { it.layoutParams as? CellLayoutLayoutParams }
        val pageItems = folder.getItemsOnPage(content.currentPage)
        val layer = pageItems.associateWith { if (it in flown) 0 else ring(it, spots) }
        val layers = (layer.values.maxOrNull() ?: 0) + 1
        val hidden = folder.iconsInReadingOrder.filter { it !in layer && it !in flown }
        val halfWidth = dragLayer.width / 2f
        val halfHeight = dragLayer.height / 2f
        val reach = hypot(halfWidth, halfHeight)
        val p =
            if (reach > 0f) {
                (hypot(
                        iconPos.left + bounds.centerX() * dragScale - halfWidth,
                        iconPos.top + bounds.centerY() * dragScale - halfHeight,
                    ) / reach)
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
        val step =
            if (reversing) {
                byDistance(STAGGER_BACK, STAGGER_BACK_FAR, p)
            } else {
                byDistance(STAGGER, STAGGER_FAR, p)
            }
        val bounce = byDistance(ICON_BOUNCE, ICON_BOUNCE_FAR, p)
        val smallBounce = if (isOpening) SMALL_BOUNCE_IN else SMALL_BOUNCE_OUT
        val shorten = byDistance(ICON_SHORTEN, ICON_SHORTEN_FAR, p)

        val target = if (isOpening) 1f else 0f
        while (icons.size < layers) {
            icons.add(Track())
            labels.add(Track())
        }
        if (!reversing) {
            for (track in listOf(panel, tint, chrome, backdrop, stack) + icons + labels) {
                track.value = 1f - target
            }
        }
        hidden.forEach { it.alpha = 0f }
        val panelOrder = if (isOpening) 0 else layers - 1
        val panelDelay = (panelOrder * step).toLong()
        val panelFirst = ICON_DURATION - panelOrder * shorten

        if (launcher != null) {
            val scrim = launcher.scrimView
            val dim = if (Utilities.isDarkTheme(folder.context)) DIM_DARK else DIM_LIGHT
            val workspace = launcher.workspace
            val hotseat = launcher.hotseat
            val workspaceScale = WORKSPACE_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_FOLDER_ANIM)
            val hotseatScale = HOTSEAT_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_FOLDER_ANIM)
            val zoom = launcher.depthController?.folderZoom
            scrim.setBackgroundColor(Color.BLACK)
            set.track(backdrop, target, 0L, BACKDROP) { v ->
                scrim.alpha = dim * v
                val s = 1f + (LAUNCHER_SCALE - 1f) * v
                workspaceScale.setValue(workspace, s)
                hotseatScale.setValue(hotseat, s)
                zoom?.value = WALLPAPER_ZOOM * v
            }
            set.addListener(FolderScrimAnimationListener(scrim, isOpening))
        }
        val shellCurve = spring(panelFirst, PANEL_BOUNCE, SETTLE, SETTLE_BOUNCE)
        set.track(panel, target, panelDelay, shellCurve) { v ->
            folder.translationX = dx * (1f - v)
            folder.translationY = dy * (1f - v)
            val s = scale + (1f - scale) * v
            content.scaleX = s
            content.scaleY = s
            footer.scaleX = s
            footer.scaleY = s
            footer.translationY = footerDy * (1f - v)
            val reveal = v.coerceIn(0f, 1f)
            shell.setCurrentFraction(reveal)
            inner.setCurrentFraction(reveal)
        }
        val tintCurve = if (isOpening) spring(TINT_IN) else fadeOut(spring(panelFirst))
        set.track(tint, target, panelDelay, tintCurve) { v ->
            val f = v.coerceIn(0f, 1f)
            background?.setColor(ARGB.evaluate(f, fromColor, toColor) as Int)
            if (thumbnail) content.alpha = f
        }
        val chromeDelay = if (isOpening) CHROME_DELAY else 0L
        set.track(chrome, target, chromeDelay, if (isOpening) CHROME_IN else CHROME_OUT) { v ->
            val f = v.coerceIn(0f, 1f)
            footer.alpha = f
            folder.folderName.alpha = f
        }
        for (k in 0 until layers) {
            val order = if (isOpening) k else layers - 1 - k
            val delay = (order * step).toLong()
            val flying = if (k == 0) flights - small else emptyList()
            val named = pageItems.filter { layer[it] == k }
            val fading = named.filter { it !in flown }
            val first = ICON_DURATION - order * shorten
            val curve = spring(first, bounce, SETTLE, SETTLE_BOUNCE)
            set.track(icons[k], target, delay, curve) { v ->
                flying.forEach { it.at(v) }
                val f = v.coerceIn(0f, 1f)
                fading.forEach { it.alpha = f }
            }
            if (k == 0 && small.isNotEmpty()) {
                val stackCurve = spring(first, smallBounce, SETTLE, SETTLE_BOUNCE)
                set.track(stack, target, delay, stackCurve) { v -> small.forEach { it.at(v) } }
            }
            set.track(labels[k], target, delay, LABEL) { v ->
                val f = v.coerceIn(0f, 1f)
                named.forEach { getBubbleTextView(it).getFloatingViewTextAlpha().value = f }
            }
        }

        val outline = folder.outlineProvider
        set.addListener(FolderOpenCloseAnimationListener(folder, isOpening))
        set.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    folder.outlineProvider = null
                    folder.translationZ = -folder.elevation
                    if (thumbnail) icon.setThumbnailShownDuringAnimation(true)
                }

                override fun onAnimationCancel(animation: Animator) {
                    resume = true
                    MAIN_EXECUTOR.handler.post(forget)
                }

                override fun onAnimationEnd(animation: Animator) {
                    folder.outlineProvider = outline
                    footer.translationY = 0f
                    if (thumbnail) {
                        content.alpha = 1f
                        if (isOpening) icon.setThumbnailShownDuringAnimation(false)
                    }
                    flights.forEach { it.at(1f) }
                    pageItems.forEach {
                        it.alpha = 1f
                        getBubbleTextView(it).getFloatingViewTextAlpha().value = 1f
                    }
                    hidden.forEach { it.alpha = 1f }
                }
            }
        )
        return set
    }

    private fun ring(view: View, spots: List<CellLayoutLayoutParams>): Int {
        val lp = view.layoutParams as? CellLayoutLayoutParams ?: return 1
        return spots.minOfOrNull { max(abs(lp.cellX - it.cellX), abs(lp.cellY - it.cellY)) } ?: 1
    }

    private fun AnimatorSet.track(
        track: Track,
        to: Float,
        delay: Long,
        curve: Curve,
        apply: (Float) -> Unit,
    ) {
        val from = track.value
        apply(from)
        play(
            ValueAnimator.ofFloat(0f, 1f).also {
                it.duration = curve.duration
                it.startDelay = delay
                it.interpolator = curve
                it.addUpdateListener { anim ->
                    track.value = from + (to - from) * (anim.animatedValue as Float)
                    apply(track.value)
                }
            }
        )
    }

    private class Track(var value: Float = 0f)

    private class Flight(val view: View, val dx: Float, val dy: Float, val scale: Float) {
        fun at(v: Float) {
            view.translationX = dx * (1f - v)
            view.translationY = dy * (1f - v)
            val s = scale + (1f - scale) * v
            view.scaleX = s
            view.scaleY = s
        }
    }

    private class Clip(private val target: ClipPathView, context: Context) :
        View(context), ClipPathView {
        override fun setClipPath(clipPath: PathWrapper?) = target.setClipPath(clipPath)
    }

    private class Curve(val duration: Long, val at: (Float) -> Float) : TimeInterpolator {
        override fun getInterpolation(input: Float) =
            if (input >= 1f) 1f else at(input * duration / 1000f)
    }

    companion object {
        private const val MIN_CHANGE = .001f
        private const val CRITICAL_SETTLE = 9.232803f
        private const val ICON_DURATION = .36f
        private const val ICON_BOUNCE = .22f
        private const val ICON_BOUNCE_FAR = .15f
        private const val ICON_SHORTEN = .02f
        private const val ICON_SHORTEN_FAR = .01f
        private const val PANEL_BOUNCE = .12f
        private const val SMALL_BOUNCE_IN = .22f
        private const val SMALL_BOUNCE_OUT = .12f
        private const val SETTLE = .58f
        private const val SETTLE_BOUNCE = .01f
        private const val STAGGER = 12f
        private const val STAGGER_FAR = 35f
        private const val STAGGER_BACK = 6f
        private const val STAGGER_BACK_FAR = 16f
        private const val TINT_IN = .17f
        private const val CHROME_DELAY = 180L
        private const val EXTRA_REVEAL = .125f
        private const val LAUNCHER_SCALE = .975f
        private const val WALLPAPER_ZOOM = .125f
        private const val DIM_DARK = .32f
        private const val DIM_LIGHT = .2f
        private val ARGB = ArgbEvaluator.getInstance()
        private val FADE_OUT = PathInterpolator(0f, 1.0015f, .2f, 1f)
        private val LABEL = spring(.25f)
        private val CHROME_IN = spring(.35f)
        private val CHROME_OUT = spring(.25f)
        private val BACKDROP = spring(.32f)

        @JvmStatic
        fun isOn(context: Context) =
            RemixMotion.originTransitions(context) && !RemixMotion.reduceMotion(context)

        private fun byDistance(near: Float, far: Float, p: Float) = near + (far - near) * p

        private fun fadeOut(base: Curve) =
            Curve(base.duration) { FADE_OUT.getInterpolation(base.at(it)) }

        private fun spring(seconds: Float): Curve {
            val w = 2f * PI.toFloat() / ln(2f) / seconds
            return Curve((CRITICAL_SETTLE / w * 1000f).toLong()) {
                1f - exp(-w * it) * (1f + w * it)
            }
        }

        private fun spring(
            first: Float,
            firstBounce: Float,
            second: Float,
            secondBounce: Float,
        ): Curve {
            val z1 = 1f / (1f + firstBounce)
            val z2 = 1f / (1f + secondBounce)
            val s1 = sqrt(1f - z1 * z1)
            val s2 = sqrt(1f - z2 * z2)
            val w1 = PI.toFloat() / (first * s1)
            val w2 = ln(1000f / s2) / (z2 * second)
            val peak = exp(-z1 * w1 * first)
            val tail = max(0f, ln(peak / (MIN_CHANGE * s2)) / (z2 * w2))
            return Curve(((first + tail) * 1000f).toLong()) {
                if (it < first) {
                    1f - exp(-z1 * w1 * it) * (cos(w1 * s1 * it) + z1 / s1 * sin(w1 * s1 * it))
                } else {
                    val t = it - first
                    1f + peak * exp(-z2 * w2 * t) * (cos(w2 * s2 * t) + z2 / s2 * sin(w2 * s2 * t))
                }
            }
        }
    }
}
