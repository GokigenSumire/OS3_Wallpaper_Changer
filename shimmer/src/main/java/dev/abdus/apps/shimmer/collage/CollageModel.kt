package dev.abdus.apps.shimmer.collage

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.*

@Serializable
data class CollageLayer(val id: String = UUID.randomUUID().toString(), val uri: String,
    val x: Float = 0.5f, val y: Float = 0.5f, val width: Float = 0.8f, val height: Float = 0.8f,
    val scale: Float = 1f, val rotation: Float = 0f, val mirror: Boolean = false, val crop: Boolean = false) {
    fun normalized(): CollageLayer {
        require(listOf(x,y,width,height,scale,rotation).all { it.isFinite() })
        require(uri.substringBefore(':') in setOf("file", "content", "android.resource"))
        return copy(x=x.coerceIn(-0.25f,1.25f),y=y.coerceIn(-0.25f,1.25f),width=width.coerceIn(.05f,1.5f),
            height=height.coerceIn(.05f,1.5f),scale=scale.coerceIn(.2f,5f),rotation=((rotation+180)%360+360)%360-180)
    }
}

@Serializable
data class CollageDocument(val id: String = UUID.randomUUID().toString(), val name: String = "组合画面",
    val width: Int = 1080, val height: Int = 2400, val background: Int = 0,
    val layers: List<CollageLayer> = emptyList()) {
    fun normalized(): CollageDocument {
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}")))
        require(width in 256..4096 && height in 256..8192 && width.toLong()*height <= 8_000_000L)
        require(layers.size <= 6 && layers.map { it.id }.distinct().size == layers.size)
        return copy(name=name.take(48),background=background.coerceIn(0,3),layers=layers.map { it.normalized() })
    }
}

object CollageLayout {
    fun canvasSize(width: Int, height: Int): Pair<Int,Int> {
        require(width > 0 && height > 0)
        val factor=minOf(1.0,4096.0/width,8192.0/height,sqrt(8_000_000.0/(width.toDouble()*height)))
        return max(256,(width*factor).toInt()) to max(256,(height*factor).toInt())
    }
    /** Templates duplicate references, never source files. */
    fun arrange(document: CollageDocument, columns: Int): CollageDocument {
        require(columns in 1..6)
        var layers=document.layers
        if(layers.size==1) layers=List(if(columns==2)4 else 2) { layers[0].copy(id=UUID.randomUUID().toString()) }
        val rows=ceil(layers.size.toDouble()/columns).toInt().coerceAtLeast(1)
        return document.copy(layers=layers.mapIndexed { i,l -> l.copy(x=(i%columns+.5f)/columns,y=(i/columns+.5f)/rows,
            width=1f/columns-.02f,height=1f/rows-.02f,scale=1f,rotation=0f) }).normalized()
    }
    fun duplicate(document: CollageDocument, id: String): CollageDocument {
        if(document.layers.size>=6) return document
        val source=document.layers.firstOrNull { it.id==id } ?: return document
        return document.copy(layers=document.layers+source.copy(id=UUID.randomUUID().toString(),x=source.x+.03f,y=source.y+.03f)).normalized()
    }
    fun hit(document: CollageDocument, x: Float, y: Float): String? = document.layers.lastOrNull { l ->
        val px=(x-l.x)*document.width;val py=(y-l.y)*document.height
        val rad=Math.toRadians(l.rotation.toDouble());val cx=cos(rad)*px+sin(rad)*py;val cy=-sin(rad)*px+cos(rad)*py
        abs(cx)<=l.width*document.width*l.scale/2 && abs(cy)<=l.height*document.height*l.scale/2
    }?.id
}
