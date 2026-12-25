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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object LibraryScan {
    var status by mutableStateOf("")
    var generation by mutableIntStateOf(0)
    private var completion:Job?=null
    const val CHANNEL="scan"
    const val ID=378
    fun channelBlocked(ctx:Context)=ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    fun start(ctx:Context,reset:Boolean=false,only:Song?=null){
        if(status.isNotEmpty())return
        val app=ctx.applicationContext
        val nm=app.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Escaneamento de músicas",NotificationManager.IMPORTANCE_DEFAULT).apply{
            description="Pasta, progresso e resultado das buscas por músicas"
            setSound(null,null);enableVibration(false);setShowBadge(false)
        })
        completion?.cancel()
        val enabled=app.prefs.getBoolean("scanNote",true)&&nm.areNotificationsEnabled()&&!channelBlocked(app)
        val openApp=android.app.PendingIntent.getActivity(app,ID,Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val started=SystemClock.elapsedRealtime()
        status="Procurando músicas…"
        scope.launch{
            var last=0L
            var failed=0
            var added=0
            val previous=app.prefs.getStringSet("knownMusicIds",null)
            fun summary()=when(added){
                0->"Nenhuma música nova"
                1->"1 música nova encontrada"
                else->"$added músicas novas encontradas"
            }
            fun notifyScan(folder:String,count:Int,total:Int,finish:Boolean=false){
                last=SystemClock.elapsedRealtime()
                val line=when{
                    finish&&only!=null->if(failed==0)"Metadados atualizados" else "Falha ao reler os metadados"
                    finish->summary()+if(failed==0)"" else " · $failed falha(s) de leitura"
                    total==0->folder
                    else->"$folder · "+summary()
                }
                status=line
                if(!enabled)return
                val details=if(total>0&&!finish)"Pasta: $folder\n${summary()}" else line
                fun post(done:Boolean){
                    val note=Notification.Builder(app,CHANNEL)
                        .setSmallIcon(R.drawable.ic_status).setContentIntent(openApp)
                        .setCategory(Notification.CATEGORY_PROGRESS)
                        .setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setContentTitle(if(done)"Biblioteca atualizada" else if(finish)"Escaneamento de músicas concluído" else "Escaneando músicas…")
                        .setContentText(line).setStyle(Notification.BigTextStyle().bigText(details))
                        .setOnlyAlertOnce(true).setOngoing(!finish).setAutoCancel(finish)
                        .setShowWhen(false).setColor(0xffff6935.toInt())
                    if(!finish)note.setProgress(total,count,total==0)
                    if(finish)note.setTimeoutAfter(7500) else note.setTimeoutAfter(90000)
                    runCatching{nm.notify(ID,note.build())}
                }
                if(!finish)post(false)
                else{
                    val remaining=3000L-(SystemClock.elapsedRealtime()-started)
                    if(remaining>0){
                        completion=scope.launch{
                            val initial=minOf(1250L,remaining)
                            delay(initial)
                            if(remaining>initial){post(false);delay(remaining-initial)}
                            post(true)
                        }
                    }else post(true)
                }
            }
            try{
                notifyScan("Consultando o armazenamento",0,0)
                if(only==null)withContext(Dispatchers.IO){
                    val paths=linkedSetOf<String>()
                    val formats=setOf("mp3","flac","aac","ogg","wav","m4a","opus","wma","aiff","alac","amr","oga")
                    val root=Environment.getExternalStorageDirectory()
                    for(name in listOf("Music","Download","Podcasts","Audiobooks")){
                        val dir=File(root,name)
                        if(!dir.isDirectory)continue
                        if(SystemClock.elapsedRealtime()-last>=450)withContext(Dispatchers.Main){notifyScan("Pasta: $name",0,0)}
                        dir.walkTopDown().onEnter{!it.isHidden&&!File(it,".nomedia").exists()}.forEach{
                            if(it.isFile&&it.extension.lowercase() in formats)paths.add(it.absolutePath)
                        }
                    }
                    val missing=paths.toMutableSet()
                    app.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,arrayOf("_data"),null,null,null)?.use{c->
                        while(c.moveToNext())missing.remove(c.getString(0))
                    }
                    missing.chunked(50).forEach{batch->
                        if(SystemClock.elapsedRealtime()-last>=450)withContext(Dispatchers.Main){notifyScan(File(batch.first()).parentFile?.name.orEmpty(),0,0)}
                        val latch=CountDownLatch(batch.size)
                        MediaScannerConnection.scanFile(app,batch.toTypedArray(),null){_,_->latch.countDown()}
                        latch.await(8,TimeUnit.SECONDS)
                    }
                }
                val songs=withContext(Dispatchers.IO){only?.let{listOf(it)}?:app.readSongs().sortedBy{it.folder}}
                val found=songs.map{it.id}.toSet()
                added=if(previous!=null&&only==null)(found-previous).size else 0
                withContext(Dispatchers.IO){
                    val retriever=MediaMetadataRetriever()
                    try{
                        songs.forEachIndexed{i,s->
                            if(i==0||SystemClock.elapsedRealtime()-last>400)withContext(Dispatchers.Main){notifyScan(s.folder,i,songs.size)}
                            runCatching{
                                retriever.setDataSource(app,s.uri)
                                val direct=app.directTags(s.id,s.path)
                                val edit=app.prefs.edit()
                                listOf(7,2,1,6,9,0,14,8).forEachIndexed{index,key->
                                    val tag=direct[index+1]?:retriever.extractMetadata(key).cleanTag()
                                    val k="raw"+s.id+"."+(index+1)
                                    if(tag==null)edit.remove(k) else edit.putString(k,tag)
                                    if(reset&&index<6)edit.remove("tag"+s.id+"."+(index+1))
                                }
                                edit.apply()
                            }.onFailure{failed++}
                        }
                    }finally{retriever.release()}
                    clearArtwork()
                }
                if(only==null)app.prefs.edit().putStringSet("knownMusicIds",found).apply()
                generation++
                notifyScan("",songs.size,songs.size,true)
                if(!enabled)Toast.makeText(app,status,Toast.LENGTH_SHORT).show()
            }catch(e:Exception){
                nm.cancel(ID)
                Toast.makeText(app,"Não foi possível concluir a leitura",Toast.LENGTH_LONG).show()
            }finally{status=""}
        }
    }
}
