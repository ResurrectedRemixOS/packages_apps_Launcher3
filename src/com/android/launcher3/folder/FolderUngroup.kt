/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.animation.AnimatorSet
import android.app.AlertDialog
import android.text.TextUtils
import android.util.Pair
import android.view.Gravity
import android.widget.Toast
import com.android.launcher3.CellLayout
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.GridOccupancy

object FolderUngroup {

    @JvmStatic
    fun confirm(launcher: Launcher, icon: FolderIcon) {
        if (!Utilities.isWorkspaceEditAllowed(launcher)) return
        val id = icon.mInfo.id
        val title = icon.mInfo.title
        val name =
            if (TextUtils.isEmpty(title)) launcher.getString(R.string.unnamed_folder) else title
        AlertDialog.Builder(launcher)
            .setTitle(launcher.getString(R.string.big_folder_ungroup_title, name))
            .setMessage(R.string.big_folder_ungroup_message)
            .setPositiveButton(R.string.big_folder_ungroup_confirm) { _, _ ->
                ungroup(launcher, id)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .apply { window?.setGravity(Gravity.BOTTOM) }
            .show()
    }

    private fun ungroup(launcher: Launcher, id: Int) {
        val icon = launcher.workspace.getViewByItemId(id) as? FolderIcon ?: return
        val info = icon.mInfo
        if (!Utilities.isWorkspaceEditAllowed(launcher) || launcher.isWorkspaceLoading) return
        if (info.container != CONTAINER_DESKTOP || !icon.isAttachedToWindow) return
        if (FolderLock.isSealed(info)) {
            FolderLock.unlock(launcher, icon, { ungroup(launcher, id) }, null)
            return
        }
        if (icon.folder.isOpen()) icon.folder.close(false)
        val apps = ArrayList(info.getContents())
        val pos = launcher.cellPosMapper.mapModelToPresenter(info)
        val workspace = launcher.workspace
        val home = workspace.getScreenWithId(pos.screenId) ?: return
        val rtl = Utilities.isRtl(launcher.resources)
        val plan = ArrayList<IntArray>(apps.size)
        val grid = occupancy(home)
        grid.markCells(pos.cellX, pos.cellY, info.spanX, info.spanY, false)
        val cx = pos.cellX + (info.spanX - 1) / 2f
        val cy = pos.cellY + (info.spanY - 1) / 2f
        val near =
            cells(home, rtl).sortedBy { (x, y) -> (x - cx) * (x - cx) + (y - cy) * (y - cy) }
        place(plan, apps.size, pos.screenId, grid, near)
        val order = workspace.screenOrder
        for (i in order.indexOf(pos.screenId) + 1 until order.size()) {
            val id = order[i]
            val cl = workspace.getScreenWithId(id)
            if (id >= 0 && cl != null) place(plan, apps.size, id, occupancy(cl), cells(cl, rtl))
        }
        while (plan.size < apps.size) {
            val placed = plan.size
            workspace.addExtraEmptyScreens()
            for (id in workspace.commitExtraEmptyScreens()) {
                val cl = workspace.getScreenWithId(id) ?: continue
                place(plan, apps.size, id, occupancy(cl), cells(cl, rtl))
            }
            if (plan.size == placed) break
        }
        if (plan.size < apps.size) {
            Toast.makeText(launcher, R.string.out_of_space, Toast.LENGTH_SHORT).show()
            return
        }
        apps.forEachIndexed { i, app ->
            val (screenId, x, y) = plan[i]
            launcher.modelWriter.moveItemInDatabase(app, CONTAINER_DESKTOP, screenId, x, y)
        }
        info.getContents().clear()
        launcher.removeItem(icon, info, true, "folder ungrouped")
        val (here, away) = apps.indices.partition { plan[it][0] == pos.screenId }
        MAIN_EXECUTOR.post {
            bind(launcher, away.map { apps[it] }, null)
            bind(launcher, here.map { apps[it] }, AnimatorSet())
        }
    }

    private fun bind(launcher: Launcher, items: List<ItemInfo>, anim: AnimatorSet?) =
        launcher.bindInflatedItems(
            items.map { Pair.create(it, launcher.itemInflater.inflateItem(it)) },
            anim,
        )

    private fun occupancy(cl: CellLayout) =
        GridOccupancy(cl.countX, cl.countY).also { cl.occupied.copyTo(it) }

    private fun cells(cl: CellLayout, rtl: Boolean) =
        (0 until cl.countY).flatMap { y ->
            (0 until cl.countX).map { x -> intArrayOf(if (rtl) cl.countX - 1 - x else x, y) }
        }

    private fun place(
        plan: MutableList<IntArray>,
        count: Int,
        screenId: Int,
        grid: GridOccupancy,
        cells: List<IntArray>,
    ) {
        for ((x, y) in cells) {
            if (plan.size == count) return
            if (grid.cells[x][y]) continue
            grid.cells[x][y] = true
            plan.add(intArrayOf(screenId, x, y))
        }
    }
}
