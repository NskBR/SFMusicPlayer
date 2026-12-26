package br.sf.player

import android.content.*
import androidx.compose.animation.core.*
import androidx.compose.ui.semantics.*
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

@Composable fun Action(icon:ImageVector,label:String,click:()->Unit){
    IconButton(onClick=click){Icon(icon,label)}
}
@Composable fun Option(icon:ImageVector,label:String,click:()->Unit){
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(18.dp),verticalAlignment=Alignment.CenterVertically){
        Icon(icon,null);Spacer(Modifier.width(16.dp));Text(label)
    }
}
@Composable fun artwork(s:Song?,large:Boolean=false):Art?{
    val ctx=LocalContext.current
    return key(s?.id,large){produceState<Art?>(s?.let{cachedArt(it,large)},LibraryScan.generation){
        if(s!=null)value=withContext(Dispatchers.IO){ctx.loadArt(s,large)}
    }.value}
}
@Composable fun Cover(s:Song,m:Modifier=Modifier.size(48.dp),art:Art?=artwork(s)){
    val bitmap=art?.bitmap
    Box(m.clip(RoundedCornerShape(if(LocalStyle.current.rounded)9.dp else 1.dp)).background(Color.Black),contentAlignment=Alignment.Center){
        if(art==null)Skeleton(Modifier.fillMaxSize())
        else if(bitmap!=null)Image(bitmap.asImageBitmap(),s.album,Modifier.fillMaxSize(),contentScale=if(LocalStyle.current.square)ContentScale.Crop else ContentScale.Fit)
        else Icon(Icons.Default.MusicNote,null,Modifier.fillMaxSize(.42f),tint=Color(0xffc4a6a1))
    }
}
val songFont=androidx.compose.ui.text.font.FontFamily.SansSerif
val artistInk=Color(0xffc6c6ca)
@Composable fun Description(s:Song,m:Modifier){
    val active=LocalTrack.current==s.id
    Column(m.padding(horizontal=12.dp)){
        Text(s.title,fontFamily=songFont,fontSize=16.sp,lineHeight=21.sp,letterSpacing=0.sp,fontWeight=if(active)FontWeight.SemiBold else FontWeight.Normal,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(s.artist,fontFamily=songFont,fontSize=14.sp,lineHeight=19.sp,letterSpacing=0.sp,fontWeight=if(active)FontWeight.Medium else FontWeight.Normal,color=if(active)Color.White else artistInk,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Track(s:Song,play:()->Unit,more:()->Unit){
    Row(Modifier.fillMaxWidth().combinedClickable(onClick=play,onLongClick=more).padding(start=8.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically){
        Cover(s,Modifier.size(if(LocalStyle.current.compact)40.dp else 53.dp));Description(s,Modifier.weight(1f))
        if(LocalStyle.current.duration)Text(clock(s.ms),color=gray,fontSize=12.sp)
        if(LocalStyle.current.dots)Action(Icons.Default.MoreVert,"Opções de "+s.title,more)
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Tracks(list:List<Song>,play:(Song,List<Song>)->Unit,more:(Song)->Unit,random:((List<Song>)->Unit)?=null){
    var descending by remember{mutableStateOf(false)}
    val sorted=remember(list,descending){if(descending)list.reversed().sortedBy{it.title.trackSection()=='#'} else list}
    val grid=LocalStyle.current.grid
    val fast=LocalStyle.current.fast
    val state=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val alphabet=(if(descending)"ZYXWVUTSRQPONMLKJIHGFEDCBA0" else "0ABCDEFGHIJKLMNOPQRSTUVWXYZ")+"#"
    var letter by remember{mutableIntStateOf(-1)}
    val indices=remember(sorted,alphabet){
        val sections=sorted.map{alphabet.indexOf(it.title.trackSection())}
        alphabet.indices.map{target->sections.indexOfFirst{it>=target}.let{if(it<0)list.lastIndex else it}}
    }
    Box(Modifier.fillMaxSize()){
        if(list.isEmpty())Text("Nenhuma faixa aqui",Modifier.padding(24.dp))
        else {
            LazyColumn(Modifier.fillMaxSize().padding(end=if(fast)16.dp else 0.dp),state){
                if(random!=null)item{
                    Row(Modifier.fillMaxWidth().height(62.dp).clickable{random(sorted)}.padding(start=24.dp),verticalAlignment=Alignment.CenterVertically){
                        Icon(Icons.Default.Shuffle,null)
                        Text("REPRODUÇÃO ALEATÓRIA",Modifier.weight(1f).padding(start=20.dp),letterSpacing=1.sp,fontSize=13.sp)
                        Action(Icons.Default.Sort,"Inverter ordem"){descending=!descending;scope.launch{state.scrollToItem(0)}}
                    }
                }
                if(grid)items(sorted.chunked(2)){row->
                    Row(Modifier.padding(6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        row.forEach{s->Column(Modifier.weight(1f).combinedClickable(onClick={play(s,sorted)},onLongClick={more(s)})){
                            Cover(s,Modifier.fillMaxWidth().aspectRatio(1f))
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text(s.title,Modifier.weight(1f),fontFamily=songFont,fontSize=16.sp,letterSpacing=0.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                if(LocalStyle.current.dots)Action(Icons.Default.MoreVert,"Opções"){more(s)}
                            }
                            Text(s.artist+if(LocalStyle.current.duration)" · "+clock(s.ms) else "",fontFamily=songFont,color=artistInk,fontSize=14.sp,maxLines=1)
                        }}
                        if(row.size==1)Spacer(Modifier.weight(1f))
                    }
                }else items(sorted,key={it.id}){s->Track(s,{play(s,sorted)},{more(s)})}
            }
            if(fast)Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(24.dp).pointerInput(indices,grid,alphabet){
                awaitEachGesture{
                    val down=awaitFirstDown()
                    down.consume()
                    fun jump(y:Float){
                        val step=(y/size.height*alphabet.length).toInt().coerceIn(0,alphabet.lastIndex)
                        val index=step
                        if(index!=letter){letter=index;scope.launch{state.scrollToItem(if(step==0)0 else indices[index]/(if(grid)2 else 1)+(if(random!=null)1 else 0))}}
                    }
                    jump(down.position.y)
                    try{
                        do{
                            val event=awaitPointerEvent()
                            val finger=event.changes.first()
                            jump(finger.position.y);finger.consume()
                        }while(finger.pressed)
                    }finally{letter=-1}
                }
            }){
                if(letter>=0)Column(Modifier.fillMaxSize(),Arrangement.SpaceEvenly,Alignment.CenterHorizontally){
                    alphabet.forEachIndexed{i,c->Text("$c",color=if(c==alphabet[letter])Color(0xffff9000) else gray,fontSize=11.sp,lineHeight=12.sp)}
                }else Canvas(Modifier.fillMaxSize()){
                    if(!state.canScrollForward&&!state.canScrollBackward)return@Canvas
                    val h=size.height*.09f
                    val fraction=state.firstVisibleItemIndex.toFloat()/((if(grid)(list.size+1)/2 else list.size)-state.layoutInfo.visibleItemsInfo.size).coerceAtLeast(1)
                    drawLine(Color(0xffff9000),androidx.compose.ui.geometry.Offset(size.width/2,(size.height-h)*fraction),androidx.compose.ui.geometry.Offset(size.width/2,(size.height-h)*fraction+h),5.dp.toPx(),StrokeCap.Round)
                }
            }
            if(letter>=0)Box(Modifier.align(Alignment.CenterEnd).padding(end=28.dp).size(86.dp).background(Color(0xffff9000),RoundedCornerShape(50,50,0,50)),contentAlignment=Alignment.Center){Text(alphabet[letter].toString(),color=Color.White,fontSize=44.sp,fontStyle=androidx.compose.ui.text.font.FontStyle.Italic)}
        }
    }
}
@Composable fun Tile(name:String,list:List<Song>,m:Modifier,click:()->Unit){
    Column(m.clickable(onClick=click)){
        Cover(list.first(),Modifier.fillMaxWidth().aspectRatio(1f))
        Text(name,Modifier.padding(top=6.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(list.first().artist,color=gray,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
@Composable fun Groups(groups:Map<String,List<Song>>,grid:Boolean,open:(String,List<Song>)->Unit){
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        if(grid)items(groups.entries.chunked(2)){pair->
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                pair.forEach{(name,list)->Tile(name,list,Modifier.weight(1f)){open(name,list)}}
                if(pair.size==1)Spacer(Modifier.weight(1f))
            }
        }else items(groups.keys.toList()){name->
            val list=groups.getValue(name)
            Row(Modifier.fillMaxWidth().clickable{open(name,list)}.heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
                if(list.isNotEmpty())Cover(list.first()) else Icon(Icons.Default.Favorite,null,tint=coral)
                Text(name,Modifier.padding(12.dp).weight(1f));Text(list.size.toString(),color=gray)
            }
        }
    }
}
@Composable fun Heading(text:String){Text(text,Modifier.padding(16.dp),fontSize=20.sp,fontWeight=FontWeight.SemiBold)}
@Composable fun Home(songs:List<Song>,revision:Int,play:(Song,List<Song>)->Unit,random:(List<Song>)->Unit,open:(String,List<Song>)->Unit){
    val prefs=LocalContext.current.prefs
    val counts=remember(songs,revision){songs.associateWith{prefs.getInt("n"+it.id,0)}}
    val top=remember(counts){songs.filter{counts.getValue(it)>0}.sortedByDescending{counts[it]}}
    val albums=remember(counts){songs.groupBy{it.album}.entries.sortedByDescending{it.value.sumOf{song->counts.getValue(song)}}}
    val fav=songs.filter{it.id in prefs.getStringSet("fav",emptySet()).orEmpty()}
    val recent=remember(songs,revision){songs.filter{prefs.contains("recent"+it.id)}.sortedByDescending{prefs.getLong("recent"+it.id,0)}}
    val month=YearMonth.now()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=28.dp)){
        listOf("Favoritos" to fav,"Mais reproduzidas" to top,"Reproduções recentes" to recent).forEach{(title,list)->
            item{
                Text(title.uppercase(),Modifier.fillMaxWidth().padding(top=18.dp,bottom=10.dp),fontSize=18.sp,fontWeight=FontWeight.Bold,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                if(list.isEmpty())Text(if(title=="Favoritos")"Marque uma faixa com o coração." else "Sem reproduções registradas.",Modifier.padding(horizontal=16.dp),color=gray)
                else {
                    val width=(LocalConfiguration.current.screenWidthDp-18).dp/4
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(2.dp),contentPadding=PaddingValues(horizontal=6.dp)){
                        items(list.take(20)){s->Column(Modifier.width(width).clickable{play(s,list)}){
                            Cover(s,Modifier.size(width))
                            Text(s.title,Modifier.fillMaxWidth().padding(top=5.dp),fontFamily=songFont,fontSize=13.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        }}
                    }
                    Row(Modifier.fillMaxWidth(),Arrangement.SpaceEvenly){
                        TextButton({play(list.first(),list)}){Icon(Icons.Default.PlayArrow,null,tint=gray);Text("REPRODUZIR",color=gray,fontSize=11.sp)}
                        TextButton({random(list)}){Icon(Icons.Default.Shuffle,null,tint=gray);Text(" ALEATÓRIO",color=gray,fontSize=11.sp)}
                    }
                }
            }
        }
        item{Heading("Álbuns mais tocados")}
        item{LazyRow(contentPadding=PaddingValues(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            items(albums.filter{e->e.value.any{counts.getValue(it)>0}}.take(12)){(name,list)->Tile(name,list,Modifier.width(110.dp)){open(name,list)}}
        }}
        item{
            Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween){
                    Column(Modifier.weight(1f)){
                        Metric(songs.size,"Faixas");Metric(songs.size-top.size,"Nunca reproduzidas");Metric(prefs.getInt("plays",0),"Reproduções totais")
                    }
                    Column(horizontalAlignment=Alignment.End){
                        Metric(songs.distinctBy{it.artist}.size,"Artistas");Metric(albums.size,"Álbuns");Metric(songs.distinctBy{it.genre}.size,"Gêneros")
                    }
                }
                Spacer(Modifier.height(24.dp))
                Metric(prefs.getInt("plays$month",0),"Reproduções neste mês")
                Metric(hours(prefs.getLong("month$month",0)),"Tempo ouvido neste mês")
                Metric(hours(prefs.getLong("total",0)),"Tempo total de reprodução")
            }
        }
    }
}
@Composable fun Metric(v:Any,label:String){
    Text(v.toString(),Modifier.padding(top=12.dp),fontSize=30.sp,fontWeight=FontWeight.Bold)
    Text(label.uppercase(),color=Color.LightGray,fontSize=12.sp)
}
@Composable fun albumTone(art:Art?,secondary:Boolean=false):Color{
    val color=Color((if(secondary)art?.secondary else art?.tint)?:0xff474747.toInt())
    val scale=.32f/maxOf(.64f,color.red,color.green,color.blue)
    val target=if(!LocalStyle.current.ambient)lerp(LocalStyle.current.base,Color.White,.12f) else Color(.07f+scale*color.red,.07f+scale*color.green,.07f+scale*color.blue)
    return androidx.compose.animation.animateColorAsState(target,androidx.compose.animation.core.tween(620),label="Ambiente").value
}
@Composable fun Dock(active:Int,select:(Int)->Unit){
    Row(Modifier.fillMaxWidth().height(56.dp).background(Color(0xff0d0d0d))){
        val labels=listOf("BIBLIOTECA","FILA","EQUALIZADOR","BUSCA","TOCANDO")
        listOf(Icons.Default.LibraryMusic,Icons.Default.PlaylistPlay,Icons.Default.BarChart,Icons.Default.Search,Icons.Default.MusicNote).forEachIndexed{i,icon->
            Column(Modifier.weight(1f).fillMaxHeight().clickable{select(i)},Arrangement.Center,Alignment.CenterHorizontally){
                Icon(icon,labels[i],tint=if(i==active)Color.White else Color(0xff858585))
                if(i==active)Text(labels[i],fontSize=9.sp,fontWeight=FontWeight.Bold,maxLines=1)
            }
        }
    }
}


val LocalTrack=compositionLocalOf{""}
@Composable fun Ambient(art:Art?,home:Boolean,focus:Boolean=false){
    val style=LocalStyle.current
    if(!style.ambient||art==null){Box(Modifier.fillMaxSize().background(style.base));return}
    androidx.compose.animation.Crossfade(art,animationSpec=androidx.compose.animation.core.tween(if(style.motion)650 else 0),label="Capa"){a->
        Box(Modifier.fillMaxSize().background(style.base)){
            if(Build.VERSION.SDK_INT>=31 && a?.bitmap!=null){
                Image(a.bitmap.asImageBitmap(),null,Modifier.fillMaxSize().scale(1.10f).blur(style.blur.dp),contentScale=ContentScale.Crop,alpha=style.intensity/100f)
            }else{
            val b=remember(a){a?.bitmap?.let{source->
                val tiny=android.graphics.Bitmap.createScaledBitmap(source,24,24,true)
                val output=android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888)
                for(y in 0..7)for(x in 0..7){
                    var sum=0f;val rgb=FloatArray(3)
                    for(j in 0..23)for(i in 0..23){
                        val color=tiny.getPixel(i,j)
                        val dx=i-x*3-1;val dy=j-y*3-1
                        val weight=exp(-(dx*dx+dy*dy)/24f)
                        for(k in 0..2)rgb[k]+=((color shr (16-8*k)) and 255)*weight
                        sum+=weight
                    }
                    val mean=rgb.average().toFloat()/sum
                    fun ch(k:Int)=(mean+1f*(rgb[k]/sum-mean)).coerceIn(0f,255f).toInt()
                    output.setPixel(x,y,android.graphics.Color.rgb(ch(0),ch(1),ch(2)))
                }
                output.asImageBitmap()
            }}
            if(b!=null)Image(b,null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds,alpha=style.intensity/100f,filterQuality=FilterQuality.High)
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha=if(home||focus).15f else .85f),.35f to Color.Transparent,.64f to Color.Black.copy(alpha=if(home||focus).08f else .18f),1f to Color.Black.copy(alpha=if(home||focus).34f else .96f))))
        }
    }
}


@Composable fun Skeleton(modifier:Modifier){
    val pulse=if(LocalStyle.current.motion){
        rememberInfiniteTransition(label="Carregamento").animateFloat(
            initialValue=.09f,targetValue=.20f,
            animationSpec=infiniteRepeatable(tween(780),RepeatMode.Reverse),label="Luz")
    }else null
    Spacer(modifier.clip(RoundedCornerShape(6.dp)).drawBehind{
        drawRect(Color.White.copy(alpha=pulse?.value?:.13f))
    })
}

@Composable fun LibrarySkeleton(startup:Boolean=false){
    Column(Modifier.fillMaxSize().then(if(startup)Modifier.safeDrawingPadding() else Modifier)
        .padding(horizontal=12.dp).semantics{contentDescription="Carregando biblioteca"}){
        if(startup){
            Row(Modifier.height(56.dp),verticalAlignment=Alignment.CenterVertically){
                Skeleton(Modifier.size(25.dp))
                Spacer(Modifier.width(14.dp))
                Skeleton(Modifier.size(138.dp,24.dp))
            }
            Row(Modifier.height(48.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically){
                repeat(4){Skeleton(Modifier.weight(1f).height(14.dp))}
            }
        }
        LazyColumn(Modifier.weight(1f),userScrollEnabled=false){
            items(18){i->
                Row(Modifier.height(if(LocalStyle.current.compact)54.dp else 62.dp),verticalAlignment=Alignment.CenterVertically){
                    Skeleton(Modifier.size(46.dp))
                    Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                        Skeleton(Modifier.fillMaxWidth(.53f+(i*7%5)*.085f).height(14.dp))
                        Skeleton(Modifier.fillMaxWidth(.27f+(i%3)*.09f).height(10.dp))
                    }
                    Skeleton(Modifier.size(5.dp,18.dp))
                }
            }
        }
        if(startup)Row(Modifier.fillMaxWidth().height(58.dp),Arrangement.SpaceAround,Alignment.CenterVertically){
            repeat(5){Skeleton(Modifier.size(22.dp))}
        }
    }
}
