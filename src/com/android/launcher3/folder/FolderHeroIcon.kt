/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.folder

import android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.util.DisplayMetrics.DENSITY_XXXHIGH
import android.util.LruCache
import android.view.View
import androidx.annotation.WorkerThread
import com.android.launcher3.Flags
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.LauncherSettings.Favorites.DESKTOP_ICON_FLAG
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.BaseIconFactory
import com.android.launcher3.icons.BaseIconFactory.IconOptions
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.BitmapInfo.Companion.FLAG_THEMED
import com.android.launcher3.icons.FastBitmapDrawable
import com.android.launcher3.icons.GraphicsUtils
import com.android.launcher3.icons.IconShape
import com.android.launcher3.icons.IconThemeController
import com.android.launcher3.icons.SourceHint
import com.android.launcher3.icons.cache.LauncherActivityCachingLogic
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon.FLAG_AUTOMATED
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.CancellableTask
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors.MAIN_EXECUTOR
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import java.lang.ref.WeakReference

class FolderHeroIcon(private val host: View) {

    private val context = host.context
    private val themes = ThemeManager.INSTANCE[context]
    private var item: ItemInfo? = null
    private var size = 0
    private var icon: Icon? = null
    private var drawable: FastBitmapDrawable? = null
    private var task: CancellableTask<Icon>? = null

    fun get(item: ItemInfo?, size: Int): Drawable? {
        if (item !== this.item || size != this.size) {
            release()
            this.item = item
            this.size = size
        }
        if (item !is WorkspaceItemInfo || !canSharpen(item)) return null
        if (icon?.isCurrent(item) != true) {
            drawable = null
            val key = Key(ComponentKey(item.targetComponent, item.user), size)
            icon = (recent[key] ?: cache[key]?.get())?.takeIf { it.isCurrent(item) }
                ?.also { recent.put(key, it) }
            if (icon == null) {
                recent.remove(key)
                if (task == null) load(item, size)
                return null
            }
        }
        val made = icon!!
        val info = made.info ?: return null
        return (drawable
                ?: info.newIcon(
                        context,
                        if (themes.isIconThemeEnabled) FLAG_THEMED else 0,
                        made.iconShapeData,
                    )
                    .also { drawable = it })
            .apply { isDisabled = item.isDisabled }
    }

    fun release() {
        task?.cancel()
        task = null
        item = null
        size = 0
        icon = null
        drawable = null
    }

    private fun canSharpen(item: WorkspaceItemInfo) =
        item.itemType == Favorites.ITEM_TYPE_APPLICATION &&
            item.targetComponent != null &&
            !item.shouldShowPendingIcon() &&
            !item.isArchived &&
            !(Flags.enableAppAutomationIndicator() &&
                (item.runtimeStatusFlags and FLAG_AUTOMATED) != 0) &&
            !item.matchingLookupFlag.isVisuallyLessThan(DESKTOP_ICON_FLAG)

    private fun Icon.isCurrent(item: WorkspaceItemInfo) =
        source === item.bitmap && theme === themes.themeController && iconShape == themes.iconShape

    private fun load(item: WorkspaceItemInfo, size: Int) {
        val app = context.applicationContext
        val intent = item.intent
        val user = item.user
        val from = Icon(item.bitmap, themes.themeController, themes.iconShape)
        val key = Key(ComponentKey(item.targetComponent, user), size)
        task =
            CancellableTask<Icon>(
                    { render(app, intent, user, size, from) },
                    MAIN_EXECUTOR,
                    {
                        task = null
                        icon = it
                        if (it.info != null && it.isCurrent(item)) {
                            cache.values.removeAll { ref -> ref.get() == null }
                            cache[key] = WeakReference(it)
                            recent.put(key, it)
                        }
                        host.invalidate()
                    },
                )
                .also { MODEL_EXECUTOR.execute(it) }
    }

    private class Icon(
        val source: BitmapInfo,
        val theme: IconThemeController?,
        val iconShape: ShapeDelegate,
        val info: BitmapInfo? = null,
        val iconShapeData: IconShape? = null,
    )

    private data class Key(val component: ComponentKey, val size: Int)

    companion object {
        private val cache = HashMap<Key, WeakReference<Icon>>()
        private val recent =
            object : LruCache<Key, Icon>(4 shl 20) {
                override fun sizeOf(key: Key, value: Icon) =
                    value.info?.icon?.allocationByteCount ?: 0
            }
        private val shapes = HashMap<Pair<ShapeDelegate, Int>, WeakReference<IconShape>>()

        @JvmStatic
        fun onTrimMemory(level: Int) {
            if (level >= TRIM_MEMORY_BACKGROUND) recent.evictAll()
        }

        @WorkerThread
        private fun render(
            context: Context,
            intent: Intent,
            user: UserHandle,
            size: Int,
            from: Icon,
        ): Icon {
            try {
                val activity =
                    context.getSystemService(LauncherApps::class.java)?.resolveActivity(intent, user)
                        ?: return from
                val drawable =
                    LauncherAppState.getInstance(context)
                        .iconCache
                        .iconProvider
                        .getIcon(activity.activityInfo, DENSITY_XXXHIGH) ?: return from
                val info =
                    BaseIconFactory(
                            context,
                            DENSITY_XXXHIGH,
                            size,
                            Flags.enableLauncherIconShapes(),
                            from.theme,
                        )
                        .createBadgedIconBitmap(
                            drawable,
                            IconOptions()
                                .setUser(UserCache.INSTANCE[context].getUserInfo(user))
                                .setSourceHint(
                                    SourceHint(
                                        ComponentKey(activity.componentName, user),
                                        LauncherActivityCachingLogic,
                                    )
                                ),
                        )
                return Icon(
                    from.source,
                    from.theme,
                    from.iconShape,
                    info,
                    if (info.isFullBleed()) shapeFor(from.iconShape, size) else null,
                )
            } catch (e: Exception) {
                return from
            }
        }

        @WorkerThread
        private fun shapeFor(shape: ShapeDelegate, size: Int): IconShape =
            shapes[shape to size]?.get()
                ?: GraphicsUtils.generateIconShape(size, shape.getPath(size.toFloat())).also {
                    shapes[shape to size] = WeakReference(it)
                }
    }
}
