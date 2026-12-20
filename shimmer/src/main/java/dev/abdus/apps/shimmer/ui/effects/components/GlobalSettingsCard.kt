package dev.abdus.apps.shimmer.ui.effects.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.effects.FitMode
import dev.abdus.apps.shimmer.ui.theme.Spacing

/**
 * 全局设置卡片
 * 适配方式 + 模糊填充 + 新图继承上一张的调整
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlobalSettingsCard(
    selectedFitMode: FitMode,
    onFitModeSelected: (FitMode) -> Unit,
    blurFillEnabled: Boolean,
    onBlurFillToggle: (Boolean) -> Unit,
    inheritPreviousEnabled: Boolean,
    onInheritPreviousToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    wallpaperTarget: dev.abdus.apps.shimmer.p10.WallpaperTarget = dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME,
    movingFitMode: FitMode = selectedFitMode,
    onMovingFitModeSelected: (FitMode) -> Unit = onFitModeSelected,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context, wallpaperTarget) { dev.abdus.apps.shimmer.WallpaperPreferences.create(context, wallpaperTarget) }
    var sampling by remember(prefs) { mutableIntStateOf(prefs.getP3FillSampling()) }
    dev.abdus.apps.shimmer.ui.navigation.RefreshOnResume { sampling = prefs.getP3FillSampling() }

    BlurredCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            Text(
                text = "画面适配",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text("适配方式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FitSelector("图片", selectedFitMode, onFitModeSelected, Modifier.weight(1f))
                FitSelector("动态／视频", movingFitMode, onMovingFitModeSelected, Modifier.weight(1f))
            }

            // 模糊填充滑块开关
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "模糊填充",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(
                        checked = blurFillEnabled,
                        onCheckedChange = onBlurFillToggle
                    )
                }

            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("柔和延展", "上下分区", "复制模糊").forEachIndexed { index, label ->
                    dev.abdus.apps.shimmer.ui.components.ChoicePill(label, sampling == index, {
                        sampling = index; prefs.setP3FillSampling(index)
                    }, enabled = blurFillEnabled)
                }
            }

            dev.abdus.apps.shimmer.ui.playback.components.QueueCompositionControls(wallpaperTarget)

            // P9-PLAYBACK-ENTRIES-01：旧 P2 页 P3 区的第三个开关，版本 39 未搬入
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "新图继承上一张的调整",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(
                        checked = inheritPreviousEnabled,
                        onCheckedChange = onInheritPreviousToggle
                    )
                }
                Spacer(modifier = Modifier.height(Spacing.xs))
                Text(
                    text = "向前播放新图时继承调整，只记入本次播放历史，不改图片已保存设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FitSelector(label: String, selected: FitMode, change: (FitMode) -> Unit, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { expanded = it }, modifier) {
        OutlinedTextField(selected.displayName, {}, readOnly = true, label = { Text(label) },
            textStyle = MaterialTheme.typography.bodyMedium,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor())
        ExposedDropdownMenu(expanded, { expanded = false }) {
            FitMode.entries.forEach { mode -> DropdownMenuItem(text = { Text(mode.displayName) }, onClick = { change(mode); expanded = false }) }
        }
    }
}
