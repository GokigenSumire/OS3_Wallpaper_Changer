package dev.abdus.apps.shimmer.ui.settings.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.media.MediaPreferences
import dev.abdus.apps.shimmer.media.MediaKind
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.theme.Spacing

@Composable
fun ScheduleCard(
    intervalEnabled: Boolean,
    onIntervalToggle: (Boolean) -> Unit,
    intervalLabel: String,
    unlockEnabled: Boolean,
    onUnlockToggle: (Boolean) -> Unit,
    onMoreScheduleClick: () -> Unit,
    modifier: Modifier = Modifier,
    lockEnabled: Boolean = false,
    onLockToggle: (Boolean) -> Unit = {},
    screenOffEnabled: Boolean = false,
    onScreenOffToggle: (Boolean) -> Unit = {},
    onDateRulesClick: (() -> Unit)? = null,
    paused: Boolean = false,
    onPauseToggle: (Boolean) -> Unit = {},
    clockLabel: String = "",
    rulesLabel: String = "",
    wallpaperTarget: WallpaperTarget = WallpaperTarget.HOME,
    lockCycleEnabled: Boolean = lockEnabled || screenOffEnabled || unlockEnabled,
    onLockCycleToggle: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val rear = wallpaperTarget == WallpaperTarget.REAR
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val stop = MediaPreferences.observeSound(context) { revision++ }
        onDispose(stop)
    }
    val advanceMotion = remember(revision, wallpaperTarget) { MediaPreferences.advanceOnEnd(context, MediaKind.MOTION_PHOTO, wallpaperTarget) }
    val advanceVideo = remember(revision, wallpaperTarget) { MediaPreferences.advanceOnEnd(context, MediaKind.VIDEO, wallpaperTarget) }
    BlurredCard(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (rear) Text("自动切换", style = MaterialTheme.typography.titleMedium)
                    else Text("自动切换开关", style = MaterialTheme.typography.titleMedium)
                    if (paused && !rear) Text("已暂停",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = !paused, onCheckedChange = { onPauseToggle(!it) },
                    modifier = Modifier.semantics { contentDescription = "自动切换总开关" })
            }
            HorizontalDivider()
            SettingsToggleRow("间隔切换", intervalEnabled, onIntervalToggle,
                description = if (rear) null else if (intervalEnabled) "$intervalLabel · $clockLabel" else "未开启 · 已保存$intervalLabel",
                enabled = !paused)
            if (rear) SettingsActionRow("切换间隔", "$intervalLabel · $clockLabel", onMoreScheduleClick)
            else SettingsActionRow("设置间隔与计时方式", "$intervalLabel · $clockLabel", onMoreScheduleClick)
            HorizontalDivider()
            SettingsToggleRow("锁屏切换", lockCycleEnabled, onLockCycleToggle, enabled = !paused)
            if (lockCycleEnabled) {
                Column(Modifier.fillMaxWidth().padding(start = Spacing.m), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SettingsToggleRow("锁屏时切换", lockEnabled, onLockToggle, enabled = !paused)
                    SettingsToggleRow("熄屏时切换", screenOffEnabled, onScreenOffToggle, enabled = !paused)
                    SettingsToggleRow("解锁时切换", unlockEnabled, onUnlockToggle, enabled = !paused)
                }
            }
            // 背屏由宿主播放，目前没有向这里回传播放完成事件。
            if (!rear) {
                HorizontalDivider()
                Text("播放完成后切换下一项", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(Triple("动态照片", MediaKind.MOTION_PHOTO, advanceMotion), Triple("视频", MediaKind.VIDEO, advanceVideo))
                        .forEach { (label, kind, selected) ->
                            SettingsToggleRow(label, selected, { value -> MediaPreferences.setAdvanceOnEnd(context, kind, wallpaperTarget, value) }, enabled = !paused)
                        }
                }
                Text("按设定次数播完再切换；无限循环不自动切换，手势优先。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            onDateRulesClick?.let { open ->
                HorizontalDivider()
                SettingsActionRow("每日定时与日期规则", rulesLabel, open)
            }
        }
    }
}
