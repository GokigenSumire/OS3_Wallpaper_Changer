package dev.abdus.apps.shimmer.collage

import org.junit.Assert.*
import org.junit.Test

class CollageModelTest {
    private fun document()=CollageDocument(width=1000,height=2000,layers=listOf(CollageLayer(id="one",uri="file:///original.png")))
    @Test fun singleImageGridCopiesReferencesAndCreatesUniqueLayerIds(){
        val grid=CollageLayout.arrange(document(),2)
        assertEquals(4,grid.layers.size);assertEquals(1,grid.layers.map{it.uri}.distinct().size)
        assertEquals(4,grid.layers.map{it.id}.distinct().size);assertEquals(.25f,grid.layers[0].x,0f);assertEquals(.75f,grid.layers[3].y,0f)
    }
    @Test fun duplicateIsIndependentAndCappedAtSix(){
        var d=document();repeat(8){d=CollageLayout.duplicate(d,d.layers.first().id)}
        assertEquals(6,d.layers.size);assertEquals(1,d.layers.map{it.uri}.distinct().size)
        assertNotEquals(d.layers[0].id,d.layers[1].id)
    }
    @Test fun topmostLayerWinsHitTestAndRotationUsesCanvasPixels(){
        val d=document().copy(layers=listOf(CollageLayer(id="bottom",uri="file:///a"),CollageLayer(id="top",uri="file:///b",width=.2f,height=.2f,rotation=90f)))
        assertEquals("top",CollageLayout.hit(d,.5f,.5f));assertEquals("top",CollageLayout.hit(d,.65f,.5f))
        assertEquals("bottom",CollageLayout.hit(d,.5f,.65f));assertNull(CollageLayout.hit(d,0f,0f))
    }
    @Test fun transformsAreFiniteAndBounded(){
        val layer=document().layers.single().copy(x=10f,y=-10f,scale=20f,rotation=540f).normalized()
        assertEquals(1.25f,layer.x,0f);assertEquals(-.25f,layer.y,0f);assertEquals(5f,layer.scale,0f);assertEquals(-180f,layer.rotation,0f)
        assertThrows(IllegalArgumentException::class.java){layer.copy(x=Float.NaN).normalized()}
        assertThrows(IllegalArgumentException::class.java){layer.copy(uri="https://remote/image").normalized()}
    }
    @Test fun unsafeProjectIdsAndExcessiveOutputAreRejected(){
        assertThrows(IllegalArgumentException::class.java){document().copy(id="../outside").normalized()}
        assertThrows(IllegalArgumentException::class.java){document().copy(width=4000,height=8000).normalized()}
        val size=CollageLayout.canvasSize(4000,8000);assertTrue(size.first.toLong()*size.second<=8_000_000)
        assertEquals(.5f,size.first.toFloat()/size.second,.001f)
    }
}
