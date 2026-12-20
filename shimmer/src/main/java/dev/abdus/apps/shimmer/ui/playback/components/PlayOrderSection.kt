package dev.abdus.apps.shimmer.ui.playback.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.playback.PlayOrder
import dev.abdus.apps.shimmer.ui.playback.PlayOrderControls
import dev.abdus.apps.shimmer.ui.playback.PlayOrderMode
import dev.abdus.apps.shimmer.ui.onboarding.GuideAnchor
import dev.abdus.apps.shimmer.ui.onboarding.guideAnchor
import dev.abdus.apps.shimmer.ui.theme.Spacing

/** 固定四项主行与三组等宽双列，紧凑文字在大字体下保持完整单行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayOrderSection(selectedOrder: PlayOrder, onOrderSelected: (PlayOrder) -> Unit,
                     modifier: Modifier = Modifier, enabled: Boolean = true) {
    val controls = PlayOrderControls.from(selectedOrder)
    BlurredCard(modifier = modifier.fillMaxWidth().guideAnchor(GuideAnchor.ORDER), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("播放顺序", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(selectedOrder.displayName, Modifier.widthIn(max = 180.dp),
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End,
                    maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlayOrderMode.entries.forEach { mode ->
                    OrderChip(mode.label, controls.mode == mode, enabled, Modifier.weight(1f)) {
                        onOrderSelected(controls.selectMode(mode).order())
                    }
                }
            }
            if (controls.mode == PlayOrderMode.TIME) {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrderChip("图片", !controls.folders, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(folders = false).order()) }
                    OrderChip("文件夹", controls.folders, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(folders = true).order()) }
                }
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrderChip("修改时间", !controls.creation, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(creation = false).order()) }
                    OrderChip("创建时间", controls.creation, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(creation = true).order()) }
                }
            }
            if (controls.mode == PlayOrderMode.NAME || controls.mode == PlayOrderMode.TIME) {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (controls.mode == PlayOrderMode.TIME) {
                        OrderChip("新到旧", controls.descending, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(descending = true).order()) }
                        OrderChip("旧到新", !controls.descending, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(descending = false).order()) }
                    } else {
                        OrderChip("升序", !controls.descending, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(descending = false).order()) }
                        OrderChip("降序", controls.descending, enabled, Modifier.weight(1f)) { onOrderSelected(controls.copy(descending = true).order()) }
                    }
                }
            }
            if (controls.mode == PlayOrderMode.TIME) {
                Text(if (controls.folders) "目录逐层排序，目录内按名称排列；未知时间置后。" else "按文件原始时间排列，未知时间置后。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("已有来源请重新载入以读取时间。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OrderChip(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    dev.abdus.apps.shimmer.ui.components.ChoicePill(label, selected, onClick, enabled = enabled, compact = true,
        modifier = modifier.heightIn(min = 48.dp).semantics { role = Role.RadioButton })
}
