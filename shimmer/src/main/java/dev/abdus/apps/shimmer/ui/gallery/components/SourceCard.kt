package dev.abdus.apps.shimmer.ui.gallery.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.gallery.DirectoryControl
import dev.abdus.apps.shimmer.ui.gallery.DirectoryRow
import dev.abdus.apps.shimmer.ui.gallery.GalleryBatchImageRow
import dev.abdus.apps.shimmer.ui.gallery.GalleryBatchPage
import dev.abdus.apps.shimmer.ui.gallery.SourceItem
import dev.abdus.apps.shimmer.ui.gallery.SourceType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.abdus.apps.shimmer.ui.theme.Spacing
import dev.abdus.apps.shimmer.ui.effects.GlassEffectDefaults

/** 来源总开关、媒体类别与内容分层；次要操作收纳到菜单。 */
@Composable
fun SourceCard(
    source: SourceItem,
    imagesOnly: Boolean = false,
    modifier: Modifier = Modifier,
    onToggleEnabled: () -> Unit = {},
    onSetMediaEnabled: (video: Boolean, enabled: Boolean) -> Unit = { _, _ -> },
    onRescan: () -> Unit = {},
    onChangePreview: () -> Unit = {},
    busy: Boolean = false,
    onDelete: () -> Unit = {},
    onToggleDirectory: (path: String) -> Unit = {},
    onSetDirectoryEnabled: (path: String, enabled: Boolean) -> Unit = { _, _ -> },
    onToggleBatch: () -> Unit = {},
    onMoveBatchPage: (delta: Int) -> Unit = {},
    onSetBatchImageEnabled: (uri: String, enabled: Boolean) -> Unit = { _, _ -> },
) {
    var menu by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val glass = GlassEffectDefaults.cardContainerColor()
    BlurredCard(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        containerColor = glass.copy(alpha = glass.alpha * (0.75f + glass.alpha * 0.25f))) {
        Column(Modifier.fillMaxWidth().padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(PreviewTouchSize).clip(MaterialTheme.shapes.small)
                    .clickable(enabled = !busy, role = Role.Button, onClickLabel = "更换预览图", onClick = onChangePreview)
                    .semantics { contentDescription = "更换预览图" }, contentAlignment = Alignment.Center) {
                    if (source.previewUri != null) AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current).data(source.previewUri).crossfade(true).build(),
                        contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(PreviewSize).clip(MaterialTheme.shapes.small))
                    else Icon(if (source.type == SourceType.FOLDER) Icons.Default.Folder else Icons.Default.Image,
                        null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${source.kindLabel}  ${if (imagesOnly) source.imageMediaCount else source.imageCount} 项" + if (source.isEnabled) "" else "  已停用",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "来源操作") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("重新扫描", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, enabled = !busy,
                            onClick = { menu = false; onRescan() })
                        DropdownMenuItem(text = { Text("更换预览图", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, enabled = !busy,
                            onClick = { menu = false; onChangePreview() })
                        DropdownMenuItem(text = { Text("来源位置", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }, onClick = { menu = false; showDetails = true })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("移除来源", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error) }, enabled = !busy,
                            onClick = { menu = false; onDelete() })
                    }
                }
            }
            if (imagesOnly) SourcePlaybackSwitch(source, busy, Modifier.fillMaxWidth(), onToggleEnabled)
            else SourceControlBar(source, busy, onToggleEnabled, onSetMediaEnabled)
            if (source.type == SourceType.FOLDER || source.type == SourceType.MULTI_IMAGES) {
                if (source.unknownMediaCount > 0) Text("${source.unknownMediaCount} 项类型待确认，请重新扫描",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (source.type == SourceType.FOLDER && source.directoryRows.rows.isNotEmpty()) {
                HorizontalDivider()
                source.directoryRows.rows.forEach { row ->
                    DirectoryRowItem(row, onToggle = { onToggleDirectory(row.path) },
                        onSetEnabled = { onSetDirectoryEnabled(row.path, it) })
                }
                if (source.directoryRows.truncated) Text("请先折叠部分目录后继续",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (source.type == SourceType.MULTI_IMAGES) {
                HorizontalDivider()
                BatchImageSection(source.batchPage, source.isEnabled, busy, onToggleBatch, onMoveBatchPage, onSetBatchImageEnabled)
            }
        }
    }
    if (showDetails) AlertDialog(onDismissRequest = { showDetails = false }, title = { Text("来源位置") },
        text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(source.location) } },
        confirmButton = { TextButton(onClick = { showDetails = false }) { Text("关闭") } })
}

/** 总开关独占一行；分类使用完整宽度，避免名称被压成一个字。 */
@Composable
private fun SourceControlBar(
    source: SourceItem,
    busy: Boolean,
    onToggleEnabled: () -> Unit,
    onSetMediaEnabled: (Boolean, Boolean) -> Unit,
) {
    val hasMediaControls = source.type == SourceType.FOLDER || source.type == SourceType.MULTI_IMAGES
    Surface(
        modifier = Modifier.fillMaxWidth().background(
            Brush.verticalGradient(listOf(Color(0xFFDCEAF9).copy(alpha = 0.12f), Color.Transparent)),
            MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SourcePlaybackSwitch(source, busy, Modifier.fillMaxWidth(), onToggleEnabled)
            if (hasMediaControls) SourceMediaControls(source, busy, Modifier.fillMaxWidth(), onSetMediaEnabled)
        }
    }
}

@Composable
private fun SourcePlaybackSwitch(source: SourceItem, busy: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    Row(
        modifier = modifier.clip(MaterialTheme.shapes.small)
            .toggleable(value = source.isEnabled, enabled = !busy, role = Role.Switch,
                onValueChange = { onToggle() })
            .semantics(mergeDescendants = true) {
                contentDescription = "${source.name}来源开关"
                stateDescription = if (source.isEnabled) "已启用" else "已停用"
            }
            .heightIn(min = 48.dp).padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("启用来源", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Switch(checked = source.isEnabled, enabled = !busy, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF80C7F6),
                checkedThumbColor = Color.White, checkedIconColor = Color(0xFF2C6289),
                checkedBorderColor = Color(0xFF53ACE5), uncheckedTrackColor = Color.Transparent,
                uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant),
            thumbContent = if (source.isEnabled) {
                { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }
            } else null)
    }
}

@Composable
private fun SourceMediaControls(source: SourceItem, busy: Boolean, modifier: Modifier,
                                onSetMediaEnabled: (Boolean, Boolean) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        if (maxWidth >= 280.dp && fontScale <= 1.3f) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceMediaSwitch("图片", source.imageMediaCount, source.imagesEnabled, !busy,
                    Modifier.weight(1f)) { onSetMediaEnabled(false, it) }
                SourceMediaSwitch("视频", source.videoMediaCount, source.videosEnabled, !busy,
                    Modifier.weight(1f)) { onSetMediaEnabled(true, it) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceMediaSwitch("图片", source.imageMediaCount, source.imagesEnabled, !busy,
                    Modifier.fillMaxWidth()) { onSetMediaEnabled(false, it) }
                SourceMediaSwitch("视频", source.videoMediaCount, source.videosEnabled, !busy,
                    Modifier.fillMaxWidth()) { onSetMediaEnabled(true, it) }
            }
        }
    }
}

@Composable
private fun BatchImageSection(
    page: GalleryBatchPage,
    sourceEnabled: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onMovePage: (Int) -> Unit,
    onSetEnabled: (String, Boolean) -> Unit,
) {
    dev.abdus.apps.shimmer.ui.components.FolderLevelHeader(
        name = "内容列表", count = page.totalCount, depth = 0,
        expanded = page.expanded, expandable = page.totalCount > 0,
        state = if (page.stoppedCount > 0) "停用 ${page.stoppedCount} 项" else null,
        onToggle = onToggle,
    )
    if (!page.expanded) return
    page.rows.forEach { row ->
        BatchImageRowItem(row = row, busy = busy, onSetEnabled = { onSetEnabled(row.uri, it) })
    }
    if (page.pageCount > 1) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onMovePage(-1) }, enabled = page.pageIndex > 0) { Text("上一页") }
            Text("第 ${page.pageIndex + 1} / ${page.pageCount} 页", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { onMovePage(1) }, enabled = page.pageIndex + 1 < page.pageCount) { Text("下一页") }
        }
    }
}

@Composable
private fun BatchImageRowItem(row: GalleryBatchImageRow, busy: Boolean, onSetEnabled: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${row.position}. ${row.name}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!row.enabled || !row.canToggle) Text(row.stateLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = row.enabled,
            enabled = row.canToggle && !busy,
            onCheckedChange = onSetEnabled,
            modifier = Modifier.semantics { contentDescription = "${row.name}的启用开关" },
        )
    }
}

/**
 * 一层文件夹：左侧整行（至少 48dp 高）点一次展开/折叠，右侧是本层自己的启用控制。
 * 受上级或来源开关控制的层不显示按钮，而是写明由谁控制，避免灰色按钮仍像可点。
 */
@Composable
private fun DirectoryRowItem(
    row: DirectoryRow,
    onToggle: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
) {
    dev.abdus.apps.shimmer.ui.components.FolderLevelHeader(
        name = row.name, count = row.totalCount, depth = row.depth,
        expanded = row.expanded, expandable = row.hasChildren, nested = true,
        state = row.stateLabel, onToggle = onToggle,
    ) {
        when (row.control) {
            DirectoryControl.SOURCE_SWITCH -> Unit
            DirectoryControl.PARENT -> DirectoryControlNote("上级控制")
            DirectoryControl.TOGGLE -> TextButton(onClick = { onSetEnabled(row.stopped) }) {
                Text(if (row.stopped) "启用" else "停用")
            }
        }
    }
}

@Composable
private fun SourceMediaSwitch(label: String, count: Int, checked: Boolean, enabled: Boolean,
                              modifier: Modifier, onChanged: (Boolean) -> Unit) {
    val accent = if (label == "视频") Color(0xFFE0D7F7) else Color(0xFFBFE9DF)
    val tint by animateColorAsState(
        targetValue = accent.copy(alpha = if (checked) 0.13f else 0.015f),
        animationSpec = tween(180), label = "gallery-media-tint")
    val outline by animateColorAsState(
        targetValue = if (checked) accent.copy(alpha = if (enabled) 0.85f else 0.4f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        animationSpec = tween(180), label = "gallery-media-outline")
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = modifier.clip(shape)
            .background(Brush.verticalGradient(listOf(tint, tint.copy(alpha = tint.alpha * 0.35f))), shape)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch,
                onValueChange = { onChanged(!checked) })
            .semantics(mergeDescendants = true) {
            contentDescription = "$label $count 项类型开关"
            stateDescription = if (checked) "已启用" else "已停用"
        },
        shape = shape,
        border = BorderStroke(1.dp, outline),
        color = Color.Transparent,
    ) {
            Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(if (label == "视频") Icons.Default.Videocam else Icons.Default.Image,
                        null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(label, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, softWrap = false)
                    Text("$count 项", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, softWrap = false, textAlign = TextAlign.End, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(if (checked) Icons.Default.CheckCircle else Icons.Default.PauseCircleOutline,
                        null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (checked) "已启用" else "已停用", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
    }
}

@Composable
private fun DirectoryControlNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Spacing.s)
    )
}

// 每层缩进 12dp，超过 6 层不再继续缩进，避免深层目录把文字挤出卡片
private val DirectoryIndentStep = 12.dp
private const val MaxIndentDepth = 6

/** 预览缩略图边长；与卡片左侧图标占位相当，不改变卡片高度。 */
private val PreviewSize = 40.dp

/** 预览图的触控区；48dp 是可点击目标的下限。 */
private val PreviewTouchSize = 48.dp
