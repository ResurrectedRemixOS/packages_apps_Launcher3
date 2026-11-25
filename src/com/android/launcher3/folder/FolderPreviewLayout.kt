/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.launcher3.folder

import android.graphics.Path
import android.graphics.RectF
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath
import com.android.launcher3.icons.IconNormalizer.ICON_VISIBLE_AREA_FACTOR
import com.android.launcher3.model.data.ItemInfo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object FolderPreviewLayout {

    const val STACK_SIZE = 4
    const val CIRCLE_SIZE = 8

    // A big folder's padding, as a share of its card's shorter side, and how much of each app's
    // share of the card the app's icon fills.
    private const val BIG_PADDING = 0.08f
    const val BIG_ICON_FILL = 0.875f
    private const val PILL_SIDE_PADDING = 0.16f

    private const val NINE_ICON_SHARE = 0.20f
    private const val NINE_ROUND_ICON_SHARE = 0.18f
    private const val NINE_GAP_RATIO = 0.38f
    private const val NINE_ROUND_GAP_RATIO = 0.20f

    private const val CIRCLE_ICON_SHARE = 0.20f
    private const val CIRCLE_MARGIN = 0.06f
    const val CIRCLE_BUTTON_SHARE = 0.24f

    private const val LIST_PADDING = 0.06f
    private const val LIST_ICON_SHARE = 0.7f
    private const val LIST_ICON_MAX = 0.75f
    private const val LIST_ROW_INSET = 0.12f
    private const val LIST_LABEL_GAP = 0.25f
    private const val LIST_TEXT_SHARE = 0.42f

    private const val CORNER_SMOOTHING = 0.28f

    enum class Kind {
        SMALL_FOUR,
        SMALL_NINE,
        GRID,
        HIERARCHICAL,
        CIRCLE,
        LIST,
    }

    enum class CardShape {
        ICON_SHAPE,
        ROUND_RECT,
        CAPSULE,
        CIRCLE,
    }

    data class Spec
    @JvmOverloads
    constructor(
        val kind: Kind,
        val columns: Int,
        val rows: Int,
        val shape: CardShape,
        val stacks: Boolean,
        val iconFill: Float = BIG_ICON_FILL,
        val labels: Boolean = false,
        val roundIcons: Boolean = false,
    ) {
        val cells: Int
            get() = columns * rows

        val firstPageLoss: Int
            get() = if (kind == Kind.HIERARCHICAL) 3 else 0

        fun slots(page: Int) = cells - (if (page == 0) firstPageLoss else 0)

        fun start(page: Int) =
            when {
                page <= 0 -> 0
                stacks -> page * (cells - 1) - firstPageLoss
                else -> page * cells - firstPageLoss
            }

        fun plan(count: Int, page: Int): PagePlan {
            val s = start(page)
            val n = slots(page)
            val rem = maxOf(0, count - s)
            if (!stacks || rem <= n) return PagePlan(s, minOf(rem, n), 0)
            return PagePlan(s, n - 1, minOf(STACK_SIZE, rem - (n - 1)))
        }

        fun pageCount(count: Int): Int {
            if (kind == Kind.CIRCLE) return 1
            var p = 0
            while (p < count) {
                val pl = plan(count, p)
                if (pl.stacked == 0 && pl.start + pl.direct >= count) break
                p++
            }
            return p + 1
        }
    }

    data class PagePlan(val start: Int, val direct: Int, val stacked: Int)

    data class Metrics(
        val folderIconSize: Float,
        val tilePaddingMax: Float,
        val tileMinGap: Float,
        val stackPadding: Float,
        val labelHeight: Float,
        val labelGap: Float,
        val labelTextSize: Float,
    )

    data class ContentSelection(val directItems: List<ItemInfo>, val overviewItems: List<ItemInfo>)

    enum class ItemRole {
        DIRECT,
        OVERVIEW,
    }

    data class ItemPlacement
    @JvmOverloads
    constructor(
        val item: ItemInfo,
        val role: ItemRole,
        val bounds: RectF,
        val hitBounds: RectF? = null,
        val label: RectF? = null,
        val labelBeside: Boolean = false,
        val labelTextSize: Float = 0f,
        val hero: Boolean = false,
    ) {
        fun hitRect() = hitBounds ?: bounds
    }

    data class Stack(val cell: RectF, val slots: List<RectF>, val items: List<ItemInfo>)

    data class Grid(
        val columns: Int,
        val rows: Int,
        val startX: Float,
        val startY: Float,
        val itemSize: Float,
        val columnGap: Float,
        val rowGap: Float,
    ) {
        val capacity: Int
            get() = columns * rows
    }

    data class Snapshot
    @JvmOverloads
    constructor(
        val backgroundBounds: RectF,
        val overviewBounds: RectF?,
        val items: List<ItemPlacement>,
        val regularItemSize: Float = 0f,
        val stack: Stack? = null,
        val centerButton: RectF? = null,
    ) {
        fun withItems(items: List<ItemPlacement>) = copy(items = items)

        fun offset(dx: Float, dy: Float): Snapshot {
            fun RectF.moved() = RectF(this).also { it.offset(dx, dy) }
            return copy(
                backgroundBounds = backgroundBounds.moved(),
                overviewBounds = overviewBounds?.moved(),
                items =
                    items.map {
                        it.copy(
                            bounds = it.bounds.moved(),
                            hitBounds = it.hitBounds?.moved(),
                            label = it.label?.moved(),
                        )
                    },
                stack =
                    stack?.let {
                        it.copy(cell = it.cell.moved(), slots = it.slots.map { s -> s.moved() })
                    },
                centerButton = centerButton?.moved(),
            )
        }
    }

    private fun squareBounds(left: Float, top: Float, size: Float) =
        RectF(left, top, left + size, top + size)

    @JvmStatic
    fun smoothRoundRect(width: Float, height: Float, radius: Float, out: Path) {
        RoundedPolygon.rectangle(
                width = width,
                height = height,
                rounding = CornerRounding(radius, CORNER_SMOOTHING),
                centerX = width / 2,
                centerY = height / 2,
            )
            .toPath(out)
    }

    @JvmStatic
    fun selectItems(items: List<ItemInfo>, capacity: Int): ContentSelection {
        require(capacity > 0)

        if (items.size <= capacity) {
            return ContentSelection(directItems = items.toList(), overviewItems = emptyList())
        }

        val directItemCount = capacity - 1

        return ContentSelection(
            directItems = items.take(directItemCount),
            overviewItems =
                items
                    .drop(directItemCount)
                    .take(ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW),
        )
    }

    @JvmStatic
    fun calculateDirectPlacements(
        items: List<ItemInfo>,
        grid: Grid,
        isRtl: Boolean,
    ): List<ItemPlacement> {
        require(items.size <= grid.capacity)

        val placements =
            items.mapIndexed { index, item ->
                ItemPlacement(
                    item = item,
                    role = ItemRole.DIRECT,
                    bounds = calculateGridItemBounds(index, grid, isRtl),
                )
            }
        return placements
    }

    @JvmStatic
    fun calculateOverviewPlacements(
        items: List<ItemInfo>,
        overviewBounds: RectF,
        tileSize: Float,
        intrinsicIconSize: Float,
        isRtl: Boolean,
        folderColumnCount: Int,
    ): List<ItemPlacement> {
        require(items.size in 2..ClippedFolderIconLayoutRule.MAX_NUM_ITEMS_IN_PREVIEW)
        require(tileSize > 0f)
        require(intrinsicIconSize > 0f)
        require(folderColumnCount > 0)

        val layoutRule = ClippedFolderIconLayoutRule()
        layoutRule.init(tileSize.roundToInt(), intrinsicIconSize, isRtl, folderColumnCount)

        val placements =
            items.mapIndexed { index, item ->
                val params = layoutRule.computePreviewItemDrawingParams(index, items.size, null)
                val renderedIconSize = intrinsicIconSize * params.scale

                val left = overviewBounds.left + params.transX
                val top = overviewBounds.top + params.transY
                val iconBounds = squareBounds(left, top, renderedIconSize)

                ItemPlacement(item = item, role = ItemRole.OVERVIEW, bounds = iconBounds)
            }

        return placements
    }

    @JvmStatic
    fun calculateGrid(availableBounds: RectF, itemSize: Float, minGap: Float): Grid {
        require(itemSize > 0f)
        require(minGap >= 0f)

        val availableWidth = availableBounds.width()
        val availableHeight = availableBounds.height()
        require(availableWidth >= itemSize && availableHeight >= itemSize)

        val columns = ((availableWidth + minGap) / (itemSize + minGap)).toInt()
        val rows = ((availableHeight + minGap) / (itemSize + minGap)).toInt()

        val columnGap =
            if (columns > 1) {
                (availableWidth - columns * itemSize) / (columns - 1)
            } else {
                0f
            }

        val rowGap =
            if (rows > 1) {
                (availableHeight - rows * itemSize) / (rows - 1)
            } else {
                0f
            }

        val startX =
            if (columns > 1) availableBounds.left else availableBounds.centerX() - itemSize / 2f

        val startY =
            if (rows > 1) availableBounds.top else availableBounds.centerY() - itemSize / 2f

        return Grid(
            columns = columns,
            rows = rows,
            startX = startX,
            startY = startY,
            itemSize = itemSize,
            columnGap = columnGap,
            rowGap = rowGap,
        )
    }

    @JvmStatic
    fun calculateGridItemBounds(index: Int, grid: Grid, isRtl: Boolean): RectF {
        require(index in 0 until grid.capacity)

        val row = index / grid.columns
        val logicalColumn = index % grid.columns
        val column = if (isRtl) grid.columns - logicalColumn - 1 else logicalColumn
        val stepX = grid.itemSize + grid.columnGap
        val stepY = grid.itemSize + grid.rowGap

        return squareBounds(grid.startX + column * stepX, grid.startY + row * stepY, grid.itemSize)
    }

    /**
     * Places the apps a folder shows. A big folder shows one [page] of apps; a 1x1 folder shows its
     * first apps in one tile.
     */
    @JvmStatic
    fun calculateSnapshot(
        items: List<ItemInfo>,
        card: RectF,
        spec: Spec,
        metrics: Metrics,
        intrinsicIconSize: Float,
        isRtl: Boolean,
        folderColumnCount: Int,
        page: Int,
        count: Int,
    ): Snapshot =
        when (spec.kind) {
            Kind.SMALL_FOUR ->
                calculateSmallFour(
                    items,
                    card,
                    metrics,
                    intrinsicIconSize,
                    isRtl,
                    folderColumnCount,
                    page,
                )
            Kind.SMALL_NINE -> calculateSmallNine(items, card, spec, isRtl)
            Kind.CIRCLE -> calculateCirclePage(items, card, spec, metrics, isRtl, page, count)
            Kind.LIST -> calculateListPage(items, card, spec, metrics, isRtl, page, count)
            else -> calculateGridPage(items, card, spec, metrics, isRtl, page, count)
        }

    // Standard legacy 1x1 circular folder preview grid layout
    private fun calculateSmallFour(
        items: List<ItemInfo>,
        card: RectF,
        metrics: Metrics,
        intrinsicIconSize: Float,
        isRtl: Boolean,
        folderColumnCount: Int,
        page: Int,
    ): Snapshot {
        val padding = min(metrics.tilePaddingMax, min(card.width(), card.height()) / 4f)
        val availableBounds = RectF(card)
        availableBounds.inset(padding, padding)
        val itemSize =
            min(
                metrics.folderIconSize - 2 * padding,
                min(availableBounds.width(), availableBounds.height()),
            )
        val grid = calculateGrid(availableBounds, itemSize, metrics.tileMinGap)
        val snapshot =
            calculateTileSnapshot(
                items,
                card,
                grid,
                intrinsicIconSize,
                isRtl,
                folderColumnCount,
                page,
            )
        return snapshot.copy(regularItemSize = snapshot.items.firstOrNull()?.bounds?.width() ?: 0f)
    }

    private fun calculateTileSnapshot(
        items: List<ItemInfo>,
        backgroundBounds: RectF,
        grid: Grid,
        intrinsicIconSize: Float,
        isRtl: Boolean,
        folderColumnCount: Int,
        page: Int,
    ): Snapshot {
        val snapshotBounds = RectF(backgroundBounds)
        if (grid.capacity > 1) {
            val pageItems = items.drop(page.coerceAtLeast(0) * grid.capacity).take(grid.capacity)
            return Snapshot(snapshotBounds, null, calculateDirectPlacements(pageItems, grid, isRtl))
        }
        val selection = selectItems(items, grid.capacity)

        val directPlacements = calculateDirectPlacements(selection.directItems, grid, isRtl)

        if (selection.overviewItems.isEmpty()) {
            return Snapshot(snapshotBounds, null, directPlacements)
        }

        val overviewIndex = grid.capacity - 1
        val overviewBounds = calculateGridItemBounds(overviewIndex, grid, isRtl)

        val overviewPlacements =
            calculateOverviewPlacements(
                selection.overviewItems,
                overviewBounds,
                grid.itemSize,
                intrinsicIconSize,
                isRtl,
                folderColumnCount,
            )

        return Snapshot(snapshotBounds, overviewBounds, directPlacements + overviewPlacements)
    }

    private fun calculateSmallNine(
        items: List<ItemInfo>,
        card: RectF,
        spec: Spec,
        isRtl: Boolean,
    ): Snapshot {
        val side = min(card.width(), card.height())
        val shapeSize = side * if (spec.roundIcons) NINE_ROUND_ICON_SHARE else NINE_ICON_SHARE
        val gapRatio = if (spec.roundIcons) NINE_ROUND_GAP_RATIO else NINE_GAP_RATIO
        val padding = (side - spec.columns * shapeSize) / (2 * spec.columns * gapRatio + 2)
        val step = shapeSize + (side - 2 * padding - spec.columns * shapeSize) / spec.columns
        val itemSize = shapeSize / ICON_VISIBLE_AREA_FACTOR
        val placements =
            items.take(spec.cells).mapIndexed { index, item ->
                val logicalColumn = index % spec.columns
                val column = if (isRtl) spec.columns - logicalColumn - 1 else logicalColumn
                val centerX = card.centerX() + (column - (spec.columns - 1) / 2f) * step
                val centerY = card.centerY() + (index / spec.columns - (spec.rows - 1) / 2f) * step
                ItemPlacement(
                    item = item,
                    role = ItemRole.OVERVIEW,
                    bounds =
                        squareBounds(centerX - itemSize / 2f, centerY - itemSize / 2f, itemSize),
                )
            }
        return Snapshot(RectF(card), RectF(card), placements, itemSize)
    }

    private fun calculateCirclePage(
        items: List<ItemInfo>,
        card: RectF,
        spec: Spec,
        metrics: Metrics,
        isRtl: Boolean,
        page: Int,
        count: Int,
    ): Snapshot {
        val side = min(card.width(), card.height())
        val shapeSize =
            min(CIRCLE_ICON_SHARE * side * spec.iconFill / BIG_ICON_FILL, metrics.folderIconSize)
        val itemSize = shapeSize / ICON_VISIBLE_AREA_FACTOR
        val radius = side / 2f - CIRCLE_MARGIN * side - shapeSize / 2f
        val plan = spec.plan(count, page)
        val step = (if (isRtl) -2 else 2) * PI / maxOf(1, plan.direct)
        val placements =
            items.drop(plan.start).take(plan.direct).mapIndexed { index, item ->
                val angle = index * step - PI / 2
                val centerX = card.centerX() + radius * cos(angle).toFloat()
                val centerY = card.centerY() + radius * sin(angle).toFloat()
                ItemPlacement(
                    item = item,
                    role = ItemRole.DIRECT,
                    bounds =
                        squareBounds(centerX - itemSize / 2f, centerY - itemSize / 2f, itemSize),
                )
            }
        val button = side * CIRCLE_BUTTON_SHARE
        return Snapshot(
            RectF(card),
            null,
            placements,
            itemSize,
            centerButton =
                squareBounds(card.centerX() - button / 2f, card.centerY() - button / 2f, button),
        )
    }

    private fun calculateListPage(
        items: List<ItemInfo>,
        card: RectF,
        spec: Spec,
        metrics: Metrics,
        isRtl: Boolean,
        page: Int,
        count: Int,
    ): Snapshot {
        val padding = LIST_PADDING * min(card.width(), card.height())
        val columnWidth = (card.width() - 2 * padding) / spec.columns
        val rowHeight = (card.height() - 2 * padding) / spec.rows
        val shapeSize =
            min(
                LIST_ICON_SHARE * rowHeight * spec.iconFill / BIG_ICON_FILL,
                LIST_ICON_MAX * metrics.folderIconSize,
            )
        val itemSize = shapeSize / ICON_VISIBLE_AREA_FACTOR
        val inset = LIST_ROW_INSET * rowHeight
        val gap = LIST_LABEL_GAP * shapeSize
        val textSize = min(metrics.labelTextSize, LIST_TEXT_SHARE * rowHeight)
        val plan = spec.plan(count, page)
        val used = (plan.direct + spec.columns - 1) / spec.columns
        val spread =
            if (spec.pageCount(count) > 1) 0f
            else (card.height() - 2 * padding - used * rowHeight) / (used + 1)
        val placements =
            items.drop(plan.start).take(plan.direct).mapIndexed { index, item ->
                val logicalColumn = index % spec.columns
                val column = if (isRtl) spec.columns - logicalColumn - 1 else logicalColumn
                val row = index / spec.columns
                val left = card.left + padding + column * columnWidth
                val top = card.top + padding + spread * (row + 1) + row * rowHeight
                val share = RectF(left, top, left + columnWidth, top + rowHeight)
                val shapeLeft = if (isRtl) share.right - inset - shapeSize else share.left + inset
                val labelLeft = if (isRtl) share.left + inset else shapeLeft + shapeSize + gap
                val labelRight = if (isRtl) shapeLeft - gap else share.right - inset
                ItemPlacement(
                    item = item,
                    role = ItemRole.DIRECT,
                    bounds =
                        squareBounds(
                            shapeLeft + (shapeSize - itemSize) / 2f,
                            share.centerY() - itemSize / 2f,
                            itemSize,
                        ),
                    hitBounds = share,
                    label = RectF(labelLeft, share.top, labelRight, share.bottom),
                    labelBeside = true,
                    labelTextSize = textSize,
                )
            }
        return Snapshot(RectF(card), null, placements, itemSize)
    }

    // Super folders: laid out like a OnePlus big folder. A 2x2 holds three rows of three, each app
    // centered in an even share of the card, so a tall card spaces its rows out.
    private fun calculateGridPage(
        items: List<ItemInfo>,
        card: RectF,
        spec: Spec,
        metrics: Metrics,
        isRtl: Boolean,
        page: Int,
        count: Int,
    ): Snapshot {
        val padding = min(card.width(), card.height()) * BIG_PADDING
        val pill = spec.shape == CardShape.CAPSULE
        val sidePadding = if (pill) card.height() * PILL_SIDE_PADDING else padding
        val columnWidth = (card.width() - 2 * sidePadding) / spec.columns
        val rowHeight = (card.height() - 2 * padding) / spec.rows
        val label = if (spec.labels) metrics.labelHeight + metrics.labelGap else 0f
        val iconRow = max(0f, rowHeight - label)
        // An icon's shape fills ICON_VISIBLE_AREA_FACTOR of its bounds.
        val shapeSize = min(spec.iconFill * min(columnWidth, iconRow), metrics.folderIconSize)
        val itemSize = shapeSize / ICON_VISIBLE_AREA_FACTOR
        val columnGap = columnWidth - itemSize
        val rowGap = rowHeight - itemSize
        val plan = spec.plan(count, page)
        val used = plan.direct + if (plan.stacked > 0) 1 else 0
        val columns = if (pill && used in 1 until spec.columns) used else spec.columns
        val spread =
            if (columns == spec.columns) 0f
            else (card.width() - 2 * sidePadding - columns * columnWidth) / (columns + 1)
        val grid =
            Grid(
                columns,
                spec.rows,
                card.left + sidePadding + spread + columnGap / 2f,
                card.top + padding + (rowGap - label) / 2f,
                itemSize,
                columnGap + spread,
                rowGap,
            )
        val hero = spec.kind == Kind.HIERARCHICAL && page == 0
        val shown = items.drop(plan.start).take(plan.direct)
        val direct =
            if (hero) {
                calculateHeroPlacements(shown, grid, shapeSize + min(columnWidth, iconRow), isRtl)
            } else {
                calculateDirectPlacements(shown, grid, isRtl)
            }
        val placements =
            if (!spec.labels) direct
            else
                direct.mapIndexed { index, placement ->
                    val width = if (hero && index == 0) 2 * columnWidth else columnWidth
                    withLabel(placement, width, metrics)
                }
        val stackSlot = spec.slots(page) - 1
        val stack =
            if (plan.stacked == 0) null
            else
                calculateStack(
                    items.drop(plan.start + plan.direct).take(plan.stacked),
                    calculateGridItemBounds(
                        if (hero) heroPageCell(stackSlot, spec.columns) else stackSlot,
                        grid,
                        isRtl,
                    ),
                    shapeSize,
                    metrics.stackPadding,
                    isRtl,
                )
        if (stack == null) return Snapshot(RectF(card), null, placements, grid.itemSize)
        val stackedSize = stack.slots[0].width() / ICON_VISIBLE_AREA_FACTOR
        val stacked =
            stack.items.mapIndexed { index, item ->
                val slot = stack.slots[index]
                ItemPlacement(
                    item = item,
                    role = ItemRole.OVERVIEW,
                    bounds =
                        squareBounds(
                            slot.centerX() - stackedSize / 2f,
                            slot.centerY() - stackedSize / 2f,
                            stackedSize,
                        ),
                )
            }
        return Snapshot(RectF(card), stack.cell, placements + stacked, grid.itemSize, stack)
    }

    private fun calculateHeroPlacements(
        items: List<ItemInfo>,
        grid: Grid,
        heroShape: Float,
        isRtl: Boolean,
    ): List<ItemPlacement> =
        items.mapIndexed { index, item ->
            val bounds =
                if (index == 0) {
                    val first = calculateGridItemBounds(0, grid, isRtl)
                    val last = calculateGridItemBounds(grid.columns + 1, grid, isRtl)
                    val size = heroShape / ICON_VISIBLE_AREA_FACTOR
                    squareBounds(
                        (first.centerX() + last.centerX() - size) / 2f,
                        (first.centerY() + last.centerY() - size) / 2f,
                        size,
                    )
                } else {
                    calculateGridItemBounds(heroPageCell(index, grid.columns), grid, isRtl)
                }
            ItemPlacement(item = item, role = ItemRole.DIRECT, bounds = bounds, hero = index == 0)
        }

    private fun withLabel(placement: ItemPlacement, width: Float, metrics: Metrics): ItemPlacement {
        val bounds = placement.bounds
        val half = width / 2f - metrics.labelGap
        val top =
            bounds.centerY() + bounds.width() * ICON_VISIBLE_AREA_FACTOR / 2f + metrics.labelGap
        val label =
            RectF(bounds.centerX() - half, top, bounds.centerX() + half, top + metrics.labelHeight)
        return placement.copy(label = label, labelTextSize = metrics.labelTextSize)
    }

    private fun heroPageCell(slot: Int, columns: Int): Int {
        val free = slot - 1
        val beside = columns - 2
        return if (free < 2 * beside) free / beside * columns + 2 + free % beside
        else 2 * columns + free - 2 * beside
    }

    private fun calculateStack(
        items: List<ItemInfo>,
        cell: RectF,
        shapeSize: Float,
        padding: Float,
        isRtl: Boolean,
    ): Stack? {
        val size = shapeSize / 2f - 2 * padding
        if (size < 1f) return null
        val left = cell.centerX() - shapeSize / 2f + padding
        val top = cell.centerY() - shapeSize / 2f + padding
        val step = size + 2 * padding
        val slots =
            (0 until STACK_SIZE).map { index ->
                val column = if (isRtl) 1 - index % 2 else index % 2
                squareBounds(left + column * step, top + index / 2 * step, size)
            }
        return Stack(cell, slots, items)
    }
}
