package dev.abdus.apps.shimmer.ui.effects.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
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

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FitSelector("图片", selectedFitMode, onFitModeSelected, Modifier.weight(1f))
                FitSelector("动态／视频", movingFitMode, onMovingFitModeSelected, Modifier.weight(1f))
            }

            FitToggle("模糊填充", blurFillEnabled, onBlurFillToggle)
            if (blurFillEnabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("柔和延展", "上下分区", "复制模糊").forEachIndexed { index, label ->
                        dev.abdus.apps.shimmer.ui.components.ChoicePill(label, sampling == index, {
                            if (sampling != index) {
                                sampling = index
                                prefs.setP3FillSampling(index)
                            }
                        })
                    }
                }
                Text(
                    when (sampling) {
                        1 -> "上下分区：上方取画面上部、下方取画面下部延展填充。"
                        2 -> "复制模糊：整张画面等比模糊复制铺满背景。"
                        else -> "柔和延展：保留二维色彩变化并柔和延展画面边缘。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            dev.abdus.apps.shimmer.ui.playback.components.QueueCompositionControls(wallpaperTarget)

            FitToggle("新图继承上一张的调整", inheritPreviousEnabled, onInheritPreviousToggle)
        }
    }
}

@Composable
private fun FitToggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun FitSelector(label: String, selected: FitMode, change: (FitMode) -> Unit, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = colors.primary.copy(alpha = if (expanded) .16f else .07f),
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(selected.displayName, style = MaterialTheme.typography.titleMedium, color = colors.primary)
                }
                Icon(Icons.Default.KeyboardArrowDown, null, tint = colors.primary)
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            FitMode.entries.forEach { mode ->
                val active = mode == selected
                DropdownMenuItem(
                    text = { Text(mode.displayName, color = if (active) colors.primary else colors.onSurface) },
                    trailingIcon = { if (active) Icon(Icons.Default.Check, null, tint = colors.primary) },
                    modifier = Modifier.semantics { this.selected = active }
                        .background(if (active) colors.primary.copy(alpha = .10f) else androidx.compose.ui.graphics.Color.Transparent),
                    onClick = {
                        expanded = false
                        if (!active) change(mode)
                    },
                )
            }
        }
    }
}
