package dev.abdus.apps.shimmer.ui.gallery

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.navigation.tabSwipe
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real Compose pointer routing, including a consuming child button; not a device test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GalleryReorderInteractionTest {
    @get:Rule val compose = createComposeRule()
    private var haptics = 0
    private var clicks = 0
    private val commits = mutableListOf<List<String>>()
    private fun show(realCards: Boolean = false) {
        val sources = listOf("a", "b", "c").map { SourceItem(id = it, name = "来源 $it", kindLabel = "目录",
            location = "", type = SourceType.FOLDER, imageCount = 1, isEnabled = true) }
        compose.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { haptics++ }
            }) {
                MaterialTheme {
                    Box(Modifier.size(400.dp, 640.dp).padding(top = 160.dp).tabSwipe(0, 4) {}) {
                        GalleryCardList(sources, true, false, PaddingValues(16.dp), { commits.add(it) }) { source, _ ->
                            if (realCards) dev.abdus.apps.shimmer.ui.gallery.components.SourceCard(source, onToggleEnabled = { clicks++ })
                            else Button(onClick = { clicks++ }, modifier = Modifier.fillMaxWidth().height(120.dp)) { Text(source.name) }
                        }
                    }
                }
            }
        }
    }
    @Test fun holdingAChildButtonFor2500msStartsFloatingDragAndSuppressesItsClick() {
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2600)
        compose.waitForIdle()
        compose.onNodeWithText("放置到这里").assertExists()
        assertEquals(1, haptics)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(0, clicks)
    }
    @Test fun dragCrossingAnotherCardCommitsOnceAndDoesNotClickTheSource() {
        show()
        val target = compose.onNodeWithText("来源 b").fetchSemanticsNode().boundsInRoot.center
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2600)
        compose.onNodeWithText("放置到这里").assertExists()
        compose.onRoot().performTouchInput { moveTo(target.copy(y = target.y + 30f)) }
        compose.mainClock.advanceTimeBy(32)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(listOf("b", "a", "c")), commits)
        assertEquals(0, clicks); assertEquals(1, haptics)
    }
    @Test fun actualSourceTitleStaysFloatingAcrossFramesAndStationaryMoves() {
        show(realCards = true); compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2600)
        compose.onNodeWithText("放置到这里").assertExists()
        compose.mainClock.advanceTimeBy(500)
        compose.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(1f, 1f)) }
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithText("放置到这里").assertExists()
        compose.onRoot().performTouchInput { up() }
        assertEquals(1, haptics); assertEquals(0, clicks)
    }
    @Test fun actualSourceToggleLongHoldDoesNotToggle() {
        show(realCards = true); compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("来源 a来源开关").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2600)
        compose.onNodeWithText("放置到这里").assertExists()
        compose.mainClock.advanceTimeBy(48)
        compose.onRoot().performTouchInput { up() }
        assertEquals(1, haptics); assertEquals(0, clicks)
    }
    @Test fun nativeSecondPointerBeforeDeadlineCancelsTheHold() {
        show(realCards = true); compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1800)
        compose.onRoot().performTouchInput { down(1, androidx.compose.ui.geometry.Offset(300f, 300f)) }
        compose.mainClock.advanceTimeBy(1200)
        compose.onNodeWithText("放置到这里").assertDoesNotExist()
        compose.onRoot().performTouchInput { cancel() }
        assertEquals(0,haptics);assertTrue(commits.isEmpty())
    }
    @Test fun nativeScrollBeforeDeadlineCancelsTheHold() {
        show(); compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, -60f)) }
        compose.mainClock.advanceTimeBy(2700)
        compose.onNodeWithText("放置到这里").assertDoesNotExist()
        compose.onRoot().performTouchInput { up() }
        assertEquals(0,haptics);assertTrue(commits.isEmpty())
    }
    @Test fun nativePreviewLongHoldStartsExactlyOneDrag() {
        show(realCards = true); compose.mainClock.autoAdvance = false
        compose.onAllNodesWithContentDescription("更换预览图")[0].performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2600)
        compose.onNodeWithText("放置到这里").assertExists()
        compose.onRoot().performTouchInput { up() }
        assertEquals(1,haptics)
    }
    @Test fun aShortTapStillClicksAndCannotReorder() {
        show()
        compose.onNodeWithText("来源 a").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(1, clicks); assertEquals(0, haptics); assertTrue(commits.isEmpty())
    }
    @Test fun shorterHoldCannotStartReorderAndReleaseCancelsItsDeadline() {
        show(); compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2200)
        compose.onNodeWithText("放置到这里").assertDoesNotExist()
        assertEquals(0, haptics)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithText("放置到这里").assertDoesNotExist(); assertTrue(commits.isEmpty())
    }
    @Test fun cancelledFloatingDragDoesNotSaveOrLeaveTheListStuck() {
        show(); compose.mainClock.autoAdvance = false
        compose.onNodeWithText("来源 a").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2600)
        compose.onNodeWithText("放置到这里").assertExists()
        compose.onRoot().performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithText("放置到这里").assertDoesNotExist()
        assertTrue(commits.isEmpty()); assertEquals(0, clicks)
    }
}
