package dev.abdus.apps.shimmer.rear

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.abdus.apps.shimmer.collage.CollageGalleryQueue
import dev.abdus.apps.shimmer.collage.CollagePickerQueue
import dev.abdus.apps.shimmer.database.ShimmerDatabase
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.navigation.WallpaperTargetUi
import dev.abdus.apps.shimmer.ui.playback.PlaybackSettingsPage
import dev.abdus.apps.shimmer.ui.playback.QueueModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
internal fun RearGalleryPicker(onDismiss: () -> Unit, onAdd: (List<Uri>) -> Unit) {
    val context = LocalContext.current
    var target by rememberSaveable { mutableStateOf(WallpaperTarget.HOME) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var model by remember(target, offset) { mutableStateOf(QueueModel.EMPTY) }
    var more by remember(target, offset) { mutableStateOf(false) }
    var loading by remember(target, offset) { mutableStateOf(true) }
    var failed by remember(target, offset) { mutableStateOf(false) }
    LaunchedEffect(target, offset) {
        try {
            val page = withContext(Dispatchers.IO) {
                val dao = ShimmerDatabase.getInstance(context, target).p1SourceDao()
                val images = dao.collageMediaPage(51, offset)
                val visible = images.take(50)
                CollagePickerQueue.model(visible, dao.getPlaybackLinksForUris(visible.map { it.uri })) to (images.size > 50)
            }
            model = page.first
            more = page.second
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("从已有图库选择", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(WallpaperTarget.HOME, WallpaperTarget.LOCK).forEach { item ->
                        FilterChip(selected = target == item, onClick = { target = item; offset = 0 },
                            label = { Text(WallpaperTargetUi.label(item)) })
                    }
                }
                Box(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.Center) {
                    when {
                        loading -> CircularProgressIndicator()
                        failed -> Text("读取图库失败")
                        model.ordered.isEmpty() -> Text("此图库暂无图片或视频")
                        else -> CollageGalleryQueue(model, picked, Int.MAX_VALUE, false) { id ->
                            picked = if (id in picked) picked - id else picked + id
                        }
                    }
                }
                if (offset > 0 || more) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    TextButton(onClick = { offset -= 50 }, enabled = offset > 0) { Text("上一页") }
                    Text("第 ${offset / 50 + 1} 页")
                    TextButton(onClick = { offset += 50 }, enabled = more) { Text("下一页") }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Button(onClick = { onAdd(picked.map(Uri::parse)) }, enabled = picked.isNotEmpty()) {
                        Text("添加 ${picked.size} 项")
                    }
                }
            }
        }
    }
}

@Composable
private fun rearState(): RearStatus {
    val context = LocalContext.current
    LaunchedEffect(context) {
        RearPlayback.syncService(context)
    }
    return RearPlayback.status.collectAsState().value
}

@Composable
private fun RearCard(content: @Composable ColumnScope.() -> Unit) {
    BlurredCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun RearControls(hasItems: Boolean, currentItemId: String? = null) {
    val context = LocalContext.current
    val state = rearState()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { RearPlayback.request(context, RearAction.PREVIOUS) },
            enabled = hasItems, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp),
        ) { Text("上一个") }
        Button(
            onClick = { RearPlayback.request(context, RearAction.APPLY) },
            enabled = hasItems && !state.busy, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp),
        ) { Text("应用") }
        OutlinedButton(
            onClick = { RearPlayback.request(context, RearAction.NEXT) },
            enabled = hasItems, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp),
        ) { Text("下一个") }
    }
    if (currentItemId != null || state.message != RearIdleStatusMessage) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(end = 6.dp)) { RearFeedback(state) }
            if (currentItemId != null) {
                TextButton(
                    onClick = { RearEditActivity.launch(context, currentItemId) },
                    enabled = !state.busy,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("编辑当前媒体") }
            }
        }
    }
}

@Composable
internal fun RearPlaybackSettings(padding: PaddingValues, scroll: ScrollState) {
    val state = rearState()
    PlaybackSettingsPage(
        wallpaperTarget = WallpaperTarget.REAR,
        scrollState = scroll,
        contentPadding = padding,
        afterSchedule = { RearAodPolicyCard(state) },
        afterMedia = { RearGestureHostCard(state) },
    )
}

@Composable
internal fun RearFeedback(state: RearStatus) {
    if (state.message == RearIdleStatusMessage) return
    Row(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(
            state.message,
            style = MaterialTheme.typography.bodySmall,
            color = if (state.attention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RearAodPolicyCard(state: RearStatus) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    LaunchedEffect(context, lifecycle) {
        while (isActive && lifecycle == Lifecycle.State.RESUMED) {
            // 保活服务已监听显示事件并轮询，仅在服务退出后由前台页兜底。
            if (!RearRotationService.isRunning) RearPlayback.refreshPolicy(context)
            delay(1_000)
        }
    }
    RearCard {
        Text("息屏轮播", style = MaterialTheme.typography.titleMedium)
        RearToggleRow(
            title = "背屏 AOD 时暂停",
            checked = state.pauseInAod,
            onCheckedChange = { RearPlayback.policySettings(context, pauseInAod = it) },
        )
        HorizontalDivider()
        RearToggleRow(
            title = "主屏息屏时继续",
            checked = state.continueWhenMainScreenOff,
            onCheckedChange = { RearPlayback.policySettings(context, continueWhenMainScreenOff = it) },
        )
        Text(
            "${state.displayState.label} · ${if (state.mainInteractive) "主屏亮屏" else "主屏息屏"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.rotating && !state.carouselAllowed) {
            Text(
                "轮播暂停 · ${state.pauseReason}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RearGestureHostCard(state: RearStatus) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    var showGestures by rememberSaveable { mutableStateOf(false) }
    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    RearCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("连接与手势", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(
                onClick = { RearPlayback.request(context, RearAction.CHECK) },
                enabled = !state.busy,
            ) { Text("检查连接") }
        }
        RearFeedback(state)
        HorizontalDivider()
        RearToggleRow(
            title = "背屏手势",
            checked = state.gestures,
            onCheckedChange = { enabled ->
                if (enabled) requestNotificationPermissionIfNeeded()
                RearPlayback.settings(context, gestures = enabled)
            },
        )
        TextButton(onClick = { showGestures = true }) { Text("手势说明") }
    }
    if (showGestures) {
        AlertDialog(
            onDismissRequest = { showGestures = false },
            title = { Text("背屏手势") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("桌面三手势", style = MaterialTheme.typography.titleSmall)
                    Text("在 REAREye 的「更多 → 应用与运行」开启「屏蔽背屏双击进入 AOD」。")
                    Text("单指双击  下一个")
                    Text("单指三击  上一个")
                    Text("双指双击  编辑当前媒体")
                    Text("三指双击  进入 AOD")
                    HorizontalDivider()
                    Text("保留系统双击时", style = MaterialTheme.typography.titleSmall)
                    Text("双指双击下一项，双指三击上一项，三指双击编辑。")
                }
            },
            confirmButton = { TextButton(onClick = { showGestures = false }) { Text("完成") } },
        )
    }
}

@Composable
private fun RearToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun RearEffectsScreen() {
    dev.abdus.apps.shimmer.ui.effects.EffectsScreen(wallpaperTarget = WallpaperTarget.REAR)
}
