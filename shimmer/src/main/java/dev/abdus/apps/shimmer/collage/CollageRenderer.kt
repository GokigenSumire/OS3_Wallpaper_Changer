package dev.abdus.apps.shimmer.collage

import android.graphics.*
import dev.abdus.apps.shimmer.p3.BackgroundBlur

object CollageRenderer {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun background(images: Map<String,Bitmap>, document: CollageDocument): Bitmap? {
        if(document.background!=0) return null
        val image=images[document.layers.firstOrNull()?.uri] ?: return null
        val size=BackgroundBlur.targetSize(image.width,image.height)
        val scaled=Bitmap.createScaledBitmap(image,size.first,size.second,true)
        val pixels=IntArray(size.first*size.second);scaled.getPixels(pixels,0,size.first,0,0,size.first,size.second)
        BackgroundBlur.blurAndDim(pixels,size.first,size.second,radius=4,passes=3)
        if(scaled!==image) scaled.recycle()
        return Bitmap.createBitmap(pixels,size.first,size.second,Bitmap.Config.ARGB_8888)
    }
    fun draw(canvas: Canvas, document: CollageDocument, images: Map<String,Bitmap>, background: Bitmap?, selected: String? = null) {
        canvas.drawColor(when(document.background){1->Color.WHITE;2->Color.rgb(224,242,253);3->Color.BLACK;else->Color.rgb(225,236,245)})
        val w=document.width.toFloat();val h=document.height.toFloat()
        if(background!=null) canvas.drawBitmap(background,null,RectF(0f,0f,w,h),paint)
        document.layers.forEach { l ->
            val count=canvas.save()
            canvas.translate(l.x*w,l.y*h);canvas.rotate(l.rotation);canvas.scale(l.scale*(if(l.mirror)-1 else 1),l.scale)
            val bw=l.width*w;val bh=l.height*h
            canvas.clipRect(-bw/2,-bh/2,bw/2,bh/2)
            images[l.uri]?.let { image ->
                val factor=if(l.crop) maxOf(bw/image.width,bh/image.height) else minOf(bw/image.width,bh/image.height)
                val iw=image.width*factor;val ih=image.height*factor
                canvas.drawBitmap(image,null,RectF(-iw/2,-ih/2,iw/2,ih/2),paint)
            }
            if(l.id==selected){val border=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(35,151,220);style=Paint.Style.STROKE;strokeWidth=5f/l.scale};canvas.drawRect(-bw/2+2,-bh/2+2,bw/2-2,bh/2-2,border)}
            canvas.restoreToCount(count)
        }
    }
}
