package dev.abdus.apps.shimmer.ui.playback

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.effects.EffectsViewModel
import dev.abdus.apps.shimmer.ui.effects.components.IntervalSettingsDialog
import dev.abdus.apps.shimmer.ui.navigation.RefreshOnResume
import dev.abdus.apps.shimmer.ui.navigation.tabContentPadding
import dev.abdus.apps.shimmer.ui.navigation.wallpaperTargetViewModel
import dev.abdus.apps.shimmer.ui.settings.components.MediaSettingsCard
import dev.abdus.apps.shimmer.ui.settings.components.ScheduleCard
import dev.abdus.apps.shimmer.ui.theme.Spacing

/** Existing P4/P11 controls, kept separate from the long playback queue. Stores are unchanged. */
@Composable
fun PlaybackSettingsPage(
    wallpaperTarget: WallpaperTarget,
    scrollState: ScrollState = rememberScrollState(),
    contentPadding: androidx.compose.foundation.layout.PaddingValues = tabContentPadding(),
    viewModel: EffectsViewModel = wallpaperTargetViewModel(wallpaperTarget, ::EffectsViewModel),
    afterSchedule: @Composable ColumnScope.() -> Unit = {},
    afterMedia: @Composable ColumnScope.() -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showIntervalDialog by remember { mutableStateOf(false) }
    var showScheduleRules by rememberSaveable(wallpaperTarget) { mutableStateOf(false) }
    RefreshOnResume { viewModel.refresh() }
    LaunchedEffect(uiState.message) {
        uiState.message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); viewModel.messageShown() }
    }
    if (showScheduleRules) {
        dev.abdus.apps.shimmer.ui.playback.schedule.ScheduleRulesPage(wallpaperTarget, onBack = {
            showScheduleRules = false
            viewModel.refresh()
        })
        return
    }
    if (uiState.isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(scrollState).padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
        ScheduleCard(
            wallpaperTarget = wallpaperTarget,
            intervalEnabled = uiState.intervalEnabled,
            onIntervalToggle = { viewModel.toggleInterval(it) },
            intervalLabel = uiState.intervalLabel,
            paused = uiState.schedulePaused,
            onPauseToggle = { viewModel.toggleSchedulePause(it) },
            lockCycleEnabled = uiState.lockCycleEnabled,
            onLockCycleToggle = viewModel::toggleLockCycle,
            clockLabel = if (uiState.intervalClock == dev.abdus.apps.shimmer.p4.IntervalClock.VISIBLE) "可见累计" else "自然时间",
            rulesLabel = uiState.scheduleRulesLabel,
            unlockEnabled = uiState.unlockEnabled,
            onUnlockToggle = { viewModel.toggleUnlock(it) },
            lockEnabled = uiState.lockEnabled,
            onLockToggle = { viewModel.toggleLock(it) },
            screenOffEnabled = uiState.screenOffEnabled,
            onScreenOffToggle = { viewModel.toggleScreenOff(it) },
            onDateRulesClick = { showScheduleRules = true },
            onMoreScheduleClick = { showIntervalDialog = true },
        )
        afterSchedule()
        MediaSettingsCard(wallpaperTarget)
        afterMedia()

    }
    if (showIntervalDialog) IntervalSettingsDialog(
        value = uiState.intervalValue, unit = uiState.intervalUnit, clock = uiState.intervalClock,
        onDismiss = { showIntervalDialog = false },
        onConfirm = { v, u, c -> showIntervalDialog = false; viewModel.setInterval(v, u, c) },
    )
}
