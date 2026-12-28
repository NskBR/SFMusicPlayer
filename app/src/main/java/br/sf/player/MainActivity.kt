package br.sf.player

import android.content.*
import androidx.lifecycle.lifecycleScope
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

val coral=Color(0xffff6247)
val gray=Color(0xffbcbcbc)
val pages=listOf("Início","Faixas","Pastas","Artistas","Álbuns","Playlists","Gêneros")
fun clock(ms:Long)="%d:%02d".format(ms/60000,ms/1000%60)
fun hours(ms:Long)="%dh %02dmin %02ds".format(ms/3600000,ms/60000%60,ms/1000%60)

class MainActivity:ComponentActivity(){
    var controller by mutableStateOf<MediaController?>(null)
    var refresh by mutableIntStateOf(0)
    val permission=if(Build.VERSION.SDK_INT>=33)"android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
    val changes=object:ContentObserver(Handler(Looper.getMainLooper())){
        override fun onChange(selfChange:Boolean){refresh++}
    }
    val future by lazy{ MediaController.Builder(this,SessionToken(this,ComponentName(this,AudioService::class.java))).buildAsync() }
    private var updates by mutableStateOf(false)
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        if(intent.action==ReleaseAlerts.OPEN)updates=true
    }
    override fun onSaveInstanceState(outState:Bundle){
        outState.putBoolean("updates",updates)
        super.onSaveInstanceState(outState)
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        updates=state?.getBoolean("updates") ?: (intent.action==ReleaseAlerts.OPEN)
        ReleaseAlerts.schedule(this)
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),navigationBarStyle=SystemBarStyle.dark(android.graphics.Color.BLACK))
        future.addListener({runCatching{controller=future.get()}.onFailure{toast("Erro ao conectar ao player")}},ContextCompat.getMainExecutor(this))
        setContent{
            var style by remember{mutableStateOf(prefs.style())}
            DisposableEffect(Unit){
                val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,key->if(key?.startsWith("ui")==true)style=prefs.style()}
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
            }
            CompositionLocalProvider(LocalStyle provides style){
            MaterialTheme(typography=style.typography(),colorScheme=darkColorScheme(primary=style.color,onPrimary=Color.Black,background=Color.Black,surface=Color(0xff161616),onSurface=Color.White)){
                Surface(color=Color.Black,contentColor=Color.White,modifier=Modifier.fillMaxSize()){
                    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){refresh++}
                    val allowed=remember(refresh){checkSelfPermission(permission)==0}
                    val p=controller
                    val askAlerts=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ReleaseAlerts.display(this)}
                    LaunchedEffect(allowed,updates){
                        if(allowed&&!updates&&!packageName.endsWith(".debug")&&Build.VERSION.SDK_INT>=33&&
                            prefs.getBoolean("releaseAlerts",true)&&!prefs.getBoolean("askedAlerts",false)&&
                            checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0){
                            prefs.edit().putBoolean("askedAlerts",true).apply()
                            askAlerts.launch("android.permission.POST_NOTIFICATIONS")
                        }
                    }
                    if(updates){
                        BackHandler{updates=false}
                        Column(Modifier.fillMaxSize().safeDrawingPadding()){
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Action(Icons.Default.ArrowBack,"Voltar"){updates=false}
                                Text("Atualizações",fontSize=21.sp,fontWeight=FontWeight.Medium)
                            }
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp)){UpdatePage()}
                        }
                    }else if(!allowed)Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),Arrangement.Center){
                        Image(androidx.compose.ui.res.painterResource(R.drawable.icon),null,Modifier.size(76.dp))
                        Text("SFMusicPlayer",fontSize=30.sp,fontWeight=FontWeight.Bold)
                        Text("Permita o acesso às músicas deste aparelho para montar sua biblioteca offline.",Modifier.padding(vertical=20.dp))
                        Button(onClick={request.launch(permission)}){Text("Permitir acesso")}
                        TextButton(onClick={startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))}){Text("Abrir configurações")}
                        PermissionList()
                    }else if(p==null)LibrarySkeleton(startup=true)
                    else App(p)
                }
                }
            }
        }
    }
    private fun restorePaused(p:MediaController,library:Map<String,Song>){
        if(p.mediaItemCount!=0||p.playWhenReady)return
        val id=prefs.getString("resumeId",null) ?: return
        val saved=library[id] ?: return
        val ids=prefs.getString("resumeQueue",null)?.split(',').orEmpty()
        val index=prefs.getInt("resumeIndex",0)
        val queue=ids.mapNotNull(library::get)
        val valid=ids.getOrNull(index)==id
        val start=if(valid)ids.take(index).count{it in library} else 0
        val position=prefs.getLong("resumeMs",0).coerceIn(0,saved.ms.coerceAtLeast(0))
        p.pause()
        p.setMediaItems(if(valid)queue.map{it.item()} else listOf(saved.item()),start,position)
    }
    override fun onResume(){
        super.onResume()
        refresh++
        if(!updates){
            ReleaseAlerts.display(this)
            lifecycleScope.launch{runCatching{ReleaseAlerts.check(applicationContext)}}
        }
    }
    override fun onDestroy(){MediaController.releaseFuture(future);super.onDestroy()}
    fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable fun App(p:MediaController){
        val scope=rememberCoroutineScope()
        val pager=rememberPagerState(initialPage=1){pages.size}
        val drawer=rememberDrawerState(DrawerValue.Closed)
        var songs by remember{mutableStateOf(emptyList<Song>())}
        var message by remember{mutableStateOf("Lendo biblioteca…")}
        var playlists by remember{mutableStateOf(prefs.getStringSet("lists",emptySet()).orEmpty())}
        var multiple by remember{mutableStateOf(emptyList<String>())}
        var listVersion by remember{mutableIntStateOf(0)}
        val deleteLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){refresh++}
        var eqPage by remember{mutableStateOf(false)}
        var modal by remember{mutableStateOf("")}
        var resetSong by remember{mutableStateOf<Song?>(null)}
        var pendingReset by remember{mutableStateOf(false)}
        val notifyRequest=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
            LibraryScan.start(applicationContext,pendingReset,if(pendingReset)resetSong else null)
        }
        fun scan(reset:Boolean=false){
            if(LibraryScan.status.isNotEmpty())return
            pendingReset=reset
            if(Build.VERSION.SDK_INT>=33&&prefs.getBoolean("scanNote",true)&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)notifyRequest.launch("android.permission.POST_NOTIFICATIONS")
            else LibraryScan.start(applicationContext,reset,if(reset)resetSong else null)
        }
        var focus by remember{mutableStateOf(false)}
        var pull by remember{mutableFloatStateOf(0f)}
        val heightPx=with(LocalDensity.current){(LocalConfiguration.current.screenHeightDp-44).dp.toPx()}
        val rise by androidx.compose.animation.core.animateFloatAsState(if(focus)1f else pull/heightPx,animationSpec=androidx.compose.animation.core.tween(if(pull>0)35 else 190),label="Foco")
        var group by remember{mutableStateOf<Pair<String,List<Song>>?>(null)}
        var target by remember{mutableStateOf<Song?>(null)}
        var search by remember{mutableStateOf<String?>(null)}
        var playing by remember{mutableStateOf(false)}
        var sessionItem by remember(p){mutableStateOf<MediaItem?>(null)}
        var duration by remember(p){mutableLongStateOf(0)}
        val current=sessionItem?.mediaId.orEmpty()
        val byId=remember(songs){songs.associateBy{it.id}}
        val activeTrack=remember(byId,p){derivedStateOf{
            val item=sessionItem ?: return@derivedStateOf null
            val id=item.mediaId
            // The session remains authoritative while MediaStore is being rebuilt.
            byId[id] ?: item.mediaMetadata.let { meta ->
                if(id.toLongOrNull()==null) null else Song(id,meta.title?.toString().orEmpty(),
                    meta.artist?.toString().orEmpty(),meta.albumTitle?.toString().orEmpty(),"","",duration)
            }
        }}
        var position by remember{mutableLongStateOf(0)}
        var order by remember{mutableStateOf(emptyList<String>())}
        fun sync(){
            val item=p.currentMediaItem
            if(item!=null || p.mediaItemCount==0){
                sessionItem=item
                duration=p.duration.coerceAtLeast(0)
                position=p.currentPosition.coerceAtLeast(0)
            }
            playing=p.isPlaying
        }
        var revision by remember{mutableIntStateOf(0)}
        var favorites by remember{mutableStateOf(prefs.getStringSet("fav",emptySet()).orEmpty())}
        DisposableEffect(p){
            contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,true,changes)
            fun updateOrder(){order=List(p.mediaItemCount){p.getMediaItemAt(it).mediaId}}

            updateOrder()
            sync()
            val listener=object:Player.Listener{
                override fun onEvents(player:Player,events:Player.Events){sync()}
                override fun onTimelineChanged(timeline:Timeline,reason:Int){updateOrder()}
                override fun onPlayerError(error:PlaybackException){toast("Não foi possível abrir esta faixa. Verifique o arquivo.")}
            }
            p.addListener(listener)
            onDispose{contentResolver.unregisterContentObserver(changes);p.removeListener(listener)}
        }
        var loaded by remember(p){mutableStateOf(false)}
        LaunchedEffect(refresh,LibraryScan.generation){
            runCatching{withContext(Dispatchers.IO){readSongs()}}.onSuccess{
                if(!prefs.contains("knownMusicIds"))prefs.edit().putStringSet("knownMusicIds",it.map{song->song.id}.toSet()).apply()
                songs=it
                val fresh=it.associateBy{t->t.id}
                group=group?.let{g->g.first to g.second.mapNotNull{t->fresh[t.id]}}
                if(!loaded)restorePaused(p,fresh)
                else if(LibraryScan.generation>0&&p.currentMediaItem!=null){
                    val index=p.currentMediaItemIndex
                    fresh[p.currentMediaItem?.mediaId]?.let{t->if(index>=0)p.replaceMediaItem(index,t.item())}
                }
                message="Nenhuma música encontrada no aparelho."
            }.onFailure{if(it is CancellationException)throw it;message="Falha ao ler a biblioteca."}
            loaded=true
        }
        LaunchedEffect(p){
            while(true){
                sync()
                delay(200)
            }
        }
        LaunchedEffect(Unit){while(true){delay(1500);if(playing)revision++}}
        val song=activeTrack.value
        val nextId=order.getOrNull(p.nextMediaItemIndex)
        val previousId=order.getOrNull(p.previousMediaItemIndex)
        LaunchedEffect(current,nextId,previousId,byId,LibraryScan.generation){
            if(song!=null)withContext(Dispatchers.IO){
                for(id in listOfNotNull(current,nextId,previousId).distinct()){
                    ensureActive()
                    byId[id]?.let{loadArt(it,true)}
                }
            }
        }
        val art=artwork(song,false)

        fun randomPlay(list:List<Song>){
            if(list.isEmpty())return
            p.shuffleModeEnabled=true
            p.setMediaItems(list.map{it.item()},list.indices.random(),0)
            p.prepare();p.play()
        }
        fun toPage(i:Int){eqPage=false;group=null;search=null;scope.launch{pager.scrollToPage(i)}}
        fun closeFocus(){focus=false;toPage(1)}
        fun play(s:Song,list:List<Song>){
            p.setMediaItems(list.map{it.item()},list.indexOf(s).coerceAtLeast(0),0)
            p.prepare();p.play()
        }
        fun toggle(){if(p.isPlaying)p.pause() else {if(p.playbackState==Player.STATE_ENDED)p.seekTo(0);p.prepare();p.play()}}
        fun fav(s:Song){favorites=if(s.id in favorites)favorites-s.id else favorites+s.id;prefs.edit().putStringSet("fav",favorites).apply()}
        fun opts(s:Song){target=s;multiple=emptyList();modal="options"}
        fun choose(s:Song,list:List<Song>){
            when(prefs.getInt("uiAction",0)){
                1->{p.addMediaItem(s.item());p.prepare();toast("Adicionada à fila")}
                2->opts(s)
                else->play(s,list)
            }
        }
        BackHandler(eqPage||focus||group!=null||search!=null||pager.currentPage!=0||drawer.isOpen){
            when{
                drawer.isOpen->scope.launch{drawer.close()}
                focus->closeFocus()
                eqPage->eqPage=false
                group!=null->group=null
                search!=null->search=null
                else->toPage(0)
            }
        }
        ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=!focus,drawerContent={
            ModalDrawerSheet(Modifier.fillMaxWidth(.69f),drawerContainerColor=Color(0xff161616)){
                val top=remember(songs,revision){songs.filter{prefs.getInt("n"+it.id,0)>0}.sortedByDescending{prefs.getInt("n"+it.id,0)}.take(12)}
                LazyColumn{
                    item{
                        Row(Modifier.padding(horizontal=18.dp,vertical=28.dp),verticalAlignment=Alignment.CenterVertically){Image(androidx.compose.ui.res.painterResource(R.drawable.icon),null,Modifier.size(42.dp));Text("SFMusicPlayer",Modifier.padding(start=8.dp),fontSize=19.sp,fontWeight=FontWeight.Bold)}
                        Text("NAVEGAÇÃO",Modifier.padding(start=24.dp,bottom=8.dp),color=orange,fontSize=14.sp)
                    }
                    itemsIndexed(listOf("Biblioteca","Playlists","Equalizador","Descobrir","Estatísticas","Configurações","Atualizar biblioteca")){i,label->
                        val active=i==if(eqPage)2 else if(pager.currentPage==5)1 else 0
                        Row(Modifier.fillMaxWidth().padding(end=10.dp).background(if(active)Color(0xff272727) else Color.Transparent,RoundedCornerShape(topEnd=30.dp,bottomEnd=30.dp)).clickable{
                            scope.launch{drawer.close()}
                            when(i){
                                0->toPage(1);1->toPage(5);2->{eqPage=true;group=null;search=null}
                                3->{eqPage=false;search=null;group="Descobrir" to songs.shuffled().take(20)}
                                4->modal="stats";5->modal="settings";else->scan()
                            }
                        },verticalAlignment=Alignment.CenterVertically){
                            Spacer(Modifier.width(3.dp).height(51.dp).background(if(active)orange else Color.Transparent))
                            Text(label,Modifier.padding(start=22.dp),color=if(active)Color.White else gray,fontSize=17.sp)
                        }
                    }
                    item{Text("MAIS REPRODUZIDAS",Modifier.padding(16.dp),color=orange,fontSize=13.sp)}
                    items(top){s->Row(Modifier.fillMaxWidth().clickable{play(s,top);scope.launch{drawer.close()}}.padding(5.dp)){
                        Cover(s,Modifier.size(43.dp));Description(s,Modifier.weight(1f))
                    }}
                }
            }
        }){
            Ambient(art,!eqPage&&pager.currentPage==0)
            CompositionLocalProvider(LocalTrack provides current){
            Box(Modifier.fillMaxSize().safeDrawingPadding()){
                Column(Modifier.fillMaxSize()){
                    Row(Modifier.fillMaxWidth().heightIn(min=54.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
                        if(group!=null||search!=null)Action(Icons.Default.ArrowBack,"Voltar"){if(group!=null)group=null else search=null}
                        else Action(Icons.Default.Menu,"Menu"){scope.launch{drawer.open()}}
                        if(search!=null&&group==null)TextField(search!!,{search=it},Modifier.weight(1f),singleLine=true,placeholder={Text("Buscar música, artista, álbum")})
                        else Text(if(eqPage)"Equalizador" else group?.first?:"Biblioteca",Modifier.weight(1f),fontSize=24.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(search==null)ReleaseAlerts.available.value?.let{v->
                            TextButton({updates=true},contentPadding=PaddingValues(horizontal=7.dp)){
                                Icon(Icons.Default.SystemUpdate,"Atualização disponível",Modifier.size(18.dp))
                                Text(" v"+v,fontSize=13.sp,fontWeight=FontWeight.Bold)
                            }
                        }
                        Action(if(search==null)Icons.Default.Search else Icons.Default.Close,"Buscar"){eqPage=false;group=null;search=if(search==null)"" else null}
                        if(search==null)Action(Icons.Default.MoreVert,"Opções da biblioteca"){modal="library"}
                    }
                    if(!eqPage&&group==null&&search==null){
                        ScrollableTabRow(pager.currentPage,indicator={positions->if(pager.currentPage<positions.size)Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomStart){Spacer(Modifier.offset(x=positions[pager.currentPage].left).width(positions[pager.currentPage].width).height(2.dp).background(LocalStyle.current.color))}},containerColor=Color.Transparent,contentColor=Color.White,edgePadding=0.dp,divider={}){
                            pages.forEachIndexed{i,t->Tab(pager.currentPage==i,{toPage(i)},selectedContentColor=LocalStyle.current.color,unselectedContentColor=Color(0xff898989),text={Text(t.uppercase(),fontSize=14.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp,fontStyle=if(i<2)androidx.compose.ui.text.font.FontStyle.Italic else null)})}
                        }
                    }
                    if(eqPage)Box(Modifier.weight(1f)){EqualizerPanel()}
                    else PullToRefreshBox(isRefreshing=LibraryScan.status.isNotEmpty(),onRefresh={scan()},modifier=Modifier.weight(1f).fillMaxWidth()){
                        if(!loaded)LibrarySkeleton() else if(songs.isEmpty())Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){Text(message,Modifier.padding(24.dp))}
                        else if(group!=null||search!=null){
                            val list=group?.second?:songs.filter{(it.title+" "+it.artist+" "+it.album).simple().contains(search.orEmpty().simple())}
                            Tracks(list,::choose,::opts)
                        }else HorizontalPager(pager,Modifier.fillMaxSize(),key={it}){i->
                            when(i){
                                0->Home(songs,revision,::play,::randomPlay,{title,items->group=title to items})
                                1->Tracks(if(LocalStyle.current.short)songs.filter{it.ms>=30000} else songs,::choose,::opts,::randomPlay)
                                5->PlaylistPage(playlists,favorites,songs,listVersion,{names->playlists=names;listVersion++;prefs.edit().putStringSet("lists",names).apply()},::play,::randomPlay,::opts)
                                else->{
                                    val groups=remember(songs,i,favorites,playlists,listVersion){
                                        songs.groupBy{when(i){4->it.album;3->it.artist;2->it.folder;else->it.genre}}.toSortedMap()
                                    }
                                    Groups(groups,i==4){title,items->group=title to items}
                                }
                            }
                        }
                    }
                    Dock(if(eqPage)2 else if(search!=null)3 else 0){i->when(i){
                        0->toPage(1)
                        1->modal="queue"
                        2->{eqPage=true;group=null;search=null}
                        3->{eqPage=false;group=null;search=""}
                        else->if(song!=null)focus=true else toast("Escolha uma faixa primeiro")
                    }}
                    activeTrack.value?.let { track ->
                        key(track.id){
                            val cover=artwork(track,false)
                            val tone=albumTone(cover)
                            val other=albumTone(cover,true)
                            if(LocalStyle.current.seekBar)MiniSeek(track,position,p)
                            Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(tone,other))).clickable{focus=true}.draggable(rememberDraggableState{pull=(pull-it).coerceIn(0f,heightPx)},Orientation.Vertical,onDragStopped={velocity->
                                if(pull>heightPx*.085f||velocity< -950f)focus=true
                                pull=0f
                            }).pointerInput(p){
                                var horizontal=0f
                                detectHorizontalDragGestures(onDragStart={horizontal=0f},onDragEnd={
                                    if(horizontal< -120)p.seekToNextMediaItem() else if(horizontal>120)p.seekToPreviousMediaItem()
                                }){_,delta->horizontal+=delta}
                            }.padding(6.dp),verticalAlignment=Alignment.CenterVertically){
                                if(LocalStyle.current.miniCover)Cover(track,Modifier.size(44.dp),cover)
                                Column(Modifier.weight(1f).padding(horizontal=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                    Text(track.title,fontFamily=songFont,maxLines=1,fontWeight=FontWeight.Bold,fontSize=14.sp,overflow=TextOverflow.Ellipsis)
                                    if(LocalStyle.current.miniArtist)Text(track.artist,fontFamily=songFont,maxLines=1,color=gray,fontSize=13.sp,overflow=TextOverflow.Ellipsis)
                                }
                                Action(if(playing)Icons.Default.Pause else Icons.Default.PlayArrow,"Reproduzir ou pausar",::toggle)
                            }
                        }
                    }
                }
                LaunchedEffect(song,order){if(order.isEmpty()&&p.mediaItemCount==0)focus=false}; if(focus||rise>0f)Box(Modifier.fillMaxSize().graphicsLayer{translationY=(1f-rise)*size.height}){
                    val activeSong=activeTrack.value ?: return@Box
                    Focus(activeSong,position,playing,p,activeSong.id in favorites,::toggle,::closeFocus,{fav(activeSong)},{opts(activeSong)},{if(it=="eq"){focus=false;eqPage=true;search=null;group=null}else modal=it})}
            }
        }
        }
        if(modal=="settings")PreferencesPage({modal=""},{modal="";scan()},{resetSong=null;modal="reset"})
        else if(modal=="library")LibraryMenu({modal=it},{modal="";scan()})
        else if(modal=="multi")PickSongs(songs,emptySet(),{modal=""}){ids->multiple=ids;target=byId[ids.first()];modal="lists"}
        else if(modal=="options")target?.let{s->
            androidx.compose.ui.window.Popup(alignment=Alignment.CenterEnd,onDismissRequest={modal=""},properties=androidx.compose.ui.window.PopupProperties(focusable=true)){
                Column(Modifier.width(219.dp).heightIn(max=530.dp).background(Color(0xff292929),RoundedCornerShape(9.dp)).verticalScroll(rememberScrollState())){
                    listOf("Reproduzir","Reproduzir a seguir","Enfileirar",if(s.id in favorites)"Remover dos favoritos" else "Adicionar aos favoritos","Álbum","Artista","Adicionar à playlist","Editar música","Excluir","Compartilhar","Resetar metadados").forEachIndexed{i,t->
                        Text(t,Modifier.fillMaxWidth().clickable{
                            modal=""
                            when(i){
                                0->play(s,group?.second?.takeIf{s in it}?:songs)
                                1->if(p.mediaItemCount==0)play(s,listOf(s)) else p.addMediaItem(p.currentMediaItemIndex+1,s.item())
                                2->{p.addMediaItem(s.item());p.prepare()}
                                3->fav(s)
                                4,5->{focus=false;eqPage=false;group=if(i==4)s.album to songs.filter{it.album==s.album} else s.artist to songs.filter{it.artist==s.artist}}
                                6->modal="lists"
                                7->modal="edit"
                                8->if(Build.VERSION.SDK_INT>=30)runCatching{
                                    val req=MediaStore.createDeleteRequest(contentResolver,listOf(s.uri))
                                    deleteLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build())
                                }.onFailure{toast("Use o gerenciador de arquivos para excluir.")} else toast("Use o gerenciador de arquivos para excluir.")
                                10->{resetSong=s;modal="reset"}
                                9->startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="audio/*";putExtra(Intent.EXTRA_STREAM,s.uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)},"Compartilhar"))
                            }
                        }.padding(horizontal=16.dp,vertical=13.dp),color=Color.White,fontSize=16.sp)
                    }
                }
            }
        } else if(modal=="edit")target?.let{s->Editor(s,{modal=""}){updated->
                    for(i in 0 until p.mediaItemCount)if(p.getMediaItemAt(i).mediaId==s.id)p.replaceMediaItem(i,updated.item().buildUpon().setMediaMetadata(updated.item().mediaMetadata.buildUpon().setArtworkData(p.getMediaItemAt(i).mediaMetadata.artworkData,MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()).build())
                    group=null;refresh++;modal=""
                }} else if(modal=="reset")AlertDialog(onDismissRequest={modal=""},title={Text("Resetar metadados?")},text={Text("Remover edições locais de "+(resetSong?.title?:"todas as faixas")+" e reler os arquivos? O histórico e os favoritos serão preservados.")},confirmButton={TextButton({modal="";scan(true)}){Text("Resetar")}},dismissButton={TextButton({modal=""}){Text("Cancelar")}}) else if(modal.isNotEmpty())ModalBottomSheet(sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),onDismissRequest={modal=""},containerColor=Color(0xff171717)){
            when(modal){

                "stats"->{
                    Heading("Estatísticas")
                    listOf("Faixas" to songs.size.toString(),"Ouvido neste mês" to hours(prefs.getLong("month"+YearMonth.now(),0)),"Desde sempre" to hours(prefs.getLong("total",0)),"Reproduções" to prefs.getInt("plays",0).toString()).forEach{(label,value)->
                        Row(Modifier.fillMaxWidth().padding(16.dp)){Text(label,Modifier.weight(1f));Text(value)}
                    }
                }

                "queue"->{
                    if(order.isNotEmpty())Option(Icons.Default.PlaylistAdd,"Salvar fila como playlist"){
                        multiple=order;target=order.firstNotNullOfOrNull{byId[it]};modal=if(target==null)"" else "lists"
                    }
                    Queue(p,order,byId){modal=""}
                }
                "lists"->target?.let{s->
                    var name by remember{mutableStateOf("")}
                    fun add(n:String){
                        val key="list:$n"
                        playlists=playlists+n
                        val ids=prefs.getString(key,"").orEmpty().split(",").filter{it.isNotBlank()}+multiple.ifEmpty{listOf(s.id)}
                        prefs.edit().putStringSet("lists",playlists).putString(key,ids.distinct().joinToString(",")).apply()
                        listVersion++;multiple=emptyList();modal="";toast("Playlist atualizada")
                    }
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).imePadding()){
                        OutlinedTextField(name,{name=it},label={Text("Nome da playlist")},singleLine=true)
                        Button({add(name.trim())},enabled=name.isNotBlank()&&name.trim()!="Favoritas"){Text("Adicionar")}
                        playlists.forEach{n->Option(Icons.Default.PlaylistAdd,n){add(n)}}
                    }
                }

            }
        }
    }
}
