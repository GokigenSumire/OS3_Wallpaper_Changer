package dev.abdus.apps.shimmer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import dev.abdus.apps.shimmer.ui.settings.components.MediaSettingsCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h1200dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaControlsOverviewTest {
    @get:Rule val compose = createComposeRule()
    @Test fun switchingTargetsReloadsCountsAndActionsWriteOnlyTheDisplayedTarget() {
        val context=org.robolectric.RuntimeEnvironment.getApplication()
        val home=dev.abdus.apps.shimmer.p10.WallpaperTarget.HOME
        val lock=dev.abdus.apps.shimmer.p10.WallpaperTarget.LOCK
        dev.abdus.apps.shimmer.media.MediaPreferences.setPlaybackCount(context,dev.abdus.apps.shimmer.media.MediaKind.VIDEO,2,home)
        dev.abdus.apps.shimmer.media.MediaPreferences.setPlaybackCount(context,dev.abdus.apps.shimmer.media.MediaKind.VIDEO,3,lock)
        dev.abdus.apps.shimmer.media.MediaPreferences.setRestartSettings(context,dev.abdus.apps.shimmer.media.MediaRestartSettings(false,true,true),home)
        dev.abdus.apps.shimmer.media.MediaPreferences.setRestartSettings(context,dev.abdus.apps.shimmer.media.MediaRestartSettings(true,true,true),lock)
        val target=androidx.compose.runtime.mutableStateOf(home)
        compose.setContent { MaterialTheme { MediaSettingsCard(target.value) } }
        compose.onNodeWithText("循环次数 · 2 次").assertExists()
        compose.runOnIdle { target.value=lock }
        compose.onNodeWithText("循环次数 · 3 次").assertExists()
        compose.onNodeWithText("循环次数 · 2 次").assertDoesNotExist()
        compose.onNodeWithText("锁屏解锁后从头播放").performClick()
        compose.runOnIdle {
            org.junit.Assert.assertFalse(dev.abdus.apps.shimmer.media.MediaPreferences.restartSettings(context,lock).enabled)
            org.junit.Assert.assertFalse(dev.abdus.apps.shimmer.media.MediaPreferences.restartSettings(context,home).enabled)
        }
        compose.runOnIdle { target.value=home }
        compose.onNodeWithText("循环次数 · 2 次").assertExists()
    }
    @Test fun overviewKeepsPresetsInsideTheEditorAndUsesGroupedRestart() {
        compose.setContent { MaterialTheme { MediaSettingsCard() } }
        compose.onNodeWithText("一次").assertDoesNotExist()
        compose.onNodeWithText("静态").assertDoesNotExist()
        compose.onAllNodesWithText("循环次数 · 无限循环").assertCountEquals(2)
        compose.onNodeWithText("锁屏解锁后从头播放").assertExists()
        compose.onNodeWithText("锁屏后").assertDoesNotExist()
        compose.onNodeWithText("解锁后").assertDoesNotExist()
        compose.onNodeWithText("视频声音总开关").assertExists()
        compose.onNodeWithText("动态照片声音总开关").assertExists()
    }
}
