package dev.abdus.apps.shimmer.ui.playback.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.WallpaperPreferences
import dev.abdus.apps.shimmer.collage.CollageActivity
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import dev.abdus.apps.shimmer.ui.navigation.RefreshOnResume

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueCompositionControls(target: WallpaperTarget) {
    val context = LocalContext.current
    val prefs = remember(context, target) { WallpaperPreferences.create(context, target) }
    var enabled by remember(prefs) { mutableStateOf(prefs.autoCopyEnabled()) }
    var copies by remember(prefs) { mutableIntStateOf(prefs.autoCopyCount()) }
    var expanded by remember { mutableStateOf(false) }
    val labels = listOf("智能", "复制1份", "复制2份", "复制3份")
    RefreshOnResume { enabled = prefs.autoCopyEnabled(); copies = prefs.autoCopyCount() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("组合画面", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { context.startActivity(CollageActivity.intent(context, target)) }) { Text("编辑") }
            Switch(enabled, { enabled = it; prefs.setAutoCopyEnabled(it) })
        }
        ExposedDropdownMenuBox(expanded, { expanded = it }, Modifier.fillMaxWidth()) {
            OutlinedTextField(labels[copies], {}, readOnly = true, label = { Text("复制方式") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor())
            ExposedDropdownMenu(expanded, { expanded = false }) {
                labels.forEachIndexed { index, label ->
                    DropdownMenuItem(text = { Text(if (index == 0) label else "$label（共${index + 1}份）") },
                        onClick = { copies = index; prefs.setAutoCopyCount(index); expanded = false })
                }
            }
        }
    }
}
