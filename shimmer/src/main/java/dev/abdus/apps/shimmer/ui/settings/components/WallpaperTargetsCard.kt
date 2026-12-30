package dev.abdus.apps.shimmer.ui.settings.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.navigation.WallpaperTargetUi
import dev.abdus.apps.shimmer.ui.theme.Spacing

@Composable
internal fun WallpaperTargetsCard(
    supported: List<WallpaperTarget>,
    visible: List<WallpaperTarget>,
    onShownChange: (WallpaperTarget, Boolean) -> Unit,
) {
    BlurredCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(Spacing.m)) {
            Text("顶栏目标", style = MaterialTheme.typography.titleMedium)
            supported.forEachIndexed { index, target ->
                if (index > 0) HorizontalDivider()
                val shown = target in visible
                val isLast = shown && visible.size == 1
                SettingsToggleRow(
                    title = WallpaperTargetUi.label(target),
                    checked = shown,
                    onChange = { onShownChange(target, it) },
                    enabled = !isLast,
                    description = "至少显示一个目标".takeIf { isLast },
                )
            }
        }
    }
}
