package dev.abdus.apps.shimmer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.abdus.apps.shimmer.p5.SlideDirectionChoice
import dev.abdus.apps.shimmer.ui.effects.components.SlideDirectionCard
import dev.abdus.apps.shimmer.ui.playback.PlayOrder
import dev.abdus.apps.shimmer.ui.playback.components.PlayOrderSection
import dev.abdus.apps.shimmer.ui.playback.components.playbackHeaderMask
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w420dp-h1200dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackControlsLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private fun screenshot(name:String, image:androidx.compose.ui.graphics.ImageBitmap) {
        System.getenv("UI129_SCREENSHOT_DIR")?.let { dir ->
            File(dir).mkdirs()
            File(dir,name).outputStream().use { image.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        }
    }
    // Robolectric has no hardware WindowCapture redraw callback; render the actual decor to native Canvas.
    private fun capture(tag:String): androidx.compose.ui.graphics.ImageBitmap {
        val bounds=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        lateinit var image:android.graphics.Bitmap
        compose.runOnIdle {
            val view=compose.activity.window.decorView
            val whole=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(whole))
            image=android.graphics.Bitmap.createBitmap(whole,bounds.left.toInt(),bounds.top.toInt(),bounds.width.toInt(),bounds.height.toInt())
        }
        return image.asImageBitmap()
    }
    private fun orders(fontScale:Float) {
        val selected=mutableStateOf(PlayOrder.NATURAL_ASC)
        compose.setContent {
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,fontScale)) {
                MaterialTheme { Column(Modifier.width(320.dp).testTag("orders")) { PlayOrderSection(selected.value,{selected.value=it}) } }
            }
        }
        val positions=listOf("名称","时间","随机","手动").map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.center.y }
        positions.forEach { assertEquals(positions.first(),it,.5f) }
        compose.onNodeWithText("时间").performClick()
        compose.runOnIdle { assertEquals(PlayOrder.IMAGE_MODIFIED_DESC,selected.value) }
        val pairs=listOf("图片" to "文件夹","修改时间" to "创建时间","新到旧" to "旧到新")
        val centers=pairs.map { (left,right) ->
            val a=compose.onNodeWithText(left).fetchSemanticsNode().boundsInRoot.center
            val b=compose.onNodeWithText(right).fetchSemanticsNode().boundsInRoot.center
            assertTrue(a.x<b.x);assertEquals(a.y,b.y,.5f);a.x to b.x
        }
        centers.forEach { assertEquals(centers.first().first,it.first,.5f);assertEquals(centers.first().second,it.second,.5f) }
        compose.onNodeWithText("升序 · 旧到新").assertDoesNotExist()
        compose.onNodeWithText("降序 · 新到旧").assertDoesNotExist()
        screenshot("order-320-font-$fontScale.png",capture("orders"))
    }
    @Test fun narrowOrderRowsStayAligned()=orders(1f)
    @Test fun largeFontOrderRowsStayAlignedWithoutWrapping()=orders(1.5f)
    @Test fun maskCoversOnlyTheRoundedPillAndLeavesCornersAndBelowVisible() {
        compose.setContent {
            Box(Modifier.size(320.dp,120.dp).background(Color.Blue).testTag("mask")) {
                Box(Modifier.fillMaxSize().playbackHeaderMask().background(Color.Red))
            }
        }
        val image=capture("mask");val pixels=image.toPixelMap();val scale=image.width/320f
        fun at(x:Float,y:Float)=pixels[(x*scale).toInt(),(y*scale).toInt()].toArgb()
        assertEquals(Color.Blue.toArgb(),at(160f,20f))
        assertEquals(Color.Red.toArgb(),at(4f,20f))
        assertEquals(Color.Red.toArgb(),at(14f,2f))
        assertEquals(Color.Blue.toArgb(),at(14f,28f))
        assertEquals(Color.Red.toArgb(),at(160f,64f))
        screenshot("pill-mask.png",image)
    }
    @Test fun directionStartsCollapsedWithOnlyTheSelectedValue() {
        compose.setContent { MaterialTheme { SlideDirectionCard(SlideDirectionChoice.FOLLOW,{}) } }
        compose.onNodeWithText("跟随播放方向").assertExists()
        compose.onNodeWithText("向左（新图从右侧进入）").assertDoesNotExist()
        compose.onNodeWithText("每次随机").assertDoesNotExist()
    }
}
