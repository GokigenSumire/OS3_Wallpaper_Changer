package dev.abdus.apps.shimmer.collage

import android.app.Application
import android.net.Uri
import androidx.lifecycle.*
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.encodeToString

class CollageViewModel(app: Application, private val target: WallpaperTarget, private val saved: SavedStateHandle): AndroidViewModel(app) {
    val store=CollageStore(app,target)
    private val _document=MutableStateFlow(runCatching { saved.get<String>("draft")?.let { CollageStore.json.decodeFromString(CollageDocument.serializer(),it).normalized() } }.getOrNull())
    val document: StateFlow<CollageDocument?> = _document
    val projects=MutableStateFlow<List<CollageDocument>>(emptyList())
    val pickerPage=MutableStateFlow<List<dev.abdus.apps.shimmer.database.P1ImageRecordEntity>>(emptyList())
    val pickerModel=MutableStateFlow(dev.abdus.apps.shimmer.ui.playback.QueueModel.EMPTY)
    val pickerOffset=MutableStateFlow(0)
    val pickerLoading=MutableStateFlow(false)
    private var pickerJob: Job? = null
    private var pickerGeneration=0L
    fun loadPicker(delta:Int=0){
        val offset=(pickerOffset.value+delta*50).coerceAtLeast(0)
        val generation=++pickerGeneration
        pickerJob?.cancel();pickerLoading.value=true
        pickerJob=viewModelScope.launch {
            try{
                val (page,model)=withContext(Dispatchers.IO){
                    val dao=dev.abdus.apps.shimmer.database.ShimmerDatabase.getInstance(getApplication(),target).p1SourceDao()
                    val images=dao.collageImagePage(50,offset)
                    images to CollagePickerQueue.model(images,dao.getPlaybackLinksForUris(images.map{it.uri}))
                }
                if(generation==pickerGeneration){pickerPage.value=page;pickerModel.value=model;pickerOffset.value=offset}
            }
            catch(e:Exception){if(e is CancellationException)throw e;message.value="读取图库失败，请重试"}finally{if(generation==pickerGeneration)pickerLoading.value=false}
        }
    }
    val busy=MutableStateFlow(false)
    val message=MutableStateFlow<String?>(null)
    val selected=MutableStateFlow<String?>(_document.value?.layers?.lastOrNull()?.id)
    private var original: CollageDocument? = runCatching { saved.get<String>("original")?.let { CollageStore.json.decodeFromString(CollageDocument.serializer(),it) } }.getOrNull()
    private val undo=ArrayDeque<CollageDocument>();private val redo=ArrayDeque<CollageDocument>()
    val dirty get()=_document.value!=null && _document.value!=original
    init { refresh() }
    fun refresh(){viewModelScope.launch { projects.value=withContext(Dispatchers.IO){store.list()};if(store.unreadableProjects>0)message.value="部分组合工程无法读取，原文件已保留" }}
    private fun put(value: CollageDocument?){_document.value=value;saved["draft"]=value?.let{CollageStore.json.encodeToString(it)}}
    fun open(value: CollageDocument){original=value;saved["original"]=CollageStore.json.encodeToString(value);put(value);selected.value=value.layers.lastOrNull()?.id;undo.clear();redo.clear()}
    fun create(width:Int,height:Int){val size=CollageLayout.canvasSize(width,height);original=null;saved["original"]=null;put(CollageDocument(name="组合${projects.value.size+1}",width=size.first,height=size.second));selected.value=null;undo.clear();redo.clear()}
    fun close(){put(null);original=null;saved["original"]=null;selected.value=null;undo.clear();redo.clear()}
    fun checkpoint(){document.value?.let{undo.addLast(it);while(undo.size>20)undo.removeFirst()};redo.clear()}
    fun change(record:Boolean=true, edit:(CollageDocument)->CollageDocument){if(busy.value)return;val old=document.value?:return;val next=edit(old).normalized();if(next==old)return;if(record)checkpoint();put(next)}
    fun layer(id:String,record:Boolean=true,edit:(CollageLayer)->CollageLayer)=change(record){d->d.copy(layers=d.layers.map{if(it.id==id)edit(it)else it})}
    fun undo(){if(undo.isEmpty()||busy.value)return;document.value?.let{redo.addLast(it)};put(undo.removeLast())}
    fun redo(){if(redo.isEmpty()||busy.value)return;document.value?.let{undo.addLast(it)};put(redo.removeLast())}
    fun duplicate(){val id=selected.value?:return;change{CollageLayout.duplicate(it,id)};selected.value=document.value?.layers?.lastOrNull()?.id}
    fun asTemplate(){change{it.copy(id=java.util.UUID.randomUUID().toString(),name=it.name+"副本")};original=null;saved["original"]=null}
    fun add(uris:List<Uri>,replace:String?=null){if(busy.value)return;busy.value=true;viewModelScope.launch {
        try{
            val capacity=if(replace==null)6-(document.value?.layers?.size?:0)else 1
            val retained=uris.take(capacity).map { store.retain(it) }
            val old=document.value?:return@launch;checkpoint()
            val next=if(replace!=null)old.copy(layers=old.layers.map{if(it.id==replace)it.copy(uri=retained.firstOrNull()?:it.uri)else it})
                else old.copy(layers=old.layers+retained.map{CollageLayer(uri=it)})
            put(if(old.layers.isEmpty()&&next.layers.size>1)CollageLayout.arrange(next,if(next.layers.size==2)1 else 2)else next.normalized())
            selected.value=if(replace!=null)replace else document.value?.layers?.lastOrNull()?.id
        }catch(e:Exception){if(e is CancellationException)throw e;message.value="添加失败，请重新选择图片"}finally{busy.value=false}
    }}
    fun save(onSaved:()->Unit = {}){if(busy.value)return;val snapshot=document.value?:return;busy.value=true;viewModelScope.launch {
        try{store.publish(snapshot);original=snapshot;saved["original"]=CollageStore.json.encodeToString(snapshot);refresh();message.value="已保存并加入图库";onSaved()}
        catch(e:Exception){if(e is CancellationException)throw e;message.value="保存未完成，请重试；原图库内容保留"}
        finally{busy.value=false}
    }}
}
