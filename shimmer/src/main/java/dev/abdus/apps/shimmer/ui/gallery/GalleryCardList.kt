package dev.abdus.apps.shimmer.ui.gallery

import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import android.view.MotionEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.navigation.tabContentPadding
import dev.abdus.apps.shimmer.ui.theme.Spacing
import kotlin.math.roundToInt

private data class DraggedCard(val id: String, val pointer: Offset, val slotHeight: Int)

/** 列表父节点捕获长按；卡片中的按钮短按和普通滚动在触发前照常处理。 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun GalleryCardList(sources: List<SourceItem>, enabled: Boolean, saving: Boolean, contentPadding: PaddingValues,
                    onReorder: (List<String>) -> Unit, content: @Composable (SourceItem, Boolean) -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var deadline by remember { mutableStateOf<Job?>(null) }
    var heldId by remember { mutableIntStateOf(-1) }
    var suppressInput by remember { mutableStateOf(false) }
    var point by remember { mutableStateOf(Offset.Zero) }
    var holdGate by remember { mutableStateOf<GalleryHoldGate?>(null) }
    val touchSlop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val sourceIds = remember(sources) { sources.map { it.id } }
    val byId = remember(sources) { sources.associateBy { it.id } }
    var draft by remember { mutableStateOf<List<String>?>(null) }
    var dragged by remember { mutableStateOf<DraggedCard?>(null) }
    var height by remember { mutableIntStateOf(0) }
    val currentSources by rememberUpdatedState(sourceIds)
    val commit by rememberUpdatedState(onReorder)
    val shown = remember(sourceIds, draft) { GalleryCardOrder.reconcile(sourceIds, draft ?: sourceIds) }

    fun cancelDrag() { dragged = null; draft = null }
    fun cancelHold() { deadline?.cancel(); deadline = null; heldId = -1; holdGate = null }
    fun localPoint(event: MotionEvent, index: Int): Offset {
        val layout = coordinates ?: return Offset(Float.NaN, Float.NaN)
        return layout.localPositionOf(layout.findRootCoordinates(), Offset(event.getX(index), event.getY(index)))
    }
    fun slots(): List<GalleryCardOrder.Slot> {
        val layout = state.layoutInfo
        return layout.visibleItemsInfo.map { GalleryCardOrder.Slot(it.key as String,
            (it.offset - layout.viewportStartOffset).toFloat(), (it.offset - layout.viewportStartOffset + it.size).toFloat()) }
    }
    fun moveAtPointer() {
        val active = dragged ?: return
        val ids = draft ?: return
        val over = GalleryCardOrder.over(ids, active.id, active.pointer.y, slots()) ?: return
        draft = GalleryCardOrder.move(ids, active.id, over)
    }
    LaunchedEffect(sourceIds, enabled, saving) {
        if (!enabled || (dragged != null && draft?.toSet() != sourceIds.toSet())) { cancelHold(); cancelDrag() }
        if (dragged == null && !saving) draft = null
    }
    LaunchedEffect(dragged?.id) {
        if (dragged == null) return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (dragged != null) {
            val frame = withFrameNanos { it }
            val active = dragged ?: break
            val delta = GalleryCardOrder.scrollDelta(active.pointer.y, height.toFloat(),
                with(density) { 64.dp.toPx() }, (frame - lastFrame) / 1_000_000_000f) * density.density
            lastFrame = frame
            if (delta != 0f) state.scrollBy(delta)
            moveAtPointer()
        }
    }
    DisposableEffect(Unit) { onDispose { deadline?.cancel() } }
    val touch by rememberUpdatedState<(MotionEvent) -> Unit>({ event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelHold(); suppressInput = false
                if (enabled) {
                    point = localPoint(event, 0)
                    val hit = slots().firstOrNull { point.y in it.top..it.bottom }
                    if (hit != null && point.x.isFinite()) {
                        heldId = event.getPointerId(0)
                        holdGate = GalleryHoldGate(event.eventTime, point.x, point.y, touchSlop)
                        deadline = scope.launch {
                            delay(GalleryCardOrder.HOLD_MILLIS)
                            if (holdGate?.valid == true && hit.id in currentSources && heldId >= 0) {
                                suppressInput = true
                                draft = currentSources.toList()
                                dragged = DraggedCard(hit.id, point, (hit.bottom - hit.top).roundToInt())
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(heldId)
                if (index >= 0) {
                    point = localPoint(event, index)
                    if (dragged == null) {
                        if (holdGate?.update(point.x, point.y, event.pointerCount, true) != true ||
                            point.x !in 0f..(coordinates?.size?.width ?: 0).toFloat() || point.y !in 0f..height.toFloat()) cancelHold()
                    } else {
                        dragged = dragged?.copy(pointer = point)
                        moveAtPointer()
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragged != null) {
                    val result = draft ?: currentSources
                    dragged = null
                    if (result != currentSources) commit(result) else draft = null
                }
                cancelHold()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> { cancelHold(); cancelDrag() }
        }
    })
    val reorderInput = Modifier.motionEventSpy { touch(it) }.pointerInput(Unit) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (suppressInput) event.changes.forEach { it.consume() }
                    // Android cancellation can arrive as a synthesized release without MotionEvent.
                    if (event.changes.none { it.pressed } && heldId >= 0) { cancelHold(); cancelDrag() }
                }
            }
        } finally { cancelHold(); cancelDrag() }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height }
        .onGloballyPositioned { coordinates = it }.then(reorderInput)) {
        LazyColumn(state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
            items(shown, key = { it }) { id ->
                val source = byId[id] ?: return@items
                Box(Modifier.animateItem(placementSpec = tween(160), fadeInSpec = null, fadeOutSpec = null)
                    .semantics {
                        if (enabled) customActions = listOf(-1, 1).mapNotNull { delta ->
                            val index = shown.indexOf(id); val over = shown.getOrNull(index + delta) ?: return@mapNotNull null
                            CustomAccessibilityAction(if (delta < 0) "向上移动来源" else "向下移动来源") {
                                commit(GalleryCardOrder.move(shown, id, over)); true
                            }
                        }
                    }) {
                    // Keep the original hit-test path alive while the finger remains down.
                    Box(Modifier.graphicsLayer { alpha = if (dragged?.id == id) .18f else 1f }) {
                        content(source, dragged != null)
                    }
                    if (dragged?.id == id) Surface(Modifier.matchParentSize(), shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))) {
                        Box(contentAlignment = Alignment.Center) { Text("放置到这里", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
        dragged?.let { active ->
            val source = byId[active.id] ?: return@let
            val previewPx = with(density) { 80.dp.toPx() }
            BlurredCard(Modifier.fillMaxWidth().padding(horizontal = Spacing.m)
                .offset { IntOffset(0, (active.pointer.y - previewPx / 2).coerceIn(0f, (height - previewPx).coerceAtLeast(0f)).roundToInt()) }
                .zIndex(10f).shadow(16.dp, MaterialTheme.shapes.large), shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("松手放置  ${shown.indexOf(active.id) + 1} / ${shown.size}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
