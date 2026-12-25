package br.sf.player

import android.content.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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

@Composable fun PlaylistPage(names:Set<String>,favorites:Set<String>,songs:List<Song>,revision:Int,refresh:(Set<String>)->Unit,play:(Song,List<Song>)->Unit,shuffle:(List<Song>)->Unit,more:(Song)->Unit){
    val prefs=LocalContext.current.prefs
    var selected by remember{mutableStateOf<String?>(null)}
    var action by remember{mutableStateOf("")}
    var name by remember{mutableStateOf("")}
    val byId=remember(songs){songs.associateBy{it.id}}
    fun ids(n:String)=if(n=="Favoritas")favorites.toList() else prefs.getString("list:$n","").orEmpty().split(",").filter{it.isNotEmpty()}
    val current=selected.orEmpty()
    val original=remember(current,revision,names,favorites){ids(current)}
    val list=original.mapNotNull{byId[it]}
    fun save(items:List<String>){
        prefs.edit().putString("list:$current",items.distinct().joinToString(",")).apply()
        refresh(names)
    }
    BackHandler(selected!=null&&action.isEmpty()){selected=null}
    LazyColumn(Modifier.fillMaxSize()){
        if(selected==null){
            item{Option(Icons.Default.Add,"Criar playlist"){name="";action="Criar playlist"}}
            items(listOf("Favoritas")+names.sorted()){n->
                val songsHere=ids(n).mapNotNull{byId[it]}
                Row(Modifier.fillMaxWidth().clickable{selected=n}.padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
                    if(songsHere.isNotEmpty())Cover(songsHere.first()) else Icon(if(n=="Favoritas")Icons.Default.Favorite else Icons.Default.QueueMusic,null,Modifier.size(48.dp),tint=gray)
                    Column(Modifier.padding(horizontal=12.dp).weight(1f)){
                        Text(n,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                        Text("${songsHere.size} faixas · "+clock(songsHere.sumOf{it.ms}),color=gray,fontSize=13.sp)
                    }
                    Icon(Icons.Default.ChevronRight,null)
                }
            }
        }else{
            item{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Action(Icons.Default.ArrowBack,"Playlists"){selected=null}
                    Text(current,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=20.sp,fontWeight=FontWeight.Bold)
                    if(current!="Favoritas"){
                        Action(Icons.Default.Add,"Adicionar músicas"){action="Adicionar músicas"}
                        Action(Icons.Default.Edit,"Renomear"){name=current;action="Renomear"}
                        Action(Icons.Default.Delete,"Excluir playlist"){action="Excluir"}
                    }
                }
                if(list.isNotEmpty())Row(Modifier.fillMaxWidth(),Arrangement.SpaceEvenly){
                    TextButton({play(list.first(),list)}){Icon(Icons.Default.PlayArrow,null);Text("Reproduzir")}
                    TextButton({shuffle(list)}){Icon(Icons.Default.Shuffle,null);Text(" Aleatório")}
                }else Text(if(current=="Favoritas")"Adicione músicas pelo coração." else "Use + para adicionar músicas.",Modifier.padding(16.dp))
            }
            itemsIndexed(list,key={_,s->s.id}){index,s->
                Row(Modifier.fillMaxWidth().clickable{play(s,list)}.padding(start=8.dp,top=5.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically){
                    Cover(s,Modifier.size(40.dp));Description(s,Modifier.weight(1f))
                    if(current!="Favoritas"){
                        fun move(delta:Int){
                            val result=original.toMutableList()
                            java.util.Collections.swap(result,result.indexOf(s.id),result.indexOf(list[index+delta].id))
                            save(result)
                        }
                        if(index>0)Action(Icons.Default.KeyboardArrowUp,"Subir"){move(-1)}
                        if(index<list.lastIndex)Action(Icons.Default.KeyboardArrowDown,"Descer"){move(1)}
                        Action(Icons.Default.RemoveCircleOutline,"Remover da playlist"){save(original-s.id)}
                    }
                    Action(Icons.Default.MoreVert,"Opções"){more(s)}
                }
            }
        }
    }
    when(action){
        "Adicionar músicas"->PickSongs(songs,original.toSet(),{action=""}){save(original+it);action=""}
        "Excluir"->AlertDialog(onDismissRequest={action=""},title={Text("Excluir $current?")},text={Text("Os arquivos de música serão mantidos.")},confirmButton={TextButton({
            prefs.edit().remove("list:$current").apply();refresh(names-current);selected=null;action=""
        }){Text("Excluir")}},dismissButton={TextButton({action=""}){Text("Cancelar")}})
        ""->Unit
        else->AlertDialog(onDismissRequest={action=""},title={Text(action)},text={OutlinedTextField(name,{name=it},label={Text("Nome da playlist")},singleLine=true)},confirmButton={
            TextButton({
                val n=name.trim()
                if(action=="Renomear"){
                    prefs.edit().remove("list:$current").putString("list:$n",original.joinToString(",")).apply()
                    refresh(names-current+n)
                }else refresh(names+n)
                selected=n;action=""
            },enabled=name.isNotBlank()&&(names+"Favoritas").none{it.equals(name.trim(),true)}){Text("Salvar")}
        },dismissButton={TextButton({action=""}){Text("Cancelar")}})
    }
}
@Composable fun PickSongs(songs:List<Song>,already:Set<String>,close:()->Unit,confirm:(List<String>)->Unit){
    var search by remember{mutableStateOf("")}
    var chosen by remember{mutableStateOf(setOf<String>())}
    val filtered=remember(search,songs){songs.filter{it.id !in already&&(it.title+" "+it.artist).simple().contains(search.simple())}}
    AlertDialog(onDismissRequest=close,title={Text("Selecionar faixas")},text={
        Column{
            OutlinedTextField(search,{search=it},singleLine=true,placeholder={Text("Título ou artista")})
            TextButton({chosen=if(filtered.all{it.id in chosen})chosen-filtered.map{it.id}.toSet() else chosen+filtered.map{it.id}}){Text("Selecionar ou desmarcar todas")}
            LazyColumn(Modifier.heightIn(max=380.dp)){
                items(filtered,key={it.id}){s->
                    Row(Modifier.fillMaxWidth().clickable{chosen=if(s.id in chosen)chosen-s.id else chosen+s.id}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                        Checkbox(s.id in chosen,null);Description(s,Modifier.weight(1f))
                    }
                }
            }
        }
    },confirmButton={TextButton({confirm(chosen.toList())},enabled=chosen.isNotEmpty()){Text("Adicionar (${chosen.size})")}},dismissButton={TextButton(close){Text("Cancelar")}})
}

