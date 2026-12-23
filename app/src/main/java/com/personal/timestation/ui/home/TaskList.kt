package com.personal.timestation.ui.home

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.personal.timestation.model.TaskCard
import com.personal.timestation.ui.components.TaskCardView
import com.personal.timestation.ui.theme.Dimens
import com.personal.timestation.ui.theme.autoTaskColor
import kotlin.math.roundToInt

@Composable
internal fun TaskList(
    tasks: List<TaskCard>,
    onToggleComplete: (TaskCard) -> Unit,
    onOpenTask: (TaskCard) -> Unit,
    onReorderEntries: (List<String>) -> Unit,
    onStartFocus: (TaskCard) -> Unit,
    highlightOccurrenceId: String?,
    todayEpochDay: Long,
) {
    val list = rememberLazyListState()
    val displayed = remember(tasks) { tasks.sortedBy { it.completed } }
    val currentTasks by rememberUpdatedState(tasks)
    val currentDisplayed by rememberUpdatedState(displayed)
    val commitOrder by rememberUpdatedState(onReorderEntries)
    var preview by remember { mutableStateOf<List<String>?>(null) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragTop by remember { mutableFloatStateOf(0f) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    var landing by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var landingFraction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(landing) {
        if (landing != null) {
            animate(1f, 0f, animationSpec = tween(140)) { value, _ -> landingFraction = value }
            landing = null
        }
    }
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val threshold = with(density) { 4.dp.toPx() }
    val edge = with(density) { 42.dp.toPx() }
    val edgeScrollSpeed = with(density) { 660.dp.toPx() }

    val displayById = remember(displayed) { displayed.associateBy { it.occurrenceId } }
    val order = preview?.mapNotNull(displayById::get)
        ?.takeIf { it.size == displayed.size } ?: displayed
    val digits = displayed.count { !it.completed }.coerceAtLeast(1).toString().length
    val numberSize = rememberTextMeasurer().measure(
        "8".repeat(digits), style = TextStyle(fontSize = 12.sp), maxLines = 1,
    ).size.width
    val numberWidth = with(density) { numberSize.toDp() + 2.dp }

    fun movePreview() {
        val key = draggingKey ?: return
        val ids = preview ?: return
        val index = ids.indexOf(key)
        val rows = list.layoutInfo.visibleItemsInfo
        val current = rows.firstOrNull { it.key == key } ?: return
        // 等列表测量完成再读下一组位置，避免用过期索引重复换位。
        if (current.index != index) return
        val center = dragTop + current.size / 2f
        val completed = displayById[key]?.completed ?: return
        val neighbors = rows.filter { displayById[it.key]?.completed == completed }
        val target = if (center > current.offset + current.size / 2f) {
            neighbors.lastOrNull { it.index > index && center >= it.offset + it.size / 2f + threshold }
        } else {
            neighbors.firstOrNull { it.index < index && center <= it.offset + it.size / 2f - threshold }
        } ?: return
        if (minOf(index, target.index) <= list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        preview = ids.toMutableList().apply { add(target.index, removeAt(index)) }
    }
    val updatePreview by rememberUpdatedState(::movePreview)

    LaunchedEffect(draggingKey, edge, edgeScrollSpeed) {
        if (draggingKey == null) return@LaunchedEffect
        var previousFrame = withFrameNanos { it }
        while (draggingKey != null) {
            val frame = withFrameNanos { it }
            if (draggingKey == null) break
            // 按时间计速，避免高刷新率加快滚动，或在长帧后集中补滚。
            val seconds = (frame - previousFrame).coerceIn(0L, 32_000_000L) / 1_000_000_000f
            previousFrame = frame
            val bottom = list.layoutInfo.viewportEndOffset.toFloat()
            val amount = when {
                pointerY < edge -> -((edge - pointerY) / edge).coerceIn(0f, 1f)
                pointerY > bottom - edge -> ((pointerY - bottom + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            }
            if (amount != 0f) list.scrollBy(amount * edgeScrollSpeed * seconds)
            updatePreview()
        }
    }

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().pointerInput(touchSlop) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (list.isScrollInProgress) {
                    // 让列表接收刹停手势，同时阻止落在卡片上的点击。
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.firstOrNull { it.id == down.id && it.changedToUpIgnoreConsumed() }
                            ?.consume()
                    } while (event.changes.any { it.pressed })
                    return@awaitEachGesture
                }
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull {
                    down.position.y >= it.offset && down.position.y < it.offset + it.size
                } ?: return@awaitEachGesture
                val id = item.key as? String ?: return@awaitEachGesture
                var position = down.position
                val cancelled = withTimeoutOrNull(500L) {
                    while (true) {
                        // 等下一次事件，不能把卡片点击组件对本次按下的消费当作滚动。
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        position = change.position
                        if (!change.pressed || change.isConsumed || event.changes.count { it.pressed } != 1 ||
                            (position - down.position).getDistance() > touchSlop) break
                        val final = awaitPointerEvent(PointerEventPass.Final).changes
                            .firstOrNull { it.id == down.id }
                        if (final == null || final.isConsumed) break
                    }
                    true
                }
                if (cancelled != null || list.isScrollInProgress) return@awaitEachGesture
                val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                    ?: return@awaitEachGesture
                val initial = currentDisplayed
                val initialIds = initial.map { it.occurrenceId }
                if (id !in initialIds) return@awaitEachGesture
                val grab = position.y - row.offset
                preview = initialIds
                dragTop = row.offset.toFloat()
                pointerY = position.y
                draggingKey = id
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || currentDisplayed != initial) break
                        if (change.changedToUpIgnoreConsumed()) {
                            change.consume()
                            landingFraction = 1f
                            landing = id to dragTop
                            val final = preview
                            if (final != null && final != initialIds) {
                                val byId = currentTasks.associateBy { it.occurrenceId }
                                // 保留两个完成区在原始顺序中的槽位，取消完成时仍能回到原位置。
                                val done = final.mapNotNull(byId::get).filter { it.completed }.iterator()
                                val todo = final.mapNotNull(byId::get).filterNot { it.completed }.iterator()
                                commitOrder(currentTasks.map {
                                    if (it.completed) done.next().taskId else todo.next().taskId
                                })
                            }
                            break
                        }
                        if (!change.pressed || event.changes.count { it.pressed } != 1) break
                        pointerY = change.position.y
                        dragTop = pointerY - grab
                        change.consume()
                        updatePreview()
                    }
                } finally {
                    draggingKey = null
                    preview = null
                }
            }
        },
        contentPadding = PaddingValues(start = Dimens.ScreenPadding, end = Dimens.ScreenPadding, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(order, key = { _, item -> item.occurrenceId }) { index, card ->
            val dragging = draggingKey == card.occurrenceId
            val settling = landing?.first == card.occurrenceId
            TaskCardView(
                card = card,
                displayIndex = if (card.completed) null else index + 1,
                numberWidth = numberWidth,
                accent = card.colorArgb?.let(::Color) ?: autoTaskColor(card.sortOrder),
                onToggleComplete = { onToggleComplete(card) },
                onOpen = { onOpenTask(card) },
                onStartTimer = { onStartFocus(card) },
                modifier = if (dragging || settling) {
                    Modifier.zIndex(1f).offset {
                        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == card.occurrenceId }
                        val top = if (dragging) dragTop else landing?.second
                        val fraction = if (dragging) 1f else landingFraction
                        val offset = if (row != null && top != null) (top - row.offset) * fraction else 0f
                        IntOffset(0, offset.roundToInt())
                    }
                } else {
                    Modifier.animateItem(
                        fadeInSpec = null,
                        placementSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                        fadeOutSpec = null,
                    )
                },
                elevated = dragging,
                highlighted = highlightOccurrenceId == card.occurrenceId,
                todayEpochDay = todayEpochDay,
            )
        }
    }
}
