package dev.abdus.apps.shimmer.ui.effects

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import dev.abdus.apps.shimmer.rear.RearFeedback
import dev.abdus.apps.shimmer.rear.RearAction
import dev.abdus.apps.shimmer.rear.RearEditActivity
import dev.abdus.apps.shimmer.rear.RearPlayback
import dev.abdus.apps.shimmer.ui.components.BlurredCard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.abdus.apps.shimmer.ui.effects.components.GlobalSettingsCard
import dev.abdus.apps.shimmer.ui.effects.components.SlideDirectionCard
import dev.abdus.apps.shimmer.ui.effects.components.TransitionSettingsCard
import dev.abdus.apps.shimmer.ui.navigation.LegacyPages
import dev.abdus.apps.shimmer.ui.navigation.tabContentPadding
import dev.abdus.apps.shimmer.ui.navigation.RefreshOnResume
import dev.abdus.apps.shimmer.ui.theme.Spacing
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.navigation.wallpaperTargetViewModel
import dev.abdus.apps.shimmer.ui.navigation.WallpaperTargetUi

/**
 * P8.5 特效页面
 * 整合全局设置、过渡效果、编辑入口
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffectsScreen(
    modifier: Modifier = Modifier,
    wallpaperTarget: WallpaperTarget = WallpaperTarget.HOME,
    viewModel: EffectsViewModel = wallpaperTargetViewModel(wallpaperTarget, ::EffectsViewModel)
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val rear = wallpaperTarget == WallpaperTarget.REAR
    RefreshOnResume { viewModel.refresh() }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            dev.abdus.apps.shimmer.ui.navigation.WallpaperPageTopAppBar(title = "特效", wallpaperTarget = wallpaperTarget)
        }
    ) { paddingValues ->
        dev.abdus.apps.shimmer.ui.navigation.WallpaperTargetContent {
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    // P9-FLOAT-INSET-01：悬浮底栏开启时底部多留白，最后一项才不被药丸挡住
                    .padding(tabContentPadding()),
                verticalArrangement = Arrangement.spacedBy(Spacing.l)
            ) {
                // 全局默认设置
                GlobalSettingsCard(
                    wallpaperTarget = wallpaperTarget,
                    selectedFitMode = uiState.selectedFitMode,
                    onFitModeSelected = { viewModel.setFitMode(it) },
                    movingFitMode = uiState.selectedMovingFitMode,
                    onMovingFitModeSelected = { viewModel.setFitMode(it, true) },
                    blurFillEnabled = uiState.blurFillEnabled,
                    onBlurFillToggle = { viewModel.toggleBlurFill(it) },
                    inheritPreviousEnabled = uiState.inheritPreviousEnabled,
                    onInheritPreviousToggle = { viewModel.toggleInheritPrevious(it) }
                )

                if (!rear) {
                    TransitionSettingsCard(
                        wallpaperTarget = wallpaperTarget,
                        selectedEffect = uiState.selectedTransition,
                        onEffectSelected = { viewModel.setTransitionEffect(it) },
                        duration = uiState.transitionDuration,
                        onDurationChange = { viewModel.setTransitionDuration(it) },
                    )
                    SlideDirectionCard(
                        selected = uiState.slideDirection,
                        onSelected = { viewModel.setSlideDirection(it) },
                    )
                }

                if (rear) {
                    RearActionsCard()
                } else if (WallpaperTargetUi.canOpenLegacyEditor(wallpaperTarget)) Button(
                    onClick = { LegacyPages.openEditor(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(Spacing.s))
                    Text("编辑当前图片")
                }
                else Text(
                    "锁屏编辑请在锁屏触发编辑手势，并完成系统认证。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        }
    }


}

@Composable
private fun RearActionsCard() {
    val context = LocalContext.current
    val rearStatus by RearPlayback.status.collectAsState()
    val rearCurrentId = rearStatus.currentId
    RefreshOnResume { RearPlayback.refreshPolicy(context) }
    BlurredCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.m),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                OutlinedButton(
                    onClick = { RearEditActivity.launch(context, rearCurrentId) },
                    enabled = rearCurrentId != null && !rearStatus.busy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                ) { Text("编辑当前媒体") }
                Button(
                    onClick = { RearPlayback.request(context, RearAction.APPLY) },
                    enabled = !rearStatus.busy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                ) { Text("应用到背屏") }
            }
            RearFeedback(rearStatus)
        }
    }
}

/**
 * 适配方式；智能按图片比例自动选择，对应 P3 的 SMART 标记
 */
enum class FitMode(val displayName: String) {
    SMART("智能"),
    FILL("铺满"),
    FIT_WIDTH("适宽"),
    FIT_HEIGHT("适高"),
    COMPLETE("完整")
}

/**
 * 过渡效果
 */
enum class TransitionEffect(val displayName: String) {
    NONE("无动画"),
    FADE_IN_OUT("淡入淡出"),
    FADE_TO_BLACK("淡出到背景再淡入"),
    SLIDE("方向滑动"),
    ZOOM("缩放"),
    RANDOM("随机效果")
}
