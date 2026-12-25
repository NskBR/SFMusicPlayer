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
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    fun start(ctx:Context,reset:Boolean=false,only:Song?=null){
        if(status.isNotEmpty())return
        val app=ctx.applicationContext
        val nm=app.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("scan","Atualização da biblioteca",NotificationManager.IMPORTANCE_LOW))
        status="Procurando músicas…"
        scope.launch{
            var last=0L
            var failed=0
            fun notifyScan(folder:String,count:Int,total:Int,finish:Boolean=false){
                val now=SystemClock.elapsedRealtime()
                if(!finish&&last!=0L&&now-last<400&&total==0)return
                last=now
                val line=if(finish)"$count músicas encontradas · $failed falhas" else if(total==0)folder else "$folder · $total encontradas · $count lidas"
                status=line
                val note=Notification.Builder(app,"scan").setSmallIcon(android.R.drawable.ic_menu_search)
                    .setContentTitle(if(finish)"Biblioteca atualizada" else "Buscando músicas")
                    .setContentText(line).setStyle(Notification.BigTextStyle().bigText(line)).setOnlyAlertOnce(true)
                    .setOngoing(!finish).setProgress(if(finish)0 else total,if(finish)0 else count,!finish&&total==0)
                if(finish)note.setTimeoutAfter(6000)
                if(app.prefs.getBoolean("scanNote",true))runCatching{nm.notify(378,note.build())}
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
                        dir.walkTopDown().onEnter{!it.isHidden&&!File(it,".nomedia").exists()}.forEach{
                            if(it.isFile&&it.extension.lowercase() in formats)paths.add(it.absolutePath)
                        }
                    }
                    val missing=paths.toMutableSet()
                    app.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,arrayOf("_data"),null,null,null)?.use{c->
                        while(c.moveToNext())missing.remove(c.getString(0))
                    }
                    missing.chunked(50).forEach{batch->
                        withContext(Dispatchers.Main){notifyScan(File(batch.first()).parentFile?.name.orEmpty(),0,0)}
                        val latch=CountDownLatch(batch.size)
                        MediaScannerConnection.scanFile(app,batch.toTypedArray(),null){_,_->latch.countDown()}
                        latch.await(8,TimeUnit.SECONDS)
                    }
                }
                val songs=withContext(Dispatchers.IO){only?.let{listOf(it)}?:app.readSongs().sortedBy{it.folder}}
                withContext(Dispatchers.IO){
                    val retriever=MediaMetadataRetriever()
                    try{
                        songs.forEachIndexed{i,s->
                            if(i==0||SystemClock.elapsedRealtime()-last>400)withContext(Dispatchers.Main){notifyScan(s.folder,i,songs.size)}
                            runCatching{
                                retriever.setDataSource(app,s.uri)
                                val edit=app.prefs.edit()
                                listOf(7,2,1,6,9,0,14,8).forEachIndexed{index,key->
                                    val tag=retriever.extractMetadata(key)?.trim()?.takeIf{it.isNotBlank()}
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
                generation++
                notifyScan("",songs.size,songs.size,true)
                if(!nm.areNotificationsEnabled()||!app.prefs.getBoolean("scanNote",true))Toast.makeText(app,status,Toast.LENGTH_SHORT).show()
            }catch(e:Exception){
                nm.cancel(378)
                Toast.makeText(app,"Não foi possível concluir a leitura",Toast.LENGTH_LONG).show()
            }finally{status=""}
        }
    }
}
