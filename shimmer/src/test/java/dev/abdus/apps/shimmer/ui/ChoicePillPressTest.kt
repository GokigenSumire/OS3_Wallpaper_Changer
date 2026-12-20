package dev.abdus.apps.shimmer.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.ui.components.ChoicePill
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

// A deterministic indication exercises the production selectable's real press events and clip.
// It avoids treating Robolectric's lack of a hardware ripple as phone GPU evidence.
private object PressOverlay : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressOverlayNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = javaClass.hashCode()
}

private class PressOverlayNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var pressed by mutableStateOf(false)
    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressed = true
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                }
            }
        }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (pressed) drawRect(Color.Gray.copy(alpha = .7f))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h1200dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChoicePillPressTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun capture(tag: String): androidx.compose.ui.graphics.ImageBitmap {
        val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        lateinit var result: android.graphics.Bitmap
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            result = android.graphics.Bitmap.createBitmap(bitmap, b.left.toInt(), b.top.toInt(), b.width.toInt(), b.height.toInt())
        }
        return result.asImageBitmap()
    }

    private fun check(selected: Boolean, compact: Boolean) {
        val labels = listOf("名称", "时间", "随机", "手动", "图片", "文件夹", "修改时间", "创建时间", "新到旧", "旧到新")
        val clicks = IntArray(labels.size)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalIndication provides PressOverlay) {
                    Column {
                        labels.forEachIndexed { index, label ->
                            Box(Modifier.size(120.dp, 52.dp).background(Color.Magenta).testTag("pill-$index")) {
                                ChoicePill(label, selected, { clicks[index]++ }, Modifier.fillMaxSize(), compact = compact)
                            }
                        }
                    }
                }
            }
        }
        labels.forEachIndexed { index, label ->
            val before = capture("pill-$index")
            compose.onNodeWithText(label).performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(100)
            val held = capture("pill-$index")
            val a = before.toPixelMap(); val b = held.toPixelMap()
            val inset = (held.width / 120f * 2).toInt().coerceAtLeast(1)
            listOf(inset to inset, held.width - 1 - inset to inset,
                inset to held.height - 1 - inset, held.width - 1 - inset to held.height - 1 - inset).forEach { (x, y) ->
                assertEquals("$label press escaped round corner ($x,$y)", a[x,y].toArgb(), b[x,y].toArgb())
            }
            val x = held.width / 2; val y = (held.height * .16f).toInt()
            assertNotEquals("$label must retain visible press feedback", a[x,y].toArgb(), b[x,y].toArgb())
            assertEquals("holding must not select", 0, clicks[index])
            System.getenv("UI130_SCREENSHOT_DIR")?.let { dir ->
                File(dir).mkdirs()
                File(dir,"press-$selected-$compact-$index.png").outputStream().use {
                    held.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                }
            }
            compose.onNodeWithText(label).performTouchInput { up() }
            compose.runOnIdle { assertEquals("release selects once", 1, clicks[index]) }
            compose.onNodeWithText(label).performTouchInput { down(center); cancel() }
            compose.runOnIdle { assertEquals("cancel must not select again", 1, clicks[index]) }
        }
    }

    @Test fun unselectedCompactOrderButtonsClipPressFeedback() = check(false, true)
    @Test fun selectedCompactOrderButtonsClipPressFeedback() = check(true, true)
    @Test fun ordinaryChoicesUseTheSameClippedFeedback() = check(false, false)
}
