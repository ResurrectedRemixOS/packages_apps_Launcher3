/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.popup

import android.view.ViewGroup
import android.widget.ImageView
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.folder.FolderLock
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.views.ActivityContext

object FolderLayoutRow {

    private class Choice(val layout: Int, val iconRes: Int, val labelRes: Int)

    private val LAYOUTS =
        listOf(
            Choice(
                FolderInfo.LAYOUT_GRID,
                R.drawable.ic_folder_layout_grid,
                R.string.big_folder_layout_grid,
            ),
            Choice(
                FolderInfo.LAYOUT_LARGE,
                R.drawable.ic_folder_layout_large,
                R.string.big_folder_layout_large,
            ),
            Choice(
                FolderInfo.LAYOUT_HIERARCHICAL,
                R.drawable.ic_folder_layout_hierarchical,
                R.string.big_folder_layout_hierarchical,
            ),
            Choice(
                FolderInfo.LAYOUT_CIRCLE,
                R.drawable.ic_folder_layout_circle,
                R.string.big_folder_layout_circle,
            ),
            Choice(
                FolderInfo.LAYOUT_LIST,
                R.drawable.ic_folder_layout_list,
                R.string.big_folder_layout_list,
            ),
        )

    fun addTo(popup: PopupContainer<*>, icon: FolderIcon) {
        val info = icon.mInfo
        if (info.container != CONTAINER_DESKTOP || info.spanX < 2 || info.spanY < 2) return
        if (FolderLock.isSealed(info)) return
        val activityContext: ActivityContext = ActivityContext.lookupContext(icon.context)
        val row: ViewGroup = popup.inflateAndAdd(R.layout.folder_layout_row, popup)
        val current = info.folderLayout
        for (entry in LAYOUTS) {
            val button: ImageView = popup.inflateAndAdd(R.layout.folder_layout_button, row)
            button.setImageResource(entry.iconRes)
            button.contentDescription = button.context.getString(entry.labelRes)
            button.tooltipText = button.contentDescription
            button.isSelected = entry.layout == current
            button.setOnClickListener {
                AbstractFloatingView.closeAllOpenViews(activityContext)
                if (!Utilities.isWorkspaceEditAllowed(it.context)) return@setOnClickListener
                icon.setFolderLayout(entry.layout)
            }
        }
    }
}
