package dev.abdus.apps.shimmer.collage

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import dev.abdus.apps.shimmer.p10.WallpaperTarget
import dev.abdus.apps.shimmer.ui.ShimmerTheme
import dev.abdus.apps.shimmer.ui.components.ChoicePill
import dev.abdus.apps.shimmer.ui.theme.ThemeModeStore

class CollageActivity: ComponentActivity() {
    companion object { fun intent(context:Context,target:WallpaperTarget)=Intent(context,CollageActivity::class.java).putExtra("target",target.name) }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
        val target=runCatching{WallpaperTarget.valueOf(intent.getStringExtra("target")?:"HOME")}.getOrDefault(WallpaperTarget.HOME)
        val factory=object:AbstractSavedStateViewModelFactory(this,null){
            @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(key:String,modelClass:Class<T>,handle:SavedStateHandle):T=CollageViewModel(application,target,handle) as T
        }
        val vm=ViewModelProvider(this,factory)[CollageViewModel::class.java]
        setContent { ShimmerTheme(darkTheme=ThemeModeStore(this).load().isDark(isSystemInDarkTheme())) { CollageEditor(vm,when(target){WallpaperTarget.HOME->"桌面";WallpaperTarget.LOCK->"锁屏";WallpaperTarget.REAR->"背屏"},onExit={finish()}) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
private fun CollageEditor(vm:CollageViewModel,target:String,onExit:()->Unit){
    val doc by vm.document.collectAsState();val projects by vm.projects.collectAsState();val busy by vm.busy.collectAsState();val selected by vm.selected.collectAsState();val message by vm.message.collectAsState()
    val context=androidx.compose.ui.platform.LocalContext.current
    var confirmLeave by remember{mutableStateOf(false)}
    var replacement by rememberSaveable{mutableStateOf<String?>(null)}
    var galleryPicker by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->if(uris.isNotEmpty())vm.add(uris,replacement);replacement=null}
    fun back(){if(busy)return;if(doc==null)onExit()else if(vm.dirty)confirmLeave=true else vm.close()}
    BackHandler{back()}
    LaunchedEffect(message){message?.let{Toast.makeText(context,it,Toast.LENGTH_LONG).show();vm.message.value=null}}
    Scaffold(topBar={TopAppBar(title={Text("组合画面 · $target")},navigationIcon={IconButton(onClick={back()},enabled=!busy){Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回")}},actions={
        if(doc!=null)TextButton(onClick={vm.save()},enabled=!busy && doc!!.layers.isNotEmpty()){Text("保存")}
    })}){padding->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(doc==null){
                Button(onClick={val bounds=context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds;vm.create(bounds.width(),bounds.height())},modifier=Modifier.fillMaxWidth()){Text("新建组合")}
                projects.forEach{project->OutlinedButton(onClick={vm.open(project)},modifier=Modifier.fillMaxWidth()){Text(project.name.ifBlank { "组合画面" }+"  ·  ${project.layers.size}层")}}
            }else{
                val current=doc!!
                OutlinedTextField(value=current.name,onValueChange={name->vm.change{it.copy(name=name)}},label={Text("名称")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                val uris=remember(current.layers){current.layers.map{it.uri}.distinct()}
                val images by produceState<Map<String,android.graphics.Bitmap>>(emptyMap(),uris){
                    value=emptyMap()
                    if(uris.isNotEmpty())try{value=vm.store.images(current,true)}catch(e:Exception){if(e is kotlinx.coroutines.CancellationException)throw e;vm.message.value="图片无法读取，请选中图层后替换"}
                }
                val bg=remember(images,current.background,uris.firstOrNull()){CollageRenderer.background(images,current)}
                BoxWithConstraints(Modifier.fillMaxWidth().height(400.dp).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.3f)),contentAlignment=Alignment.Center){
                    val ratio=current.width.toFloat()/current.height;val canvasWidth=minOf(maxWidth,400.dp*ratio);val canvasHeight=canvasWidth/ratio
                    Canvas(Modifier.size(canvasWidth,canvasHeight).pointerInput(busy){
                        if(busy)return@pointerInput
                        awaitEachGesture {
                            val down=awaitFirstDown(requireUnconsumed=false)
                            val startDoc=vm.document.value?:return@awaitEachGesture
                            val id=CollageLayout.hit(startDoc,down.position.x/size.width,down.position.y/size.height)
                            vm.selected.value=id
                            if(id!=null){down.consume();var began=false
                                do{val event=awaitPointerEvent();val pan=event.calculatePan();val zoom=event.calculateZoom();val rotation=event.calculateRotation()
                                    if(pan.x.isFinite()&&pan.y.isFinite()&&zoom.isFinite()&&zoom>0f&&rotation.isFinite()&&(pan.getDistance()>0f||zoom!=1f||rotation!=0f)){if(!began){vm.checkpoint();began=true};vm.layer(id,false){it.copy(x=it.x+pan.x/size.width,y=it.y+pan.y/size.height,scale=it.scale*zoom.coerceIn(.25f,4f),rotation=it.rotation+rotation.coerceIn(-360f,360f))};event.changes.forEach{it.consume()}}
                                }while(event.changes.any{it.pressed})
                            }
                        }
                    }){
                        drawIntoCanvas { canvas -> val native=canvas.nativeCanvas;val count=native.save();native.scale(size.width/current.width,size.height/current.height);CollageRenderer.draw(native,current,images,bg,selected);native.restoreToCount(count) }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(onClick={replacement=null;picker.launch(arrayOf("image/*"))},enabled=!busy && current.layers.size<6,modifier=Modifier.weight(1f)){Text("添加图片")}
                    OutlinedButton(onClick={vm.undo()},enabled=!busy){Text("撤销")};OutlinedButton(onClick={vm.redo()},enabled=!busy){Text("重做")}
                }
                OutlinedButton(onClick={replacement=null;galleryPicker=true;vm.loadPicker()},enabled=!busy && current.layers.size<6,modifier=Modifier.fillMaxWidth()){Text("从已有图库选取")}
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf("纵排" to 1,"横排" to current.layers.size.coerceAtLeast(2),"网格" to 2).forEach{(name,cols)->OutlinedButton(onClick={vm.change{CollageLayout.arrange(it,cols)}},enabled=!busy && current.layers.isNotEmpty()){Text(name)}}
                    OutlinedButton(onClick={vm.asTemplate()},enabled=!busy){Text("另存副本")}
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf("柔和模糊","白色","浅蓝","黑色").forEachIndexed{index,label->ChoicePill(label,current.background==index,{vm.change{it.copy(background=index)}},enabled=!busy)}
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    current.layers.forEachIndexed{index,layer->ChoicePill("图层${index+1}",selected==layer.id,{vm.selected.value=layer.id},enabled=!busy)}
                }
                current.layers.firstOrNull{it.id==selected}?.let{layer->
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton(onClick={vm.duplicate()},enabled=!busy && current.layers.size<6){Text("复制")}
                        OutlinedButton(onClick={replacement=layer.id;picker.launch(arrayOf("image/*"))},enabled=!busy){Text("替换")}
                        OutlinedButton(onClick={vm.layer(layer.id){it.copy(mirror=!it.mirror)}},enabled=!busy){Text("镜像")}
                        OutlinedButton(onClick={vm.layer(layer.id){it.copy(crop=!it.crop)}},enabled=!busy){Text(if(layer.crop)"裁切"else"完整")}
                        OutlinedButton(onClick={vm.change{it.copy(layers=it.layers.filterNot{l->l.id==layer.id}+layer)}},enabled=!busy){Text("置顶")}
                        OutlinedButton(onClick={vm.change{it.copy(layers=it.layers.filterNot{l->l.id==layer.id})};vm.selected.value=null},enabled=!busy){Text("删除层")}
                    }
                    CollageSlider("水平位置",layer.x,-.25f..1.25f,busy,vm){value->vm.layer(layer.id,false){it.copy(x=value)}}
                    CollageSlider("垂直位置",layer.y,-.25f..1.25f,busy,vm){value->vm.layer(layer.id,false){it.copy(y=value)}}
                    CollageSlider("缩放",layer.scale,.2f..5f,busy,vm){value->vm.layer(layer.id,false){it.copy(scale=value)}}
                    CollageSlider("旋转",layer.rotation,-180f..180f,busy,vm){value->vm.layer(layer.id,false){it.copy(rotation=value)}}
                }
                Text("保存为一张组合图加入图库，工程可继续编辑。",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if(galleryPicker){
        val page by vm.pickerPage.collectAsState();val offset by vm.pickerOffset.collectAsState();val loading by vm.pickerLoading.collectAsState()
        var picked by remember{mutableStateOf<Set<String>>(emptySet())}
        val capacity=6-(doc?.layers?.size?:0)
        ModalBottomSheet(onDismissRequest={galleryPicker=false}, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=16.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("选择图片",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    Text("${picked.size}/$capacity",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                    TextButton(onClick={galleryPicker=false}){Text("取消")}
                }
                if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                val pickerModel by vm.pickerModel.collectAsState()
                CollageGalleryQueue(pickerModel,picked,capacity,loading) { uri ->
                    if(!loading&&(uri in picked||picked.size<capacity)) picked=if(uri in picked)picked-uri else picked+uri
                }
                if(page.isEmpty()&&!loading)Text("本页暂无图片")
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    TextButton(onClick={vm.loadPicker(-1)},enabled=!loading&&offset>0){Text("上一页")}
                    TextButton(onClick={vm.loadPicker(1)},enabled=!loading&&page.size==50){Text("下一页")}
                }
                Button(onClick={vm.add(picked.map{android.net.Uri.parse(it)});galleryPicker=false},enabled=!loading&&picked.isNotEmpty(),modifier=Modifier.fillMaxWidth().padding(bottom=12.dp)) {
                    Text("加入组合（${picked.size}）")
                }
            }
        }
    }
    if(confirmLeave)AlertDialog(onDismissRequest={confirmLeave=false},title={Text("保存组合修改？")},
        confirmButton={TextButton(onClick={confirmLeave=false;vm.save{vm.close()}}){Text("保存并返回")}},
        dismissButton={Row{TextButton(onClick={confirmLeave=false;vm.close()}){Text("不保存")};TextButton(onClick={confirmLeave=false}){Text("继续编辑")}}})
}

@Composable
private fun CollageSlider(label:String,value:Float,range:ClosedFloatingPointRange<Float>,busy:Boolean,vm:CollageViewModel,onChange:(Float)->Unit){
    var dragging by remember{mutableStateOf(false)}
    Column{Text(label,style=MaterialTheme.typography.labelMedium);Slider(value=value.coerceIn(range.start,range.endInclusive),onValueChange={if(!dragging){vm.checkpoint();dragging=true};onChange(it)},onValueChangeFinished={dragging=false},valueRange=range,enabled=!busy)}
}
