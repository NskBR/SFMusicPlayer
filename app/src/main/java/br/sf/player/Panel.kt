package br.sf.player

import android.content.*
import android.os.*
import android.provider.MediaStore
import android.database.ContentObserver
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.session.*
import kotlinx.coroutines.*
import java.time.YearMonth
import kotlin.math.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Focus(s:Song,position:Long,playing:Boolean,p:MediaController,favorite:Boolean,toggle:()->Unit,close:()->Unit,fav:()->Unit,more:()->Unit,panel:(String)->Unit){
    val ctx=LocalContext.current
    // Keep the last decoded bitmap while a cold cover loads. Never publish stale reads.
    var displayed by remember{mutableStateOf<Art?>(cachedArt(s,true)?:cachedArt(s,false))}
    val art=cachedArt(s,true)?:cachedArt(s,false)?:displayed
    LaunchedEffect(s.id,LibraryScan.generation){
        displayed=withContext(Dispatchers.IO){ctx.loadArt(s,true)}
    }
    val center=androidx.compose.ui.text.style.TextAlign.Center
    val prefs=LocalContext.current.prefs
    var rating by remember(s.id){mutableIntStateOf(prefs.getInt("stars"+s.id,0))}
    var shift by remember{mutableFloatStateOf(0f)}
    
    var seek by remember(s){mutableStateOf<Float?>(null)}
    var repeatMode by remember{mutableIntStateOf(p.repeatMode)}
    var shuffle by remember{mutableStateOf(p.shuffleModeEnabled)}
    val limit=with(LocalDensity.current){78.dp.toPx()}
    val maxCover=(LocalConfiguration.current.screenHeightDp-344).coerceIn(145,480).dp
    Box(Modifier.fillMaxSize().offset{IntOffset(0,shift.toInt())}.background(Color.Black)){
    Ambient(art,false,true)
    Column(Modifier.fillMaxSize()
        .draggable(rememberDraggableState{shift=(shift+it).coerceAtLeast(-limit)},Orientation.Vertical,onDragStopped={
            if(shift>limit||it>1200){close()} else {if(shift< -limit*.8)panel("queue");shift=0f}
        }).padding(horizontal=4.dp),Arrangement.SpaceEvenly,Alignment.CenterHorizontally){
        Row(verticalAlignment=Alignment.CenterVertically){
            Action(Icons.Default.BarChart,"Equalizador"){panel("eq")}
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                Text("REPRODUZINDO DE",fontSize=10.sp,letterSpacing=1.5.sp,color=Color.LightGray)
                Text(s.album,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
            }
            Action(Icons.Default.Settings,"Opções",more)
        }
        Cover(s,Modifier.weight(1f,fill=false).sizeIn(maxWidth=maxCover,maxHeight=maxCover).aspectRatio(1f).pointerInput(p){
            var dx=0f
            detectHorizontalDragGestures(onDragStart={dx=0f},onDragEnd={if(dx< -100)p.seekToNextMediaItem() else if(dx>100)p.seekToPreviousMediaItem()}){_,d->dx+=d}
        },art)
        Column(Modifier.fillMaxWidth().padding(horizontal=14.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Text(s.title,fontSize=22.sp,fontWeight=FontWeight.Bold,textAlign=center,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(s.artist,color=Color.LightGray,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
            Text(clock(seek?.toLong()?:position),color=Color.LightGray,fontSize=11.sp)
            Slider(seek?:position.toFloat(),{seek=it},Modifier.weight(1f).padding(horizontal=8.dp),valueRange=0f..s.ms.coerceAtLeast(1).toFloat(),onValueChangeFinished={seek?.let{p.seekTo(it.toLong())};seek=null},colors=SliderDefaults.colors(thumbColor=Color.LightGray,activeTrackColor=Color.LightGray,inactiveTrackColor=Color.White.copy(alpha=.28f)),thumb={Spacer(Modifier.size(13.dp).background(Color.LightGray,CircleShape))},track={state->
                Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha=.28f))){
                    Spacer(Modifier.fillMaxHeight().fillMaxWidth((state.value/s.ms.coerceAtLeast(1)).coerceIn(0f,1f)).background(Color.LightGray))
                }
            })
            Text(clock(s.ms),color=Color.LightGray,fontSize=11.sp)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),Arrangement.SpaceBetween,Alignment.CenterVertically){
            IconButton({shuffle=!shuffle;p.shuffleModeEnabled=shuffle}){Icon(Icons.Default.Shuffle,"Aleatório",tint=if(shuffle)coral else Color.White)}
            Action(Icons.Default.ChevronLeft,"Anterior"){p.seekToPreviousMediaItem()}
            FilledIconButton(toggle,Modifier.size(64.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.White.copy(alpha=.31f),contentColor=Color.White)){
                Icon(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,"Reproduzir ou pausar",Modifier.size(34.dp))
            }
            Action(Icons.Default.ChevronRight,"Próxima"){p.seekToNextMediaItem()}
            IconButton({repeatMode=(repeatMode+1)%3;p.repeatMode=repeatMode}){Icon(if(repeatMode==1)Icons.Default.RepeatOne else Icons.Default.Repeat,"Repetir",tint=if(repeatMode>0)coral else Color.White)}
        }
        if(LocalStyle.current.counter)Text("${p.currentMediaItemIndex+1}/${p.mediaItemCount}",color=Color.LightGray,fontSize=11.sp)
        if(LocalStyle.current.stars)Row{
            (1..5).forEach{n->
                Icon(Icons.Default.Star,"$n estrelas",Modifier.size(30.dp).clickable{
                    rating=if(rating==n)0 else n;prefs.edit().putInt("stars"+s.id,rating).apply()
                }.padding(5.dp),tint=Color.White.copy(alpha=if(n<=rating).93f else .26f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),Arrangement.SpaceBetween){
            Action(Icons.Default.QueueMusic,"Fila"){panel("queue")}
            Action(Icons.Default.KeyboardArrowDown,"Minimizar",close)
            Action(if(favorite)Icons.Default.Favorite else Icons.Default.FavoriteBorder,"Favorita",fav)
        }
    }
}
}
@Composable fun Queue(p:MediaController,order:List<String>,songs:Map<String,Song>,dismiss:()->Unit){
    Heading("Fila · "+order.size)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=480.dp)){
        itemsIndexed(order){i,id->
            Row(Modifier.fillMaxWidth().clickable{p.seekToDefaultPosition(i);p.play();dismiss()}.padding(start=12.dp),verticalAlignment=Alignment.CenterVertically){
                Text(songs[id]?.title?:"Indisponível",Modifier.weight(1f),fontFamily=songFont,fontSize=16.sp,letterSpacing=0.sp,maxLines=1,color=if(i==p.currentMediaItemIndex)coral else Color.White,overflow=TextOverflow.Ellipsis)
                if(i>0)Action(Icons.Default.KeyboardArrowUp,"Subir"){p.moveMediaItem(i,i-1)}
                if(i<order.lastIndex)Action(Icons.Default.KeyboardArrowDown,"Descer"){p.moveMediaItem(i,i+1)}
                Action(Icons.Default.Close,"Remover"){p.removeMediaItem(i);if(order.size==1)dismiss()}
            }
        }
    }
}
@Composable fun Editor(song:Song,cancel:()->Unit,save:(Song)->Unit){
    val ctx=LocalContext.current
    val prefs=ctx.prefs
    val fields=remember{mutableStateListOf(song.title,song.artist,song.album,song.genre,song.track,song.disc)}
    var lyrics by remember{mutableStateOf(prefs.getString("lyrics"+song.id,"").orEmpty())}
    var editLyrics by remember{mutableStateOf(false)}
    val info by produceState("",song.id){
        value=withContext(Dispatchers.IO){
            val parts=mutableListOf(android.text.format.Formatter.formatFileSize(ctx,song.bytes))
            val extractor=android.media.MediaExtractor()
            try{
                extractor.setDataSource(ctx,song.uri,null)
                if(extractor.trackCount>0){
                    val fmt=extractor.getTrackFormat(0)
                    if(fmt.containsKey("sample-rate"))parts.add((fmt.getInteger("sample-rate")/1000f).toString()+" kHz")
                    if(song.ms>0)parts.add("≈"+song.bytes*8/song.ms+" kbps")
                }
            }catch(_:Exception){}finally{extractor.release()}
            parts.add(song.path.substringAfterLast('.',"").uppercase())
            parts.joinToString(" · ")
        }
    }
    @Composable fun field(i:Int,label:String,m:Modifier=Modifier.fillMaxWidth()){
        TextField(fields[i],{if(i<4||it.all{ch->ch.isDigit()||ch=='/'})fields[i]=it},m,label={Text(label)},maxLines=3,
            colors=TextFieldDefaults.colors(focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent))
    }
    androidx.compose.ui.window.Dialog(onDismissRequest={if(editLyrics)editLyrics=false else cancel()}){
        Surface(color=Color(0xff272727),shape=RoundedCornerShape(10.dp)){
            Column(Modifier.padding(14.dp)){
                Text(if(editLyrics)"Editar letra" else "Editar faixa",fontSize=21.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(8.dp))
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){
                    if(editLyrics)OutlinedTextField(lyrics,{lyrics=it},Modifier.fillMaxWidth(),minLines=9,label={Text("Letra salva no aplicativo")})
                    else{
                        field(0,"Título");field(1,"Artista");field(2,"Álbum")
                        Row{field(4,"Nº da faixa",Modifier.weight(1.4f));field(5,"Disco",Modifier.weight(1f))}
                        field(3,"Gênero")
                        Text("Caminho do arquivo",Modifier.padding(top=12.dp),color=gray,fontSize=12.sp)
                        Text(song.path,fontSize=12.sp,color=gray)
                        if(info.isEmpty())Skeleton(Modifier.fillMaxWidth(.8f).height(30.dp)) else Text(info+"\n"+prefs.getInt("n"+song.id,0)+" reproduções · "+song.year,Modifier.fillMaxWidth().padding(vertical=8.dp),fontSize=12.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        TextButton({editLyrics=true},Modifier.align(Alignment.CenterHorizontally)){Text("Editar letra")}
                        Text("Alterações salvas apenas no aplicativo.",color=gray,fontSize=12.sp)
                    }
                }
                Row(Modifier.align(Alignment.End)){
                    if(editLyrics)TextButton({editLyrics=false}){Text("Voltar à faixa")}
                    else{
                        TextButton(cancel){Text("Cancelar")}
                        TextButton({
                            val edit=prefs.edit()
                            fields.forEachIndexed{i,t->edit.putString("tag"+song.id+"."+(i+1),t.trim())}
                            edit.putString("lyrics"+song.id,lyrics).apply()
                            save(song.copy(title=fields[0].trim(),artist=fields[1].trim(),album=fields[2].trim(),genre=fields[3].trim(),track=fields[4],disc=fields[5]))
                        },enabled=fields.take(3).all{it.isNotBlank()}){Text("Salvar")}
                    }
                }
            }
        }
    }
}
