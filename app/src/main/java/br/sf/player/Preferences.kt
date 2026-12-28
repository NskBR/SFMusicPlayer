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
data class Style(val theme:Int=0,val font:Int=0,val accent:Int=0,val ambient:Boolean=true,val intensity:Int=43,val blur:Int=35,val square:Boolean=false,val compact:Boolean=false,val motion:Boolean=true,val short:Boolean=false,val duration:Boolean=false,val dots:Boolean=true,val rounded:Boolean=false,val fast:Boolean=true,val grid:Boolean=false,val stars:Boolean=true,val counter:Boolean=true,val miniCover:Boolean=true,val miniArtist:Boolean=true,val seekBar:Boolean=true){
    val color get()=palette[accent]
    val base get()=listOf(Color.Black,Color(0xff17191d),Color(0xff101a2b),Color(0xff241719))[theme]
    val family get()=listOf(FontFamily.SansSerif,FontFamily.Serif,FontFamily.Monospace,FontFamily.Cursive)[font]
}
val palette=listOf(Color(0xffff684c),Color(0xffffa120),Color(0xff5de4bd),Color(0xff89c5ff),Color(0xffceb1ff),Color.White)
val LocalStyle=staticCompositionLocalOf{Style()}
fun SharedPreferences.style()=Style(getInt("uiTheme",0),getInt("uiFont",0),getInt("uiAccent",0),getBoolean("uiAmbient",true),getInt("uiIntensity",43),getInt("uiBlur",35),getBoolean("uiCrop",false),getBoolean("uiCompact",false),getBoolean("uiMotion",true),getBoolean("uiShort",false),getBoolean("uiDuration",false),getBoolean("uiDots",true),getBoolean("uiRounded",false),getBoolean("uiFast",true),getBoolean("uiGrid",false),getBoolean("uiStars",true),getBoolean("uiCounter",true),getBoolean("uiMiniCover",true),getBoolean("uiMiniArtist",true),getBoolean("uiSeekBar",true))
fun Style.typography():Typography{
    val t=Typography()
    fun TextStyle.f()=copy(fontFamily=family)
    return t.copy(bodyLarge=t.bodyLarge.f(),bodyMedium=t.bodyMedium.f(),bodySmall=t.bodySmall.f(),labelLarge=t.labelLarge.f(),labelMedium=t.labelMedium.f(),titleLarge=t.titleLarge.f(),titleMedium=t.titleMedium.f(),titleSmall=t.titleSmall.f())
}
@Composable fun PreferencesPage(close:()->Unit,scan:()->Unit,reset:()->Unit){
    val ctx=LocalContext.current
    val p=ctx.prefs
    val style=LocalStyle.current
    var page by androidx.compose.runtime.saveable.rememberSaveable{mutableIntStateOf(-1)}
    val categories=listOf(
        Triple(Icons.Default.Brush,"Personalização","Tema, cores, fonte e modo Ambient"),
        Triple(Icons.Default.PlayArrow,"Modo foco","Capa, avaliação e posição na fila"),
        Triple(Icons.Default.VerticalAlignBottom,"Miniplayer","Progresso, capa e artista"),
        Triple(Icons.Default.PhotoLibrary,"Interface","Biblioteca, lista e rolagem rápida"),
        Triple(Icons.Default.Headphones,"Áudio","Crossfade, curva de volume e equalizador"),
        Triple(Icons.Default.Album,"Metadados","Escaneamento, capas e edições locais"),
        Triple(Icons.Default.Notifications,"Notificações","Progresso da busca e controles de mídia"),
        Triple(Icons.Default.Shield,"Permissões","Músicas, notificações e instalação"),
        Triple(Icons.Default.SystemUpdate,"Atualizações","Versão instalada e downloads do GitHub"),
        Triple(Icons.Default.Help,"Perguntas frequentes","Reprodução, playlists e biblioteca")
    )
    val indexState=rememberLazyListState()
    fun back(){if(page<0)close() else page=if(page==10)4 else -1}
    BackHandler{back()}
    var change by remember{mutableIntStateOf(0)}
    val values=remember(style,change){p.all}
    fun update(k:String,v:Any){
        val e=p.edit()
        if(v is Int)e.putInt(k,v) else e.putBoolean(k,v as Boolean)
        e.apply();change++
        if(k=="releaseAlerts")ReleaseAlerts.display(ctx)
        if(k=="filterMessages")LibraryScan.generation++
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
    Surface(Modifier.fillMaxSize(),color=lerp(style.base,Color.White,.095f),contentColor=Color.White){
    Column(Modifier.fillMaxSize().safeDrawingPadding()){
        Row(Modifier.fillMaxWidth().background(lerp(style.base,Color.White,.05f)).heightIn(min=58.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
            Action(Icons.Default.ArrowBack,"Voltar",::back)
            Text(if(page==10)"Equalizador" else categories.getOrNull(page)?.second?:"Configurações",Modifier.padding(start=10.dp),fontSize=21.sp,fontWeight=FontWeight.Medium)
        }
        if(page<0)LazyColumn(Modifier.fillMaxSize(),state=indexState,contentPadding=PaddingValues(16.dp,12.dp,16.dp,36.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            item{
                val theme=listOf("Preto","Grafite","Noite","Vinho")[style.theme]
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(lerp(style.base,style.color,.26f),lerp(style.base,Color.White,.08f))))
                    .clickable{page=0}.padding(18.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("Personalização",fontWeight=FontWeight.Bold,fontSize=21.sp)
                        Text("$theme  ·  Ambient "+if(style.ambient)"${style.intensity}%" else "desligado",color=Color.White.copy(.82f),fontSize=13.sp)
                        Row(Modifier.padding(top=15.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                            palette.forEachIndexed{i,c->
                                Box(Modifier.size(17.dp).then(if(style.accent==i)Modifier.border(1.dp,Color.White,CircleShape).padding(3.dp) else Modifier.padding(2.dp)).background(c,CircleShape))
                            }
                        }
                    }
                    Image(androidx.compose.ui.res.painterResource(R.drawable.icon),null,Modifier.size(72.dp))
                }
            }
            val groups=listOf("Seu player" to listOf(4,2,1,3),"Biblioteca e sistema" to listOf(5,6,7,8,9))
            groups.forEach{(title,ids)->
                item{Text(title,Modifier.padding(top=8.dp,start=2.dp),fontWeight=FontWeight.Bold,fontSize=17.sp)}
                if(ids.first()==4){
                    items(ids.chunked(2)){pair->
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            pair.forEach{i->
                                val category=categories[i]
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(.065f))
                                    .clickable{page=i}.padding(14.dp)){
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                        Icon(category.first,null,tint=style.color)
                                        Icon(Icons.Default.ChevronRight,null,tint=gray)
                                    }
                                    Text(if(i==1)"Modo foco" else category.second,Modifier.padding(top=12.dp),fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                                    val detail=when(i){
                                        4->if(p.getBoolean("fade",false))"Crossfade · ${p.getInt("fadeSec",4)} s" else "Crossfade desligado"
                                        2->if(style.seekBar)"Com progresso" else "Sem progresso"
                                        1->if(style.stars)"Com avaliação" else "Sem avaliação"
                                        else->if(style.grid)"Grade" else if(style.compact)"Lista compacta" else "Lista padrão"
                                    }
                                    Text(detail,fontSize=12.sp,lineHeight=16.sp,color=gray)
                                }
                            }
                        }
                    }
                }else item{
                    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(.055f))){
                        ids.forEachIndexed{n,i->
                            val category=categories[i]
                            if(n>0)HorizontalDivider(Modifier.padding(start=52.dp),color=Color.White.copy(.09f))
                            Row(Modifier.fillMaxWidth().clickable{page=i}.padding(horizontal=14.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically){
                                Icon(category.first,null,Modifier.size(21.dp),tint=gray)
                                Text(category.second,Modifier.weight(1f).padding(start=14.dp),fontSize=15.sp)
                                Icon(Icons.Default.ChevronRight,null,tint=gray)
                            }
                        }
                    }
                }
            }
        }else if(page==10)EqualizerPanel()
        else key(page){Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)
            .clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.055f)).padding(16.dp)){
            Row(Modifier.padding(bottom=14.dp),verticalAlignment=Alignment.CenterVertically){
                Icon(categories[page].first,null,tint=style.color)
                Text(categories[page].third,Modifier.padding(start=12.dp),color=gray,fontSize=14.sp,lineHeight=18.sp)
            }
            if(page==4){
                Option(Icons.Default.Tune,"Equalizador e efeitos sonoros"){page=10}
                HorizontalDivider()
                toggle("Crossfade","fade")
                Text("Misture as faixas no fim da música ou ao trocar manualmente. A duração diminui se faltar pouco para o fim.",color=gray,fontSize=13.sp)
                if(p.getBoolean("fade",false)){
                    bar("Duração","fadeSec",4,1..12,"s")
                    toggle("Preservar álbuns na troca automática","sameAlbum")
                    choices("Curva de volume","curve",listOf("Potência constante","Linear"))
                }
            }else if(page==5){
                toggle("Filtrar áudios do WhatsApp e gravações","filterMessages",true)
                Text("Oculta mensagens de voz e áudios sem identificação musical. Desative para conferir os arquivos filtrados.",color=gray,fontSize=13.sp)
                Option(Icons.Default.Refresh,"Escanear músicas",scan)
                Option(Icons.Default.Restore,"Resetar metadados",reset)
                Text("A leitura normal mantém suas edições. O reset volta a usar os dados dos arquivos.",color=gray,fontSize=13.sp)
            }else if(page==6){
                toggle("Avisar quando houver uma atualização","releaseAlerts",true)
                Text("O aviso na biblioteca continua disponível mesmo com a notificação desligada.",color=gray,fontSize=13.sp)
                toggle("Mostrar progresso na notificação","scanNote",true)
                if(!ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()){
                    TextButton({ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName))}){Text("Permitir notificações no Android")}
                }
                val manager=ctx.getSystemService(android.app.NotificationManager::class.java)
                if(manager.getNotificationChannel(LibraryScan.CHANNEL)!=null){
                    TextButton({ctx.startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,LibraryScan.CHANNEL))}){
                        Text(if(LibraryScan.channelBlocked(ctx))"Ativar notificações de busca" else "Configurar canal de escaneamento")
                    }
                }
                Text("A notificação de mídia acompanha a reprodução. O Android controla a exibição na tela de bloqueio.",color=gray)
                TextButton({ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName))}){Text("Notificações do Android")}
            }else if(page==7){PermissionList()}else if(page==8){UpdatePage()}
            else if(page==1){
                toggle("Preencher capas quadradas","uiCrop")
                toggle("Mostrar estrelas de avaliação","uiStars",true)
                toggle("Mostrar posição na fila","uiCounter",true)
            }else if(page==2){
                toggle("Barra de progresso arrastável","uiSeekBar",true)
                toggle("Mostrar capa","uiMiniCover",true)
                toggle("Mostrar artista","uiMiniArtist",true)
                Text("Deslize o miniplayer para cima para abrir o modo foco ou para os lados para trocar de faixa.",color=gray)
            }else if(page==3){
                toggle("Visualização em grade","uiGrid")
                if(!style.grid)toggle("Lista compacta","uiCompact")
                toggle("Exibir duração","uiDuration")
                toggle("Mostrar os três pontos","uiDots",true)
                toggle("Cantos arredondados","uiRounded")
                toggle("Rolagem rápida","uiFast",true)
                toggle("Ocultar faixas com menos de 30 s","uiShort")
                choices("Ação de clique","uiAction",listOf("Tocar","Enfileirar","Opções"))
            }else if(page==9){
                listOf("Como atualizar a biblioteca?" to "Puxe para baixo no início de uma aba. Confira o acesso às músicas em Permissões.",
                    "Como criar uma playlist?" to "Abra Playlists, toque em Criar playlist e use o botão +. Para incluir várias faixas, abra Multisseleção no menu da Biblioteca.",
                    "Como abrir o modo foco?" to "Toque no miniplayer ou arraste-o para cima. Para voltar às faixas, deslize para baixo.",
                    "O reset altera os arquivos?" to "Não. O app relê os dados originais e remove as edições locais dos metadados. Letras, favoritas e histórico são mantidos."
                ).forEach{(q,a)->Text(q,fontWeight=FontWeight.Bold);Text(a,Modifier.padding(top=5.dp,bottom=24.dp),color=gray)}
            }else{
                toggle("Modo Ambient","uiAmbient",true)
                if(style.ambient){
                    bar("Intensidade","uiIntensity",43,10..65,"%")
                    if(Build.VERSION.SDK_INT>=31)bar("Desfoque","uiBlur",35,8..80,"dp")
                    toggle("Transição suave entre capas","uiMotion",true)
                }
                choices("Tema","uiTheme",listOf("Preto","Grafite","Noite","Vinho"))
                Text("Cor de destaque",Modifier.padding(vertical=12.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),Arrangement.SpaceBetween){
                    palette.forEachIndexed{i,c->IconButton({update("uiAccent",i)}){
                        Box(Modifier.size(32.dp).background(c,CircleShape).semantics{contentDescription=listOf("Coral","Âmbar","Menta","Azul","Lilás","Branco")[i]},contentAlignment=Alignment.Center){if(i==style.accent)Icon(Icons.Default.Check,null,tint=Color.Black)}
                    }}
                }
                choices("Fonte","uiFont",listOf("Sistema","Serifada","Mono","Cursiva"))
                TextButton({val edit=p.edit();p.all.keys.filter{it.startsWith("ui")}.forEach{edit.remove(it)};edit.apply();change++}){Text("Restaurar aparência")}
            }
        }}
    }}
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
        val notify=ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()&&!LibraryScan.channelBlocked(ctx)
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
