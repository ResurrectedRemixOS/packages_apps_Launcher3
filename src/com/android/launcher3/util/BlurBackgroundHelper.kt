/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.util

import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import com.android.launcher3.dagger.ActivityContextSingleton
import com.android.launcher3.folder.Folder
import com.android.launcher3.graphics.PathWrapper
import javax.inject.Inject

/**
 * Helper class that creates and updates the blur drawable used for folders and the homescreen
 * popup.
 *
 * Catalyxx: it also draws open folders' glass (quickstep's LauncherGlass), so the views here,
 * which also build without the platform's hidden APIs, only call into it.
 */
@ActivityContextSingleton
open class BlurBackgroundHelper
@Inject
constructor() {

    open fun prepareToOpenFolder(folder: Folder) {}

    open fun drawFolderBlur(canvas: Canvas, pathWrapper: PathWrapper?, view: View) {}

    open fun folderCloseComplete(folder: Folder) {}

    open fun isBlurEnabled() = false

    open fun isPopupBlurEnabled() = isBlurEnabled()

    open fun applyPopupBlurBackground(view: View) {}

    open fun getPopupBlurSurfaceColor(fallbackColor: Int) = fallbackColor

    /** Called as the home screen's drag layer is attached to its window. */
    open fun onHomeAttached(dragLayer: View) {}

    /** Called as the home screen's drag layer is detached from its window. */
    open fun onHomeDetached() {}

    /** Called as the home screen's window is shown and hidden. */
    open fun onHomeVisibilityChanged(visible: Boolean) {}

    /** Whether the glass [drawFolderBlur] draws replaces an open folder's own background. */
    open fun replacesFolderBackground(): Boolean = false

    class FolderCardPaint {
        @JvmField var fill = 0
        @JvmField var glass = false
        @JvmField var seen = 0
        @JvmField var outline = false
    }

    open fun drawFolderCard(
        canvas: Canvas,
        card: View,
        bounds: RectF,
        radius: Float,
        options: Int,
        plainColor: Int,
        out: FolderCardPaint,
    ) {
        out.fill = plainColor
        out.glass = false
    }

    open fun folderCardFill(card: View?, options: Int, plainColor: Int): Int = plainColor

    open fun folderCardOpacity(): Int = 20

    open fun onFolderCardDetached(card: View) {}
}
