/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.animation.TimeInterpolator
import android.content.Context
import com.android.launcher3.anim.SpringAnimationBuilder

class FolderSpring(@JvmField val duration: Long, @JvmField val interpolator: TimeInterpolator) {

    companion object {
        private var cached: FolderSpring? = null

        @JvmStatic
        fun get(context: Context): FolderSpring =
            cached
                ?: SpringAnimationBuilder(context.applicationContext)
                    .setStartValue(0f)
                    .setEndValue(1f)
                    .setStiffness(195f)
                    .setDampingRatio(0.85f)
                    .setMinimumVisibleChange(0.002f)
                    .computeParams()
                    .let { spring ->
                        FolderSpring(
                            spring.duration,
                            TimeInterpolator { if (it >= 1f) 1f else spring.getInterpolatedValue(it) },
                        )
                    }
                    .also { cached = it }
    }
}
