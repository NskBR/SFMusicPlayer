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
data class Release(val code:Int,val version:String,val hash:String,val notes:String)
private fun request(path:String)=URL(releases+path).openConnection().apply{
    connectTimeout=15000;readTimeout=30000;useCaches=false
    setRequestProperty("Cache-Control","no-cache")
}.getInputStream()
private fun latest():Release{
    val json=org.json.JSONObject(request("latest/download/latest.json").bufferedReader().use{it.readText()})
    val v=json.getString("versionName")
    require(v.matches(Regex("[0-9]+[.][0-9]+[.][0-9]+")))
    return Release(json.getInt("versionCode"),v,json.getString("sha256"),json.optString("notes"))
}
@Suppress("DEPRECATION")
private fun download(ctx:Context,r:Release,progress:(Int)->Unit):File{
    val dir=File(ctx.cacheDir,"updates").apply{mkdirs()}
    val temp=File.createTempFile("update",".part",dir)
    try{
        val hash=MessageDigest.getInstance("SHA-256")
        request("download/v"+r.version+"/SFMusicPlayer.apk").use{input->
            temp.outputStream().use{out->
                val buf=ByteArray(65536)
                var size=0
                while(true){
                    val n=input.read(buf)
                    if(n<0)break
                    size+=n;require(size<200000000)
                    out.write(buf,0,n);hash.update(buf,0,n)
                    if(size/262144!=(size-n)/262144)progress(size)
                }
            }
        }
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
            runCatching{withContext(Dispatchers.IO){latest()}}.onSuccess{
                release=it.takeIf{v->v.code>info.versionCode}
                status=if(release==null)"Você está na versão mais recente." else "Versão "+it.version+" disponível"
            }.onFailure{status="Não foi possível consultar a versão. Tente novamente."}
            busy=false
        }
    }
    LaunchedEffect(Unit){check()}
    Text("SFMusicPlayer "+info.versionName,fontSize=22.sp,fontWeight=FontWeight.Bold)
    Text(status,Modifier.padding(vertical=12.dp))
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    else release?.let{r->
        Text(r.notes)
        Button({
            if(apk!=null)install() else {
                busy=true;status="Baixando…"
                scope.launch{
                    runCatching{withContext(Dispatchers.IO){
                        download(ctx,r){n->scope.launch{status="Baixando · "+(n/1048576)+" MB"}}
                    }}.onSuccess{
                        apk=it;status="Arquivo verificado"
                        if(ctx.packageManager.canRequestPackageInstalls())install()
                        else permission.launch(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:"+ctx.packageName)))
                    }.onFailure{status="Falha no download ou na validação do APK."}
                    busy=false
                }
            }
        }){Text(if(apk==null)"Baixar e atualizar" else "Instalar")}
    }?:TextButton({check()}){Text("Verificar novamente")}
    Text("Fonte: github.com/NskBR/SFMusicPlayer",fontSize=12.sp,color=gray)
}

