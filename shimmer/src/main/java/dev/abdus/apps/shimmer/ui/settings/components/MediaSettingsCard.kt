package dev.abdus.apps.shimmer.ui.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import dev.abdus.apps.shimmer.media.MediaRestartSettings
import dev.abdus.apps.shimmer.media.MediaPreferences
import dev.abdus.apps.shimmer.media.MediaKind
import dev.abdus.apps.shimmer.media.MotionMode
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.components.BlurredCard

@Composable
fun MediaSettingsCard(wallpaperTarget: dev.abdus.apps.shimmer.p10.WallpaperTarget = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME) {
    androidx.compose.runtime.key(wallpaperTarget) { TargetMediaSettingsCard(wallpaperTarget) }
}

@Composable
private fun TargetMediaSettingsCard(wallpaperTarget: dev.abdus.apps.shimmer.p10.WallpaperTarget) {
    val context = LocalContext.current
    val rear = wallpaperTarget == WallpaperTarget.REAR
    val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    fun setSound(kind: MediaKind, enabled: Boolean) {
        if (enabled && android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        MediaPreferences.setSoundEnabled(context, kind, enabled, wallpaperTarget)
    }
    var videoMode by remember { mutableStateOf(MediaPreferences.playbackMode(context, MediaKind.VIDEO, wallpaperTarget)) }
    var selected by remember { mutableStateOf(MediaPreferences.motionMode(context, wallpaperTarget)) }
    var videoCount by remember { mutableStateOf(MediaPreferences.playbackCount(context, MediaKind.VIDEO, wallpaperTarget)) }
    var motionCount by remember { mutableStateOf(MediaPreferences.playbackCount(context, MediaKind.MOTION_PHOTO, wallpaperTarget)) }
    var restart by remember { mutableStateOf(MediaPreferences.restartSettings(context, wallpaperTarget)) }
    fun saveRestart(value: MediaRestartSettings) {
        MediaPreferences.setRestartSettings(context, value, wallpaperTarget)
        restart = MediaPreferences.restartSettings(context, wallpaperTarget)
    }
    var videoSound by remember { mutableStateOf(MediaPreferences.soundEnabled(context, MediaKind.VIDEO, wallpaperTarget)) }
    var motionSound by remember { mutableStateOf(MediaPreferences.soundEnabled(context, MediaKind.MOTION_PHOTO, wallpaperTarget)) }
    val soundError by dev.abdus.apps.shimmer.media.MediaSoundService.error.collectAsState()
    fun reload() {
        videoMode = MediaPreferences.playbackMode(context, MediaKind.VIDEO, wallpaperTarget)
        selected = MediaPreferences.motionMode(context, wallpaperTarget)
        videoCount = MediaPreferences.playbackCount(context, MediaKind.VIDEO, wallpaperTarget)
        motionCount = MediaPreferences.playbackCount(context, MediaKind.MOTION_PHOTO, wallpaperTarget)
        restart = MediaPreferences.restartSettings(context, wallpaperTarget)
        videoSound = MediaPreferences.soundEnabled(context, MediaKind.VIDEO, wallpaperTarget)
        motionSound = MediaPreferences.soundEnabled(context, MediaKind.MOTION_PHOTO, wallpaperTarget)
    }
    dev.abdus.apps.shimmer.ui.navigation.RefreshOnResume { reload() }
    androidx.compose.runtime.DisposableEffect(context, wallpaperTarget) {
        val stop = MediaPreferences.observeSound(context) { reload() }
        onDispose(stop)
    }
    BlurredCard(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rear) Text("媒体播放", style = MaterialTheme.typography.titleMedium)
            else Text("视频与动态照片", style = MaterialTheme.typography.titleMedium)
            MediaModeRow("动态照片", selected, motionCount, allowCustom = !rear, onCount = { count ->
                MediaPreferences.setPlaybackCount(context, MediaKind.MOTION_PHOTO, count, wallpaperTarget)
                selected = MediaPreferences.motionMode(context, wallpaperTarget); motionCount = count
            }, onSelect = { selected = it; MediaPreferences.setMotionMode(context, it, wallpaperTarget); motionCount = MediaPreferences.playbackCount(context, MediaKind.MOTION_PHOTO, wallpaperTarget) })
            MediaModeRow("视频", videoMode, videoCount, allowCustom = !rear, onCount = { count ->
                MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, count, wallpaperTarget)
                videoMode = MediaPreferences.playbackMode(context, MediaKind.VIDEO, wallpaperTarget); videoCount = count
            }, onSelect = { videoMode = it; MediaPreferences.setPlaybackMode(context, MediaKind.VIDEO, it, wallpaperTarget); videoCount = MediaPreferences.playbackCount(context, MediaKind.VIDEO, wallpaperTarget) })
            if (rear) {
                Text("当前媒体在下次应用时更新",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("循环为无限播放。有限次数播满后，按“播完下一项”设置换图或显示封面。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.material3.HorizontalDivider()
                SettingsToggleRow("视频声音总开关", videoSound, { value ->
                    videoSound = value; setSound(MediaKind.VIDEO, value)
                }, enabled = videoMode != MotionMode.STILL)
                SettingsToggleRow("动态照片声音总开关", motionSound, { value ->
                    motionSound = value; setSound(MediaKind.MOTION_PHOTO, value)
                }, enabled = selected != MotionMode.STILL,
                    description = if (selected == MotionMode.STILL) "静态模式不播放声音，保留开关选择" else null)
                Text("总开关控制当前目标对应类型的声音；播放队列可单独开启或关闭每项声音。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                soundError?.let { error ->
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    androidx.compose.material3.TextButton(onClick = { dev.abdus.apps.shimmer.media.MediaSoundService.sync(context) }) {
                        Text("重试开启声音")
                    }
                }
                androidx.compose.material3.HorizontalDivider()
                SettingsToggleRow("锁屏解锁后从头播放", restart.enabled, { saveRestart(restart.withEnabled(it)) })
            }
        }
    }
}

@Composable
private fun MediaModeRow(
    title: String,
    selected: MotionMode,
    count: Int,
    allowCustom: Boolean = true,
    onCount: (Int) -> Unit,
    onSelect: (MotionMode) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            OutlinedButton(onClick = { editing = true }) {
                val value = when {
                    selected == MotionMode.STILL -> "静态"
                    selected == MotionMode.ONCE || (allowCustom && count == 1) -> "一次"
                    allowCustom && count > 1 -> "$count 次"
                    else -> "无限循环"
                }
                Text(if (allowCustom) "循环次数 · $value" else value)
            }
        }
    }
    if (editing) {
        var input by remember { mutableStateOf(if (count > 0) count.toString() else "3") }
        var preset by remember { mutableStateOf(selected) }
        var custom by remember { mutableStateOf(allowCustom && selected == MotionMode.LOOP && count > 1) }
        val number = input.toIntOrNull()
        val valid = !custom || number != null && number in 1..MediaPreferences.MAX_PLAY_COUNT
        AlertDialog(onDismissRequest = { editing = false },
            title = { Text(if (allowCustom) "$title · 循环次数" else "$title · 播放模式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MotionMode.LOOP to "无限", MotionMode.ONCE to "一次", MotionMode.STILL to "静态").forEach { (mode, label) ->
                            dev.abdus.apps.shimmer.ui.components.ChoicePill(label, !custom && preset == mode,
                                { preset = mode; custom = false }, Modifier.weight(1f))
                        }
                    }
                    if (allowCustom) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = custom, onClick = { custom = true })
                            Text("自定义", modifier = Modifier.clickable { custom = true })
                        }
                        OutlinedTextField(input, { next -> if (next.length <= 4 && next.all(Char::isDigit)) { input = next; custom = true } },
                            label = { Text("自定义次数（含首次）") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = custom && !valid, supportingText = { Text("1～${MediaPreferences.MAX_PLAY_COUNT} 次") })
                    }
                }
            }, confirmButton = { TextButton(enabled = valid, onClick = {
                if (custom) onCount(checkNotNull(number)) else onSelect(preset)
                editing = false
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } })
    }
}
