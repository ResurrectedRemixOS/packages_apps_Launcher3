/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.content.Context
import android.graphics.Color
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.Utilities
import com.android.launcher3.model.IModelWriter
import com.android.launcher3.model.data.FolderInfo

object FolderStyle {

    const val GLASS_FOLLOW = 0
    const val GLASS_ON = 1
    const val GLASS_OFF = 2

    const val BADGES_FOLLOW = 0
    const val BADGES_DOTS = 1
    const val BADGES_COUNTS = 2
    const val BADGES_NONE = 3

    const val PALETTE_SIZE = 7
    const val OPACITY_STEP = 10
    const val CORNER_MAX = Float.POSITIVE_INFINITY

    @JvmField val CORNER_STOPS = intArrayOf(1, 2, 3, 0, 4, 5, 6)
    @JvmField val ICON_STOPS = intArrayOf(1, 2, 3, 0, 4, 5)

    private val CORNER_FACTORS = floatArrayOf(1f, 0f, 0.5f, 0.75f, 1.5f, 2f, CORNER_MAX)
    private val ICON_FACTORS = floatArrayOf(1f, 0.7f, 0.8f, 0.9f, 1.07f, 1.14f)

    private fun field(o: Int, mask: Int, shift: Int) = (o and mask) ushr shift

    @JvmStatic
    fun glass(o: Int): Int {
        val v = field(o, FolderInfo.STYLE_GLASS_MASK, FolderInfo.STYLE_GLASS_SHIFT)
        return if (v > GLASS_OFF) GLASS_FOLLOW else v
    }

    @JvmStatic
    fun opacity(o: Int): Int {
        val v = field(o, FolderInfo.STYLE_OPACITY_MASK, FolderInfo.STYLE_OPACITY_SHIFT)
        return if (v in 1..11) (v - 1) * OPACITY_STEP else -1
    }

    @JvmStatic
    fun colorIndex(o: Int) = field(o, FolderInfo.STYLE_COLOR_MASK, FolderInfo.STYLE_COLOR_SHIFT)

    @JvmStatic fun border(o: Int) = (o and FolderInfo.STYLE_BORDER) != 0

    @JvmStatic
    fun cornerFactor(o: Int) =
        CORNER_FACTORS.getOrElse(
            field(o, FolderInfo.STYLE_CORNERS_MASK, FolderInfo.STYLE_CORNERS_SHIFT)
        ) {
            1f
        }

    @JvmStatic
    fun iconFactor(o: Int) =
        ICON_FACTORS.getOrElse(
            field(o, FolderInfo.STYLE_ICON_SIZE_MASK, FolderInfo.STYLE_ICON_SIZE_SHIFT)
        ) {
            1f
        }

    @JvmStatic fun appNames(o: Int) = (o and FolderInfo.STYLE_APP_NAMES) != 0

    @JvmStatic fun hideName(o: Int) = (o and FolderInfo.STYLE_HIDE_NAME) != 0

    @JvmStatic fun noNameShadow(o: Int) = (o and FolderInfo.STYLE_NO_NAME_SHADOW) != 0

    @JvmStatic
    fun badges(o: Int) = field(o, FolderInfo.STYLE_BADGES_MASK, FolderInfo.STYLE_BADGES_SHIFT)

    @JvmStatic fun tapOpensFolder(o: Int) = (o and FolderInfo.STYLE_TAP_OPENS_FOLDER) != 0

    @JvmStatic
    fun counts(context: Context, o: Int) =
        when (badges(o)) {
            BADGES_FOLLOW -> LauncherPrefs.NOTIFICATION_BADGE_COUNT.get(context)
            BADGES_COUNTS -> true
            else -> false
        }

    @JvmStatic
    fun plainColor(context: Context, o: Int, themeColor: Int): Int {
        val night = Utilities.isDarkTheme(context)
        return when (colorIndex(o)) {
            1 -> Color.WHITE
            2 -> 0xFF1D1A1F.toInt()
            3 ->
                context.getColor(
                    if (night) android.R.color.system_accent1_700
                    else android.R.color.system_accent1_200
                )
            4 ->
                context.getColor(
                    if (night) android.R.color.system_accent3_700
                    else android.R.color.system_accent3_200
                )
            5 -> 0xFF4C7DFF.toInt()
            6 -> 0xFF2ED47A.toInt()
            7 -> 0xFFFF6B8B.toInt()
            else -> themeColor
        }
    }

    @JvmStatic
    fun reset(info: FolderInfo, writer: IModelWriter?) =
        info.setOptionField(FolderInfo.STYLE_MASK, 0, 0, writer)
}
