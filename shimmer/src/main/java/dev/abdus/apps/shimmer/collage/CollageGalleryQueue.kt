package dev.abdus.apps.shimmer.collage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.playback.*
import dev.abdus.apps.shimmer.ui.playback.components.*

/** 与播放队列共用全部行组件；此处只有选择，不提供播放／停用／调序。 */
@Composable
fun CollageGalleryQueue(model: QueueModel, picked: Set<String>, capacity: Int, loading: Boolean,
                        onSelect: (String) -> Unit) {
    var view by remember(model) { mutableStateOf(QueueViewState()) }
    val rows = remember(model, view) { buildQueueRows(model, view) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 480.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(rows, key = { it.key }) { row ->
            when (row) {
                is QueueRow.GroupHeader -> QueueGroupHeaderRow(row, row.previewItem.id, false, {}, {})
                is QueueRow.Level -> QueueLevelRow(row, { view = view.toggle(row.levelKey) })
                is QueueRow.More -> QueueMoreRow(row, { view = view.showMore(row.pageKey) })
                is QueueRow.Image -> {
                    val selected = row.item.id in picked
                    val enabled = !loading && (selected || picked.size < capacity)
                    QueueImageRow(row.copy(selected = selected), enabled, manual = false,
                        multiMode = true, onMultiSelect = { onSelect(row.item.id) },
                        actionsExpanded = false, onToggleActions = { onSelect(row.item.id) },
                        onPlay = {}, onSelect = {}, onMoveUp = {}, onMoveDown = {}, onMoveTo = {}, selectionOnly = true)
                }
            }
        }
    }
}
