package dev.abdus.apps.shimmer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import dev.abdus.apps.shimmer.media.*
import dev.abdus.apps.shimmer.ui.settings.components.MediaSettingsCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class MediaControlsInteractionTest {
    @get:Rule val compose = createComposeRule()
    @Test fun presetsAreOnlyInsideDialogAndCustomCountSavesForTheSelectedKind() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MediaPreferences.setPlaybackCount(context, MediaKind.VIDEO, 0)
        MediaPreferences.setPlaybackCount(context, MediaKind.MOTION_PHOTO, 0)
        compose.setContent { MaterialTheme { MediaSettingsCard() } }
        compose.onNodeWithText("一次").assertDoesNotExist()
        compose.onNodeWithText("静态").assertDoesNotExist()
        compose.mainClock.autoAdvance = false
        compose.onAllNodesWithText("循环次数 · 无限循环")[0].performClick()
        compose.mainClock.advanceTimeBy(320)
        compose.onNodeWithText("一次").assertExists()
        compose.onNodeWithText("静态").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("3")
        compose.onNodeWithText("保存").performClick()
        compose.mainClock.advanceTimeBy(320)
        compose.onNodeWithText("循环次数 · 3 次").assertExists()
        assertEquals(3, MediaPreferences.playbackCount(context, MediaKind.MOTION_PHOTO))
        assertEquals(0, MediaPreferences.playbackCount(context, MediaKind.VIDEO))
    }
}
