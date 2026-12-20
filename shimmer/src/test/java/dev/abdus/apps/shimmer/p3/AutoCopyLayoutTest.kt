package dev.abdus.apps.shimmer.p3

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class AutoCopyLayoutTest {
    @Test fun explicitModesAlwaysAddOneTwoOrThreeCopiesAndKeepEveryCopyInTheViewport() {
        for (extra in 1..3) for ((w,h) in listOf(1920 to 1080, 3000 to 4000, 100 to 1000)) {
            val matrices = AutoCopyLayout.matrices(ImageTransform(), w,h,900,2000,true,extra)
            assertEquals(extra+1,matrices.size)
            for (m in matrices) {
                assertTrue(m.all { it.isFinite() })
                assertTrue(abs(m[12])+abs(m[0])+abs(m[4]) <= 1.001f)
                assertTrue(abs(m[13])+abs(m[1])+abs(m[5]) <= 1.001f)
            }
            val vertical = w.toFloat()/h >= 900f/2000
            for ((a,b) in matrices.zipWithNext()) {
                if (vertical) assertEquals(a[13]-(abs(a[1])+abs(a[5])),b[13]+abs(b[1])+abs(b[5]),.0001f)
                else assertEquals(a[12]-(abs(a[0])+abs(a[4])),b[12]+abs(b[0])+abs(b[4]),.0001f)
            }
        }
    }
    @Test fun fixedCopiesKeepOverallPanZoomMirrorAndQuarterTurns() {
        val base=AutoCopyLayout.matrices(ImageTransform(rotationDegrees=90f),100,200,900,2000,true,3)
        val changed=AutoCopyLayout.matrices(ImageTransform(rotationDegrees=90f,userScale=1.4f,offsetX=.1f,offsetY=.2f,mirrorHorizontal=true),100,200,900,2000,true,3)
        assertEquals(4,changed.size)
        assertEquals(.2f,changed.map{it[12]}.average().toFloat(),.0001f)
        assertEquals(-.4f,changed.map{it[13]}.average().toFloat(),.0001f)
        assertEquals(abs(base[0][1])*1.4f,abs(changed[0][1]),.0001f)
        assertTrue(base[0][1]*changed[0][1]<0f)
        assertEquals(1,AutoCopyLayout.matrices(ImageTransform(rotationDegrees=45f),100,200,900,2000,true,3).size)
    }
    @Test fun landscapeCopiesShareAnExactEdgeAndKeepBothFramesWhole() {
        val matrices=AutoCopyLayout.matrices(ImageTransform(),200,100,100,200,true)
        assertEquals(2,matrices.size)
        assertEquals(1f,matrices[0][0],.0001f);assertEquals(.25f,matrices[0][5],.0001f)
        assertEquals(matrices[0][13]-matrices[0][5],matrices[1][13]+matrices[1][5],.0001f)
        assertFalse(AutoCopyLayout.coversViewport(matrices))
    }
    @Test fun squarePairCanCoverPhoneViewportWithoutAGap() {
        val matrices=AutoCopyLayout.matrices(ImageTransform(),100,100,100,200,true)
        assertEquals(2,matrices.size);assertTrue(AutoCopyLayout.coversViewport(matrices))
    }
    @Test fun narrowPortraitUsesTwoHorizontalCopies() {
        val matrices=AutoCopyLayout.matrices(ImageTransform(),100,1000,100,200,true)
        assertEquals(2,matrices.size)
        assertEquals(matrices[0][12]-matrices[0][0],matrices[1][12]+matrices[1][0],.0001f)
    }
    @Test fun matchingRatioAndAlreadyFillingPortraitRemainSingle() {
        assertEquals(1,AutoCopyLayout.matrices(ImageTransform(),900,2000,900,2000,true).size)
        assertEquals(1,AutoCopyLayout.matrices(ImageTransform(),3000,4000,900,2000,true).size)
    }
    @Test fun disabledAutoPreservesTheExactUserPlacement() {
        val t=ImageTransform(fitMode=FitMode.CONTAIN,offsetX=.2f,userScale=1.3f,rotationDegrees=45f)
        val single=AutoCopyLayout.matrices(t,200,100,100,200,false)
        assertEquals(1,single.size);assertArrayEquals(TransformMath.foregroundMvp(t,200,100,100,200),single.single(),0f)
        assertEquals(1,AutoCopyLayout.matrices(t,200,100,100,200,true).size)
    }
    @Test fun quarterTurnsUseTheDisplayedOrientationAndKeepPanAndMirror() {
        val t=ImageTransform(rotationDegrees=90f,mirrorHorizontal=true,offsetX=.1f,offsetY=.2f)
        val matrices=AutoCopyLayout.matrices(t,100,200,100,200,true)
        assertEquals(2,matrices.size)
        assertEquals(.2f,matrices[0][12],.0001f)
        assertEquals(-.4f,(matrices[0][13]+matrices[1][13])/2,.0001f)
        assertTrue(abs(matrices[0][1])>0)
    }
    @Test fun invalidSizesHaveOneSafeFiniteMatrix() {
        val matrices=AutoCopyLayout.matrices(ImageTransform(),0,100,100,200,true)
        assertEquals(1,matrices.size);assertTrue(matrices.single().all{it.isFinite()})
    }
}
