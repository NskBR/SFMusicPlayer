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

import java.io.File
import java.net.URL
import java.security.MessageDigest
import android.content.pm.PackageManager

private const val releases="https://github.com/NskBR/SFMusicPlayer/releases/"
data class Release(val code:Int,val version:String,val hash:String,val notes:String,val size:Long)
private fun request(path:String)=URL(releases+path).openConnection().apply{
    connectTimeout=15000;readTimeout=30000;useCaches=false
    setRequestProperty("Cache-Control","no-cache")
}
internal fun latest():Release{
    val json=org.json.JSONObject(request("latest/download/latest.json").getInputStream().bufferedReader().use{it.readText()})
    val v=json.getString("versionName")
    require(v.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")))
    return Release(json.getInt("versionCode"),v,json.getString("sha256"),json.optString("notes"),json.optLong("sizeBytes",0L))
}
private data class Transfer(val received:Long,val total:Long,val rate:Long)
private fun amount(bytes:Long):String{
    val locale=java.util.Locale.forLanguageTag("pt-BR")
    return when{
        bytes>=1000000->String.format(locale,"%.2f MB",bytes/1000000.0)
        bytes>=1000->String.format(locale,"%.1f kB",bytes/1000.0)
        else->"$bytes B"
    }
}
@Suppress("DEPRECATION")
private suspend fun download(ctx:Context,r:Release,progress:suspend (Transfer)->Unit):File{
    val dir=File(ctx.cacheDir,"updates").apply{mkdirs()}
    val temp=File.createTempFile("update",".part",dir)
    try{
        val hash=MessageDigest.getInstance("SHA-256")
        val connection=request("download/v"+r.version+"/SFMusicPlayer.apk")
        connection.getInputStream().use{input->
            val total=connection.contentLengthLong.takeIf{it>0}?:r.size
            var stamp=SystemClock.elapsedRealtime()
            var previous=0
            var rate=0L
            progress(Transfer(0,total,0))
            temp.outputStream().use{out->
                val buf=ByteArray(65536)
                var size=0
                while(true){
                    val n=input.read(buf)
                    if(n<0)break
                    size+=n;require(size<200000000)
                    out.write(buf,0,n);hash.update(buf,0,n)
                    currentCoroutineContext().ensureActive()
                    val now=SystemClock.elapsedRealtime()
                    val elapsed=now-stamp
                    if(elapsed>=300L||size.toLong()==total){
                        val measured=(size-previous)*1000L/elapsed.coerceAtLeast(1)
                        if(elapsed>=100||rate==0L)rate=if(rate==0L)measured else (rate+measured)/2
                        progress(Transfer(size.toLong(),total,rate))
                        previous=size;stamp=now
                    }
                }
            }
        }
        if(r.size>0)require(temp.length()==r.size)
        require(hash.digest().joinToString(""){"%02x".format(it)}.equals(r.hash,true))
        val pm=ctx.packageManager
        val own=pm.getPackageInfo(ctx.packageName,PackageManager.GET_SIGNATURES)
        val file=File(dir,"SFMusicPlayer-"+r.code+".apk")
        if(file.exists())file.delete()
        require(temp.renameTo(file))
        val apk=pm.getPackageArchiveInfo(file.path,PackageManager.GET_SIGNATURES)?:error("APK inválido")
        require(apk.packageName==own.packageName&&apk.versionCode==r.code&&apk.versionCode>own.versionCode&&apk.versionName==r.version)
        require(!own.signatures.isNullOrEmpty()&&own.signatures.contentEquals(apk.signatures))
        return file
    }finally{temp.delete()}
}
@Suppress("DEPRECATION")
@Composable fun UpdatePage(){
    val ctx=LocalContext.current
    val info=remember{ctx.packageManager.getPackageInfo(ctx.packageName,0)}
    val scope=rememberCoroutineScope()
    var release by remember{mutableStateOf<Release?>(null)}
    var apk by remember{mutableStateOf<File?>(null)}
    var status by remember{mutableStateOf("")}
    var transfer by remember{mutableStateOf<Transfer?>(null)}
    var busy by remember{mutableStateOf(false)}
    fun install(){
        val file=apk?:return
        runCatching{
            val uri=androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName+".updates",file)
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure{status="Não foi possível abrir o instalador."}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        if(ctx.packageManager.canRequestPackageInstalls())install() else status="Permita a instalação para continuar."
    }
    fun check(){
        busy=true;status="Consultando o GitHub…"
        scope.launch{
            runCatching{ReleaseAlerts.check(ctx.applicationContext,manual=true)!!}.onSuccess{
                release=it.takeIf{v->v.code>info.versionCode}
                status=if(release==null)"Você está na versão mais recente." else ""
            }.onFailure{status="Não foi possível consultar a versão. Tente novamente."}
            busy=false
        }
    }
    LaunchedEffect(Unit){ReleaseAlerts.seen(ctx);check()}
    val available=release
    val color=LocalStyle.current.color
    if(available!=null){
        Text("Nova versão disponível",fontSize=16.sp,fontWeight=FontWeight.Medium)
        Text("v"+available.version,color=color,fontSize=42.sp,lineHeight=52.sp,fontWeight=FontWeight.Bold)
        Text("Versão instalada · "+info.versionName,color=gray,fontSize=14.sp)
        if(available.size>0)Text("Tamanho do APK · "+amount(available.size),color=gray,fontSize=14.sp)
    }else Text("SFMusicPlayer "+info.versionName,fontSize=22.sp,fontWeight=FontWeight.Bold)
    if(status.isNotBlank())Text(status,Modifier.padding(top=16.dp,bottom=8.dp))
    val stats=transfer
    if(busy&&stats==null)Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
        Skeleton(Modifier.size(136.dp,36.dp))
        Skeleton(Modifier.fillMaxWidth().height(12.dp))
        Skeleton(Modifier.fillMaxWidth(.65f).height(12.dp))
    }
    if(stats!=null){
        val fraction=if(stats.total>0)(stats.received.toFloat()/stats.total).coerceIn(0f,1f) else 0f
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),Arrangement.SpaceBetween){
            Text(if(stats.total>0)"${(fraction*100).toInt()}%" else amount(stats.received),fontSize=22.sp,fontWeight=FontWeight.Bold)
            if(stats.rate>0)Text(amount(stats.rate)+"/s",color=color,fontWeight=FontWeight.SemiBold)
        }
        if(stats.total>0){
            LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(7.dp))
            Text(amount(stats.received)+" de "+amount(stats.total),Modifier.padding(top=8.dp),color=gray)
        }else if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if(available!=null){
        HorizontalDivider(Modifier.padding(vertical=20.dp))
        Text("O que mudou",fontWeight=FontWeight.Bold)
        Text(available.notes,Modifier.padding(vertical=12.dp))
    }
    if(!busy)release?.let{r->
        Button({
            if(apk!=null)install() else {
                busy=true;transfer=null;status="Baixando atualização…"
                scope.launch{
                    runCatching{withContext(Dispatchers.IO){
                        download(ctx,r){sample->withContext(Dispatchers.Main){transfer=sample}}
                    }}.onSuccess{
                        apk=it;status="Arquivo verificado"
                        if(ctx.packageManager.canRequestPackageInstalls())install()
                        else permission.launch(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:"+ctx.packageName)))
                    }.onFailure{status="Falha no download ou na validação do APK."}
                    busy=false
                }
            }
        },modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text(if(apk==null)"Baixar e atualizar" else "Instalar")}
    }?:TextButton({check()}){Text("Verificar novamente")}
    Text("Fonte: github.com/NskBR/SFMusicPlayer",fontSize=12.sp,color=gray)
}
