/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.animation.Animator
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.util.Pair
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.Interpolator
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import com.android.app.animation.Interpolators
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.Insettable
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.popup.PopupData
import com.android.launcher3.popup.PopupDataSource
import com.android.launcher3.util.Themes
import com.android.launcher3.views.AbstractSlideInView
import kotlin.math.min
import kotlin.math.roundToInt

class FolderStyleSheet(context: Context, attrs: AttributeSet?) :
    AbstractSlideInView<Launcher>(context, attrs, 0), Insettable {

    private val blurHelper = mActivityContext.activityComponent.getBlurBackgroundHelper()
    private val insets = Rect()
    private val cardRect = Rect()
    private val iconRect = Rect()
    private val swatchViews = ArrayList<View>()
    private val swatchFills = ArrayList<GradientDrawable>()
    private val swatchRings = ArrayList<GradientDrawable>()
    private val glassIds =
        intArrayOf(
            R.id.folder_style_glass_follow,
            R.id.folder_style_glass_on,
            R.id.folder_style_glass_off,
        )
    private val badgeIds =
        intArrayOf(
            R.id.folder_style_badges_follow,
            R.id.folder_style_badges_dots,
            R.id.folder_style_badges_counts,
            R.id.folder_style_badges_none,
        )

    private lateinit var title: TextView
    private lateinit var scroll: ScrollView
    private lateinit var swatches: LinearLayout
    private lateinit var imageReset: View
    private lateinit var glass: RadioGroup
    private lateinit var opacity: SeekBar
    private lateinit var corners: SeekBar
    private lateinit var cornersTitle: View
    private lateinit var iconSize: SeekBar
    private lateinit var iconSizeTitle: View
    private lateinit var border: CompoundButton
    private lateinit var appNames: CompoundButton
    private lateinit var name: CompoundButton
    private lateinit var nameShadow: CompoundButton
    private lateinit var badges: RadioGroup
    private lateinit var tap: CompoundButton
    private lateinit var tapSummary: View

    private var icon: FolderIcon? = null
    private var contentPaddingBottom = 0
    private var binding = false
    private var liftChecked = false
    private var lifted = false
    private var liftAnim: Animator? = null
    private var returning = false
    private var returnFrom = 0f
    private var returnShift = 0f

    val content: View
        get() = mContent

    override fun onFinishInflate() {
        super.onFinishInflate()
        mContent = findViewById(R.id.folder_style_content)
        mContent.background =
            context.getDrawable(R.drawable.bg_rounded_corner_bottom_sheet)?.mutate()
        contentPaddingBottom = mContent.paddingBottom
        title = findViewById(R.id.folder_style_title)
        scroll = findViewById(R.id.folder_style_scroll)
        swatches = findViewById(R.id.folder_style_swatches)
        imageReset = findViewById(R.id.folder_style_image_reset)
        glass = findViewById(R.id.folder_style_glass)
        opacity = findViewById(R.id.folder_style_opacity)
        corners = findViewById(R.id.folder_style_corners)
        cornersTitle = findViewById(R.id.folder_style_corners_title)
        iconSize = findViewById(R.id.folder_style_icon_size)
        iconSizeTitle = findViewById(R.id.folder_style_icon_size_title)
        border = findViewById(R.id.folder_style_border)
        appNames = findViewById(R.id.folder_style_app_names)
        name = findViewById(R.id.folder_style_name)
        nameShadow = findViewById(R.id.folder_style_name_shadow)
        badges = findViewById(R.id.folder_style_badges)
        tap = findViewById(R.id.folder_style_tap)
        tapSummary = findViewById(R.id.folder_style_tap_summary)

        findViewById<View>(R.id.folder_style_reset).setOnClickListener { reset() }
        buildSwatches()
        findViewById<View>(R.id.folder_style_image_choose).setOnClickListener {
            thumbnail(PopupDataSource.setFolderThumbnailPopupData)
        }
        imageReset.setOnClickListener { thumbnail(PopupDataSource.resetFolderThumbnailPopupData) }
        glass.setOnCheckedChangeListener { _, id ->
            val mode = glassIds.indexOf(id)
            if (mode >= 0) setField(FolderInfo.STYLE_GLASS_MASK, FolderInfo.STYLE_GLASS_SHIFT, mode)
        }
        badges.setOnCheckedChangeListener { _, id ->
            val mode = badgeIds.indexOf(id)
            if (mode >= 0) {
                setField(FolderInfo.STYLE_BADGES_MASK, FolderInfo.STYLE_BADGES_SHIFT, mode)
            }
        }
        onSeek(opacity) {
            setField(FolderInfo.STYLE_OPACITY_MASK, FolderInfo.STYLE_OPACITY_SHIFT, it + 1)
        }
        onSeek(corners) {
            setField(
                FolderInfo.STYLE_CORNERS_MASK,
                FolderInfo.STYLE_CORNERS_SHIFT,
                FolderStyle.CORNER_STOPS[it],
            )
        }
        onSeek(iconSize) {
            setField(
                FolderInfo.STYLE_ICON_SIZE_MASK,
                FolderInfo.STYLE_ICON_SIZE_SHIFT,
                FolderStyle.ICON_STOPS[it],
            )
        }
        border.setOnCheckedChangeListener { _, on -> setFlag(FolderInfo.STYLE_BORDER, on) }
        appNames.setOnCheckedChangeListener { _, on -> setFlag(FolderInfo.STYLE_APP_NAMES, on) }
        name.setOnCheckedChangeListener { _, on ->
            setFlag(FolderInfo.STYLE_HIDE_NAME, !on)
            updateEnabled()
        }
        nameShadow.setOnCheckedChangeListener { _, on ->
            setFlag(FolderInfo.STYLE_NO_NAME_SHADOW, !on)
        }
        tap.setOnCheckedChangeListener { _, on -> setFlag(FolderInfo.STYLE_TAP_OPENS_FOLDER, on) }
    }

    fun show(icon: FolderIcon) {
        this.icon = icon
        val themeColor = Themes.getAttrColor(icon.context, R.attr.folderPreviewColor)
        swatchFills.forEachIndexed { index, fill ->
            fill.setColor(
                FolderStyle.plainColor(
                    icon.context,
                    index shl FolderInfo.STYLE_COLOR_SHIFT,
                    themeColor,
                )
            )
        }
        bind()
        attachToContainer()
        post { applySheetBlur() }
        mIsOpen = true
        setUpDefaultOpenAnimation().start()
    }

    private fun buildSwatches() {
        val size = dp(SWATCH_DP)
        val inset = dp(SWATCH_INSET_DP)
        val ringColor = Themes.getAttrColor(context, android.R.attr.textColorPrimary)
        for (index in 0..FolderStyle.PALETTE_SIZE) {
            if (index > 0) {
                swatches.addView(Space(context), LinearLayout.LayoutParams(0, 0, 1f))
            }
            val fill = GradientDrawable()
            fill.shape = GradientDrawable.OVAL
            fill.setStroke(dp(1f), SWATCH_EDGE)
            val ring = GradientDrawable()
            ring.shape = GradientDrawable.OVAL
            ring.setStroke(dp(2f), ringColor)
            ring.alpha = 0
            val layers = LayerDrawable(arrayOf(ring, fill))
            layers.setLayerInset(1, inset, inset, inset, inset)
            val swatch = View(context)
            swatch.background = layers
            swatch.contentDescription = context.getString(SWATCH_NAMES[index])
            swatch.setOnClickListener { pickColor(index) }
            swatches.addView(swatch, LinearLayout.LayoutParams(size, size))
            swatchViews.add(swatch)
            swatchFills.add(fill)
            swatchRings.add(ring)
        }
    }

    private fun bind() {
        val info = icon?.mInfo ?: return
        val o = info.options
        binding = true
        selectSwatch(FolderStyle.colorIndex(o))
        imageReset.visibility =
            if (info.hasOption(FolderInfo.FLAG_CUSTOM_THUMBNAIL)) View.VISIBLE else View.GONE
        glass.check(glassIds[FolderStyle.glass(o)])
        val own = FolderStyle.opacity(o)
        opacity.progress =
            ((if (own >= 0) own else blurHelper.folderCardOpacity()) /
                    FolderStyle.OPACITY_STEP.toFloat())
                .roundToInt()
        corners.progress =
            position(
                FolderStyle.CORNER_STOPS,
                info.getOptionField(FolderInfo.STYLE_CORNERS_MASK, FolderInfo.STYLE_CORNERS_SHIFT),
            )
        iconSize.progress =
            position(
                FolderStyle.ICON_STOPS,
                info.getOptionField(
                    FolderInfo.STYLE_ICON_SIZE_MASK,
                    FolderInfo.STYLE_ICON_SIZE_SHIFT,
                ),
            )
        border.isChecked = FolderStyle.border(o)
        appNames.isChecked = FolderStyle.appNames(o)
        name.isChecked = !FolderStyle.hideName(o)
        nameShadow.isChecked = !FolderStyle.noNameShadow(o)
        badges.check(badgeIds[FolderStyle.badges(o)])
        tap.isChecked = FolderStyle.tapOpensFolder(o)
        binding = false
        updateEnabled()
    }

    private fun updateEnabled() {
        val icon = icon ?: return
        val spanX = icon.currentSpanX
        val spanY = icon.currentSpanY
        val small = spanX <= 1 && spanY <= 1
        val layout =
            if (spanX >= 2 && spanY >= 2) icon.mInfo.folderLayout else FolderInfo.LAYOUT_GRID
        val circle = layout == FolderInfo.LAYOUT_CIRCLE
        val pill = spanY == 1 && spanX >= 2
        enable(!small && !pill && !circle, corners, cornersTitle)
        enable(!small && !circle && layout != FolderInfo.LAYOUT_LIST, appNames)
        enable(!small, iconSize, iconSizeTitle, tap, tapSummary)
        enable(name.isChecked, nameShadow)
    }

    private fun enable(on: Boolean, vararg views: View) {
        for (view in views) view.isEnabled = on
    }

    private fun pickColor(index: Int) {
        setField(FolderInfo.STYLE_COLOR_MASK, FolderInfo.STYLE_COLOR_SHIFT, index)
        selectSwatch(index)
    }

    private fun selectSwatch(index: Int) {
        swatchViews.forEachIndexed { i, view ->
            view.isSelected = i == index
            swatchRings[i].alpha = if (i == index) 255 else 0
        }
    }

    private fun reset() {
        val icon = icon ?: return
        FolderStyle.reset(icon.mInfo, mActivityContext.modelWriter)
        icon.onStyleChanged()
        bind()
    }

    private fun thumbnail(data: PopupData) {
        val icon = icon ?: return
        if (mIsOpen) data.popupAction(mActivityContext, icon.mInfo, icon)
    }

    private fun setField(mask: Int, shift: Int, value: Int) {
        val icon = icon ?: return
        if (binding) return
        icon.mInfo.setOptionField(mask, shift, value, mActivityContext.modelWriter)
        icon.onStyleChanged()
    }

    private fun setFlag(flag: Int, on: Boolean) {
        val icon = icon ?: return
        if (binding) return
        icon.mInfo.setOption(flag, on, mActivityContext.modelWriter)
        icon.onStyleChanged()
    }

    private fun onSeek(bar: SeekBar, change: (Int) -> Unit) {
        bar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) change(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {}

                override fun onStopTrackingTouch(seekBar: SeekBar) {}
            }
        )
    }

    private fun applySheetBlur() {
        val surface = mContent.background
        if (surface is GradientDrawable) {
            surface.color?.let {
                surface.setColor(blurHelper.getPopupBlurSurfaceColor(it.defaultColor))
            }
        }
        blurHelper.applyPopupBlurBackground(mContent)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val lp = scroll.layoutParams
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val max = (MAX_SCROLL_SHARE * popupContainer.height).toInt()
        if (max > 0 && scroll.measuredHeight > max) {
            lp.height = max
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        setTranslationShift(mTranslationShift)
        if (!liftChecked) {
            liftChecked = true
            lift()
        }
    }

    private fun lift() {
        val icon = icon ?: return
        val launcher = mActivityContext
        if (icon.mInfo.container != CONTAINER_DESKTOP || !launcher.isInState(LauncherState.NORMAL)) {
            return
        }
        icon.folderBackground.getTargetBounds(cardRect)
        launcher.dragLayer.getDescendantRectRelativeToSelf(icon, iconRect)
        cardRect.offset(iconRect.left, iconRect.top)
        val rise = min(iconRect.bottom + dp(LIFT_GAP_DP) - top, cardRect.top - insets.top)
        if (rise > 0) {
            lifted = true
            moveWorkspace(-rise.toFloat(), true)
        }
    }

    private fun moveWorkspace(to: Float, animate: Boolean) {
        liftAnim?.cancel()
        liftAnim = null
        val workspace = mActivityContext.workspace
        if (!animate) {
            workspace.translationY = to
            return
        }
        val anim = ObjectAnimator.ofFloat(workspace, View.TRANSLATION_Y, to)
        anim.duration = LIFT_DURATION
        anim.interpolator = Interpolators.FAST_OUT_SLOW_IN
        anim.start()
        liftAnim = anim
    }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            mNoIntercept = popupContainer.isEventOverView(scroll, ev) && scroll.scrollY > 0
        }
        return super.onControllerInterceptTouchEvent(ev)
    }

    override fun setInsets(insets: Rect) {
        this.insets.set(insets)
        setPadding(insets.left, 0, insets.right, 0)
        mContent.setPadding(
            mContent.paddingLeft,
            mContent.paddingTop,
            mContent.paddingRight,
            contentPaddingBottom + insets.bottom,
        )
    }

    override fun handleClose(animate: Boolean) {
        if (lifted) {
            lifted = false
            val launcher = mActivityContext
            if (
                animate &&
                    mTranslationShift < TRANSLATION_SHIFT_CLOSED &&
                    launcher.isInState(LauncherState.NORMAL) &&
                    !launcher.stateManager.isInTransition
            ) {
                liftAnim?.cancel()
                liftAnim = null
                returnFrom = launcher.workspace.translationY
                returnShift = mTranslationShift
                returning = true
            } else {
                moveWorkspace(0f, false)
            }
        }
        handleClose(animate, CLOSE_DURATION)
    }

    override fun setTranslationShift(translationShift: Float) {
        super.setTranslationShift(translationShift)
        if (returning) {
            mActivityContext.workspace.translationY =
                returnFrom * ((1 - translationShift) / (1 - returnShift)).coerceIn(0f, 1f)
        }
    }

    override fun onCloseComplete() {
        if (returning) {
            returning = false
            mActivityContext.workspace.translationY = 0f
        }
        super.onCloseComplete()
    }

    override fun getIdleInterpolator(): Interpolator = Interpolators.FAST_OUT_SLOW_IN

    override fun isOfType(type: Int) = (type and AbstractFloatingView.TYPE_FOLDER_STYLE_SHEET) != 0

    override fun getAccessibilityTarget(): Pair<View, String> =
        Pair.create(title, title.text.toString())

    private fun dp(value: Float) = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val CLOSE_DURATION = 200L
        private const val LIFT_DURATION = 250L
        private const val LIFT_GAP_DP = 16f
        private const val MAX_SCROLL_SHARE = 0.45f
        private const val SWATCH_DP = 40f
        private const val SWATCH_INSET_DP = 4f
        private const val SWATCH_EDGE = 0x33808080

        private val SWATCH_NAMES =
            intArrayOf(
                R.string.big_folder_style_color_theme,
                R.string.big_folder_style_color_white,
                R.string.big_folder_style_color_black,
                R.string.big_folder_style_color_accent,
                R.string.big_folder_style_color_tertiary,
                R.string.big_folder_style_color_blue,
                R.string.big_folder_style_color_green,
                R.string.big_folder_style_color_pink,
            )

        private fun position(stops: IntArray, stored: Int): Int {
            val index = stops.indexOf(stored)
            return if (index >= 0) index else stops.indexOf(0)
        }

        @JvmStatic
        fun show(launcher: Launcher, icon: FolderIcon) {
            val sheet =
                launcher.layoutInflater.inflate(
                    R.layout.folder_style_sheet,
                    launcher.dragLayer,
                    false,
                ) as FolderStyleSheet
            sheet.show(icon)
        }
    }
}
