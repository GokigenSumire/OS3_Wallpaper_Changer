package dev.abdus.apps.shimmer.collage

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.util.AtomicFile
import androidx.room.withTransaction
import dev.abdus.apps.shimmer.database.*
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.p1.P1SourceKind
import dev.abdus.apps.shimmer.p1.P1SourceIntents
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlin.math.*

class CollageStore(private val context: Context, private val target: WallpaperTarget) {
    private val root=File(context.filesDir,"collages/${target.name}").apply { mkdirs() }
    private val projects=File(root,"projects").apply { mkdirs() }
    companion object { val json=Json { ignoreUnknownKeys=true;encodeDefaults=true } }
    @Volatile var unreadableProjects: Int = 0
        private set
    fun list(): List<CollageDocument> {
        var failures=0
        val files=projects.listFiles()?.map{if(it.name.endsWith(".json.bak"))File(it.parentFile,it.name.removeSuffix(".bak"))else it}
            ?.filter{it.extension=="json"}?.distinctBy{it.name}?.sortedByDescending{it.lastModified()}.orEmpty()
        val result=files.mapNotNull { file ->
            runCatching { json.decodeFromString(CollageDocument.serializer(),AtomicFile(file).openRead().bufferedReader().use{it.readText()}).normalized() }
                .getOrElse { failures++; null }
        }
        unreadableProjects=failures
        return result
    }
    fun write(document: CollageDocument) {
        val value=document.normalized()
        val destination=File(projects,"${value.id}.json")
        val pending=File(projects,"${value.id}.${UUID.randomUUID()}.pending")
        try {
            java.io.FileOutputStream(pending).use { output ->
                output.write(json.encodeToString(value).toByteArray(Charsets.UTF_8));output.fd.sync()
            }
            java.nio.file.Files.move(pending.toPath(),destination.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { if(pending.exists())pending.delete() }

    }
    suspend fun retain(uri: Uri): String = withContext(Dispatchers.IO) {
        require(uri.scheme in setOf("content","file","android.resource"))
        if(uri.scheme!="content" || P1SourceIntents.persistReadPermission(context,uri)) return@withContext uri.toString()
        // Providers without persistent grants use one app-owned original, shared by copied layers.
        val assets=File(root,"assets").apply{mkdirs()};val file=File(assets,UUID.randomUUID().toString()+".image")
        context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { output ->
            val bytes=ByteArray(64*1024);var total=0L
            while(true){currentCoroutineContext().ensureActive();val count=input.read(bytes);if(count<0)break;total+=count;require(total<=256L*1024*1024){"图片过大"};output.write(bytes,0,count)}
        } }
        Uri.fromFile(file).toString()
    }
    suspend fun images(document: CollageDocument, preview: Boolean): Map<String,Bitmap> = withContext(Dispatchers.IO) {
        val uris=document.layers.map { it.uri }.distinct();val edge=if(preview)768 else minOf(2048,sqrt(12_000_000.0/uris.size.coerceAtLeast(1)).toInt())
        val loaded=linkedMapOf<String,Bitmap>()
        try {
            for(uri in uris){currentCoroutineContext().ensureActive()
                loaded[uri]=ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,Uri.parse(uri))) { decoder,info,_ ->
                    require(info.size.width.toLong()*info.size.height <= 300_000_000L) { "图片尺寸过大" }
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    decoder.setTargetSampleSize(ceil(max(info.size.width,info.size.height).toDouble()/edge).toInt().coerceAtLeast(1))
                }
            }
            loaded
        } catch(e:Throwable){loaded.values.forEach{it.recycle()};throw e}
    }
    /** A composite is one normal P1 image. Editing changes its access URI atomically, keeping one source/link. */
    suspend fun publish(document: CollageDocument) = withContext(Dispatchers.IO) {
        val value=document.normalized();require(value.layers.isNotEmpty()) { "请先添加图片" }
        val loaded=images(value,false);var result:Bitmap?=null;var bg:Bitmap?=null
        try {
            result=Bitmap.createBitmap(value.width,value.height,Bitmap.Config.ARGB_8888);bg=CollageRenderer.background(loaded,value)
            CollageRenderer.draw(Canvas(result),value,loaded,bg)
            val directory=File(root,"exports/${value.id}/${UUID.randomUUID()}").apply{mkdirs()}
            val safeName=value.name.ifBlank { "组合画面" }.replace(Regex("[\\\\/:*?\"<>|]"),"_")
            val exported=File(directory,"$safeName.png");val atomic=AtomicFile(exported);val stream=atomic.startWrite()
            try{check(result.compress(Bitmap.CompressFormat.PNG,100,stream));atomic.finishWrite(stream)}catch(e:Exception){atomic.failWrite(stream);throw e}
            check(exported.isFile && exported.length()>0) { "组合图未写入" }
            currentCoroutineContext().ensureActive()
            write(value) // A failed project write cannot change the published database.
            val database=ShimmerDatabase.getInstance(context,target);val dao=database.p1SourceDao();val sourceId="collage:${value.id}"
            val uri=Uri.fromFile(exported).toString();val now=Instant.now().toString()
            database.withTransaction {
                val previous=dao.getSource(sourceId)
                dao.registerSource(previous?.copy(rootUri=uri,updatedAt=now) ?: P1SourceEntity(sourceId,uri,P1SourceKind.SINGLE_DOCUMENT.name,createdAt=now,updatedAt=now))
                dao.commitScan(sourceId,listOf(P1ImageRecordEntity("collage-image:${value.id}",uri,value.name.ifBlank { "组合画面" },"$safeName.png",
                    sizeBytes=exported.length(),width=value.width,height=value.height,createdAt=now,updatedAt=now,mediaType="IMAGE")),"APP_OWNED",now)
            }
        } finally { result?.recycle();bg?.recycle();loaded.values.forEach { it.recycle() } }
    }
}
