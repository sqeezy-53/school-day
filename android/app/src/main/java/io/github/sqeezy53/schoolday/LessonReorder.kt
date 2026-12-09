package io.github.sqeezy53.schoolday

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal class LessonReorder(val list: LazyListState, ids: List<String>) {
    var order by mutableStateOf(ids)
        private set
    var dragged by mutableStateOf<String?>(null)
        private set
    var top by mutableFloatStateOf(0f)
        private set
    var settling by mutableStateOf(false)
        private set
    private var target by mutableIntStateOf(0)
    private var source = 0
    private var draggedHeight = 0

    fun move(id: String, delta: Int) {
        val index = order.indexOf(id)
        val next = index + delta
        if (index >= 0 && next in order.indices) {
            order = order.toMutableList().apply { add(next, removeAt(index)) }
        }
    }

    fun begin(id: String) {
        if (dragged != null || settling) return
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        source = order.indexOf(id)
        target = source
        draggedHeight = row.size
        top = row.offset.toFloat()
        dragged = id
    }

    fun drag(amount: Float) {
        if (dragged == null || settling) return
        top += amount
        val center = top + draggedHeight / 2f
        val visible = list.layoutInfo.visibleItemsInfo
        val ahead = visible.lastOrNull {
            order.indexOf(it.key) > source && center > it.offset + it.size / 2f
        }
        val behind = visible.firstOrNull {
            order.indexOf(it.key) in 0 until source && center < it.offset + it.size / 2f
        }
        target = (ahead ?: behind)?.let { order.indexOf(it.key) } ?: source
    }

    fun rowShift(index: Int): Float {
        if (dragged == null) return 0f
        val stride = (draggedHeight + list.layoutInfo.mainAxisItemSpacing).toFloat()
        return when {
            index in (source + 1)..target -> -stride
            index in target until source -> stride
            else -> 0f
        }
    }

    suspend fun scrollAtEdge(zone: Float, maxSpeed: Float) {
        val layout = list.layoutInfo
        val center = top + draggedHeight / 2f
        val above = center - layout.viewportStartOffset - zone
        val below = center - layout.viewportEndOffset + zone
        val distance = when {
            above < 0f -> above
            below > 0f -> below
            else -> return
        }
        if (list.scrollBy((distance / zone).coerceIn(-1f, 1f) * maxSpeed) != 0f) drag(0f)
    }

    suspend fun drop(onDrop: (List<String>) -> Unit) {
        val id = dragged ?: return
        settling = true
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == order[target] }
        if (item != null) {
            val end = item.offset + if (target > source) item.size - draggedHeight else 0
            animate(top, end.toFloat(), animationSpec = tween(135, easing = FastOutSlowInEasing)) { value, _ ->
                top = value
            }
        }
        val changed = source != target
        if (changed) move(id, target - source)
        cancel()
        if (changed) onDrop(order)
    }

    fun cancel() {
        dragged = null
        settling = false
    }

    fun reset(ids: List<String>) {
        if (dragged == null) order = ids
    }
}

@Composable
internal fun rememberLessonReorder(ids: List<String>): LessonReorder {
    val list = rememberLazyListState()
    val state = remember(list, ids) { LessonReorder(list, ids) }
    val zone = with(LocalDensity.current) { 64.dp.toPx() }
    val speed = with(LocalDensity.current) { 11.dp.toPx() }
    LaunchedEffect(state, state.dragged, state.settling) {
        while (state.dragged != null && !state.settling && isActive) {
            withFrameNanos { }
            state.scrollAtEdge(zone, speed)
        }
    }
    return state
}

@Composable
internal fun reorderRow(
    state: LessonReorder,
    id: String,
    index: Int,
    enabled: Boolean,
    onDrop: (List<String>) -> Unit,
): Modifier {
    val active = state.dragged == id
    val pinnable = LocalPinnableContainer.current
    DisposableEffect(active, pinnable) {
        val pin = if (active) pinnable?.pin() else null
        onDispose { pin?.release() }
    }
    val shift by animateFloatAsState(state.rowShift(index), tween(135), label = "Позиция урока")
    val visual = Modifier.graphicsLayer {
        translationY = if (state.dragged == null) 0f else shift
        alpha = if (state.dragged == id) 0f else 1f
    }
    if (!enabled || state.order.size < 2) return visual
    val currentDrop by rememberUpdatedState(onDrop)
    val scope = rememberCoroutineScope()
    return visual.pointerInput(state, id) {
        detectDragGesturesAfterLongPress(
            onDragStart = { state.begin(id) },
            onDragEnd = { scope.launch { state.drop(currentDrop) } },
            onDragCancel = state::cancel,
            onDrag = { change, amount ->
                change.consume()
                if (state.dragged == id) state.drag(amount.y)
            },
        )
    }.semantics {
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction("Выше") {
                state.move(id, -1)
                onDrop(state.order)
                true
            })
            if (index < state.order.lastIndex) add(CustomAccessibilityAction("Ниже") {
                state.move(id, 1)
                onDrop(state.order)
                true
            })
        }
    }
}
