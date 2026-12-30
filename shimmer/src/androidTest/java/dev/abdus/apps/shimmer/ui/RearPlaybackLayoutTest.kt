package dev.abdus.apps.shimmer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.settings.components.ScheduleCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RearPlaybackLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rearScheduleKeepsTimingAndDateActionsWithoutUnsupportedCompletionControls() {
        var intervalOpened = 0
        var rulesOpened = 0
        compose.setContent {
            MaterialTheme {
                ScheduleCard(
                    wallpaperTarget = WallpaperTarget.REAR,
                    intervalEnabled = true,
                    onIntervalToggle = {},
                    intervalLabel = "15 秒",
                    clockLabel = "自然时间",
                    unlockEnabled = false,
                    onUnlockToggle = {},
                    onMoreScheduleClick = { intervalOpened++ },
                    onDateRulesClick = { rulesOpened++ },
                )
            }
        }

        compose.onNodeWithText("播放完成后切换下一项").assertDoesNotExist()
        compose.onNodeWithText("切换间隔").performClick()
        compose.onNodeWithText("每日定时与日期规则").performClick()
        assertEquals(1, intervalOpened)
        assertEquals(1, rulesOpened)
        compose.onAllNodesWithText("15 秒 · 自然时间").assertCountEquals(1)
    }

    @Test fun homeScheduleStillShowsCompletionControls() {
        compose.setContent {
            MaterialTheme {
                ScheduleCard(
                    wallpaperTarget = WallpaperTarget.HOME,
                    intervalEnabled = false,
                    onIntervalToggle = {},
                    intervalLabel = "15 秒",
                    unlockEnabled = false,
                    onUnlockToggle = {},
                    onMoreScheduleClick = {},
                )
            }
        }

        compose.onNodeWithText("播放完成后切换下一项").assertExists()
        compose.onNodeWithText("设置间隔与计时方式").assertExists()
    }
}
