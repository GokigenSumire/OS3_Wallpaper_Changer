package dev.abdus.apps.shimmer.ui.navigation

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.abdus.apps.shimmer.p10.WallpaperTarget

/** 页面切域只换读取者；不写播放器当前项、历史或应用系统壁纸。 */
object WallpaperTargetUi {
    fun label(target: WallpaperTarget): String = when (target) {
        WallpaperTarget.HOME -> "桌面"
        WallpaperTarget.LOCK -> "锁屏"
        WallpaperTarget.REAR -> "背屏"
    }

    fun stateKey(route: String, target: WallpaperTarget): String = "${target.name}:$route"
    fun viewModelKey(modelName: String, target: WallpaperTarget): String = "${target.name}:$modelName"
    fun restoreTarget(name: String): WallpaperTarget =
        WallpaperTarget.entries.firstOrNull { it.name == name } ?: WallpaperTarget.HOME

    fun supportedTargets(rearSupported: Boolean): List<WallpaperTarget> =
        WallpaperTarget.entries.filter { it != WallpaperTarget.REAR || rearSupported }

    fun visibleTargets(supported: List<WallpaperTarget>, hidden: Set<WallpaperTarget>): List<WallpaperTarget> =
        supported.filterNot { it in hidden }.ifEmpty { listOf(supported.first()) }

    fun resolveTarget(name: String, visible: List<WallpaperTarget>): WallpaperTarget =
        visible.firstOrNull { it.name == name } ?: visible.first()

    fun updateVisibility(
        supported: List<WallpaperTarget>,
        hidden: Set<WallpaperTarget>,
        target: WallpaperTarget,
        visible: Boolean,
    ): Set<WallpaperTarget> {
        if (target !in supported) return hidden
        val next = if (visible) hidden - target else hidden + target
        return if (supported.any { it !in next }) next else hidden
    }

    fun canOpenLegacyEditor(target: WallpaperTarget): Boolean = target == WallpaperTarget.HOME
}

/** 单个目标的只读背景发布门；旧 IO 返回不得覆盖更新的同域读取。 */
class TargetBackdropReads {
    private var serial = 0L
    fun begin(): Long = ++serial
    fun isLatest(read: Long): Boolean = read == serial
}

@Composable
inline fun <reified T : ViewModel> wallpaperTargetViewModel(
    target: WallpaperTarget,
    crossinline create: (Application, WallpaperTarget) -> T,
): T {
    val application = LocalContext.current.applicationContext as Application
    val factory = remember(application, target) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(modelClass: Class<VM>): VM {
                require(modelClass == T::class.java) { "错误的目标页面 ViewModel 类型" }
                return create(application, target) as VM
            }
        }
    }
    return viewModel(
        key = WallpaperTargetUi.viewModelKey(T::class.java.name, target),
        factory = factory,
    )
}
