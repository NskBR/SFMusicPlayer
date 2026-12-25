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

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.*
data class Style(val theme:Int=0,val font:Int=0,val accent:Int=0,val ambient:Boolean=true,val intensity:Int=43,val blur:Int=35,val square:Boolean=false,val compact:Boolean=false,val motion:Boolean=true,val short:Boolean=false,val duration:Boolean=false,val dots:Boolean=true,val rounded:Boolean=false,val fast:Boolean=true,val grid:Boolean=false){
    val color get()=palette[accent]
    val base get()=listOf(Color.Black,Color(0xff17191d),Color(0xff101a2b),Color(0xff241719))[theme]
    val family get()=listOf(FontFamily.SansSerif,FontFamily.Serif,FontFamily.Monospace,FontFamily.Cursive)[font]
}
val palette=listOf(Color(0xffff684c),Color(0xffffa120),Color(0xff5de4bd),Color(0xff89c5ff),Color(0xffceb1ff),Color.White)
val LocalStyle=staticCompositionLocalOf{Style()}
fun SharedPreferences.style()=Style(getInt("uiTheme",0),getInt("uiFont",0),getInt("uiAccent",0),getBoolean("uiAmbient",true),getInt("uiIntensity",43),getInt("uiBlur",35),getBoolean("uiCrop",false),getBoolean("uiCompact",false),getBoolean("uiMotion",true),getBoolean("uiShort",false),getBoolean("uiDuration",false),getBoolean("uiDots",true),getBoolean("uiRounded",false),getBoolean("uiFast",true),getBoolean("uiGrid",false))
fun Style.typography():Typography{
    val t=Typography()
    fun TextStyle.f()=copy(fontFamily=family)
    return t.copy(bodyLarge=t.bodyLarge.f(),bodyMedium=t.bodyMedium.f(),bodySmall=t.bodySmall.f(),labelLarge=t.labelLarge.f(),labelMedium=t.labelMedium.f(),titleLarge=t.titleLarge.f(),titleMedium=t.titleMedium.f(),titleSmall=t.titleSmall.f())
}
@Composable fun PreferencesPage(scan:()->Unit,reset:()->Unit){
    val ctx=LocalContext.current
    val p=ctx.prefs
    val style=LocalStyle.current
    var page by remember{mutableIntStateOf(0)}
    var change by remember{mutableIntStateOf(0)}
    val values=remember(style,change){p.all}
    fun update(k:String,v:Any){
        val e=p.edit()
        if(v is Int)e.putInt(k,v) else e.putBoolean(k,v as Boolean)
        e.apply();change++
    }
    @Composable fun toggle(label:String,k:String,default:Boolean=false){
        val on=values[k] as? Boolean?:default
        Row(Modifier.fillMaxWidth().clickable{update(k,!on)}.heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f));Switch(on,{update(k,it)})
        }
    }
    @Composable fun bar(label:String,k:String,default:Int,range:IntRange,unit:String){
        val v=values[k] as? Int?:default
        Row{Text(label,Modifier.weight(1f));Text("$v $unit",color=style.color)}
        Slider(v.toFloat(),{update(k,it.roundToInt())},valueRange=range.first.toFloat()..range.last.toFloat())
    }
    @Composable fun choices(label:String,k:String,names:List<String>){
        Text(label,Modifier.padding(vertical=10.dp),fontWeight=FontWeight.Bold)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            names.forEachIndexed{i,n->FilterChip(selected=(values[k]?:0)==i,onClick={update(k,i)},label={Text(n)})}
        }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding()){
        ScrollableTabRow(page,edgePadding=0.dp,containerColor=Color.Transparent){listOf("Músicas","Interface","Permissões","Atualizar").forEachIndexed{i,t->Tab(page==i,{page=i},text={Text(t)})}}
        key(page){Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=12.dp)){
            if(page==0){
                toggle("Crossfade","fade")
                Text("Misture o fim de uma faixa com o início da próxima. A transição automática usa mais bateria.",color=gray,fontSize=13.sp)
                if(p.getBoolean("fade",false)){
                    bar("Duração","fadeSec",4,1..12,"s")
                    toggle("Preservar álbuns contínuos","sameAlbum")
                    choices("Curva de volume","curve",listOf("Potência constante","Linear"))
                }
                HorizontalDivider(Modifier.padding(vertical=14.dp))
                Option(Icons.Default.Refresh,"Escanear músicas",scan)
                Option(Icons.Default.Restore,"Resetar metadados",reset)
                Text("A leitura normal mantém suas edições. O reset volta a usar os dados dos arquivos.",color=gray,fontSize=13.sp)
                toggle("Mostrar progresso na notificação","scanNote",true)
                if(!ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()){
                    TextButton({ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName))}){Text("Permitir notificações no Android")}
                }
            }else if(page==2){PermissionList()}else if(page==3){UpdatePage()}else{
                toggle("Modo Ambient","uiAmbient",true)
                if(style.ambient){
                    bar("Intensidade","uiIntensity",43,10..65,"%")
                    if(Build.VERSION.SDK_INT>=31)bar("Desfoque","uiBlur",35,8..80,"dp")
                    toggle("Transição suave entre capas","uiMotion",true)
                }
                choices("Tema","uiTheme",listOf("Preto","Grafite","Noite","Vinho"))
                Text("Cor de destaque",Modifier.padding(vertical=12.dp))
                Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween){
                    palette.forEachIndexed{i,c->IconButton({update("uiAccent",i)}){
                        Box(Modifier.size(32.dp).background(c,CircleShape).semantics{contentDescription=listOf("Coral","Âmbar","Menta","Azul","Lilás","Branco")[i]},contentAlignment=Alignment.Center){if(i==style.accent)Icon(Icons.Default.Check,null,tint=Color.Black)}
                    }}
                }
                choices("Fonte","uiFont",listOf("Sistema","Serifada","Mono","Cursiva"))
                toggle("Lista compacta","uiCompact")
                toggle("Preencher capas quadradas","uiCrop")
                TextButton({val edit=p.edit();p.all.keys.filter{it.startsWith("ui")}.forEach{edit.remove(it)};edit.apply();change++}){Text("Restaurar aparência")}
            }
        }}
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MiniSeek(song:Song,position:Long,p:MediaController){
    var preview by remember(song.id){mutableStateOf<Float?>(null)}
    val duration=song.ms.coerceAtLeast(1).toFloat()
    val col=LocalStyle.current.color
    Box(Modifier.fillMaxWidth().height(28.dp).background(Color(0xff0d0d0d)),contentAlignment=Alignment.Center){
        Slider((preview?:position.toFloat()).coerceIn(0f,duration),{preview=it},Modifier.fillMaxWidth().semantics{contentDescription="Posição da música"},valueRange=0f..duration,onValueChangeFinished={
            preview?.let{p.seekTo(it.toLong())};preview=null
        },thumb={Spacer(Modifier.size(if(preview==null)12.dp else 18.dp).background(if(preview==null)Color.White else col,CircleShape))},track={state->
            Box(Modifier.fillMaxWidth().height(2.dp).background(Color.DarkGray)){Spacer(Modifier.fillMaxHeight().fillMaxWidth(state.value/duration).background(col))}
        })
        preview?.let{Text(clock(it.toLong())+" / "+clock(song.ms),Modifier.offset(y=(-32).dp).background(Color.Black,RoundedCornerShape(8.dp)).padding(6.dp),fontSize=13.sp)}
    }
}


@Composable fun PermissionList(){
    val ctx=LocalContext.current
    var revision by remember{mutableIntStateOf(0)}
    DisposableEffect(ctx){
        val life=(ctx as ComponentActivity).lifecycle
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)revision++}
        life.addObserver(observer)
        onDispose{life.removeObserver(observer)}
    }
    val uri=android.net.Uri.parse("package:"+ctx.packageName)
    fun details()=ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri))
    key(revision){
        val access=ctx.checkSelfPermission(if(Build.VERSION.SDK_INT>=33)"android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE")==0
        val notify=ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
        val install=ctx.packageManager.canRequestPackageInstalls()
        listOf("Músicas e áudio" to access,"Notificações" to notify,"Instalar atualizações" to install).forEachIndexed{i,(t,enabled)->
            Row(Modifier.fillMaxWidth().clickable{
                runCatching{
                    when(i){
                        0->details()
                        1->ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName))
                        else->ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,uri))
                    }
                }.onFailure{details()}
            }.padding(vertical=16.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(t,fontWeight=FontWeight.Bold);Text(if(enabled)"Permitido" else "Não permitido",color=if(enabled)Color(0xff79d9b8) else gray,fontSize=13.sp)}
                Icon(Icons.Default.OpenInNew,"Gerenciar")
            }
        }
        Text("Para liberar a biblioteca, abra Permissões nos detalhes do app e autorize o acesso a músicas e áudio. Notificações e instalação de atualizações são opcionais.",color=gray,fontSize=14.sp)
    }
}


@Composable fun LibraryMenu(show:(String)->Unit,scan:()->Unit){
    var sub by remember{mutableIntStateOf(0)}
    val p=LocalContext.current.prefs
    val style=LocalStyle.current
    androidx.compose.ui.window.Popup(alignment=Alignment.TopEnd,offset=IntOffset(0,with(LocalDensity.current){74.dp.roundToPx()}),onDismissRequest={show("")},properties=androidx.compose.ui.window.PopupProperties(focusable=true)){
        Column(Modifier.width(273.dp).heightIn(max=(LocalConfiguration.current.screenHeightDp-120).coerceAtLeast(260).dp).background(Color(0xff292929),RoundedCornerShape(8.dp)).verticalScroll(rememberScrollState())){
            @Composable fun entry(t:String,on:Boolean?=null,arrow:Boolean=false,click:()->Unit){
                Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(horizontal=16.dp).heightIn(min=47.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(t,Modifier.weight(1f),color=Color.White,fontFamily=style.family)
                    if(arrow)Icon(Icons.Default.ChevronRight,null,tint=Color.White)
                    if(on!=null)Checkbox(on,null)
                }
            }
            if(sub!=0){
                entry("‹  Voltar"){sub=0}
                if(sub==1)listOf("Lista","Lista compacta","Grade").forEachIndexed{i,t->
                    entry(t,if(i==2)style.grid else !style.grid&&style.compact==(i==1)){p.edit().putBoolean("uiCompact",i==1).putBoolean("uiGrid",i==2).apply();show("")}
                }else listOf("Reproduzir","Enfileirar","Abrir opções").forEachIndexed{i,t->
                    entry(t,p.getInt("uiAction",0)==i){p.edit().putInt("uiAction",i).apply();show("")}
                }
            }else{
                entry("Ver faixas como…",arrow=true){sub=1}
                entry("Ação de clique",arrow=true){sub=2}
                entry("Ocultar faixas curtas (< 30 s)",style.short){p.edit().putBoolean("uiShort",!style.short).apply()}
                entry("Exibir duração",style.duration){p.edit().putBoolean("uiDuration",!style.duration).apply()}
                entry("Mostrar os três pontos",style.dots){p.edit().putBoolean("uiDots",!style.dots).apply()}
                entry("Cantos arredondados",style.rounded){p.edit().putBoolean("uiRounded",!style.rounded).apply()}
                entry("Rolagem rápida",style.fast){p.edit().putBoolean("uiFast",!style.fast).apply()}
                entry("Escanear músicas"){scan()}
                entry("Multisseleção"){show("multi")}
                entry("Configurações"){show("settings")}
            }
        }
    }
}
