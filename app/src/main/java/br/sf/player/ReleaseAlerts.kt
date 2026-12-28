package br.sf.player

import android.app.*
import android.app.job.*
import android.content.*
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object ReleaseAlerts {
    const val OPEN="br.sf.musicplayer.OPEN_UPDATES"
    private const val CHANNEL="updates"
    private const val ID=4612
    private val lock=Mutex()
    val available=mutableStateOf<String?>(null)

    @Suppress("DEPRECATION")
    private fun installed(ctx:Context)=ctx.packageManager.getPackageInfo(ctx.packageName,0).versionCode

    fun schedule(ctx:Context){
        if(ctx.packageName.endsWith(".debug"))return
        val scheduler=ctx.getSystemService(JobScheduler::class.java)
        if(scheduler.getPendingJob(ID)==null){
            val job=JobInfo.Builder(ID,ComponentName(ctx,ReleaseJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(6*60*60*1000L).setPersisted(true).build()
            runCatching{scheduler.schedule(job)}
        }
    }

    fun display(ctx:Context){
        val prefs=ctx.prefs
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val code=prefs.getInt("availableCode",0)
        val name=prefs.getString("availableVersion",null)?.takeIf{code>installed(ctx)}
        available.value=name
        if(name==null||!prefs.getBoolean("releaseAlerts",true)){
            nm.cancel(ID)
            return
        }
        if(prefs.getInt("notifiedCode",0)>=code)return
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Atualizações do aplicativo",NotificationManager.IMPORTANCE_DEFAULT))
        if(!nm.areNotificationsEnabled()||nm.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)return
        if(Build.VERSION.SDK_INT>=33&&ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)return
        val intent=Intent(ctx,MainActivity::class.java).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val target=PendingIntent.getActivity(ctx,ID,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note=Notification.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.ic_status)
            .setContentTitle("SFMusicPlayer $name disponível")
            .setContentText("Toque para ver as novidades e atualizar.")
            .setContentIntent(target).setAutoCancel(true).setOnlyAlertOnce(true).build()
        runCatching{nm.notify(ID,note)}.onSuccess{prefs.edit().putInt("notifiedCode",code).apply()}
    }

    suspend fun check(ctx:Context,manual:Boolean=false):Release?=lock.withLock{
        if(ctx.packageName.endsWith(".debug")&&!manual)return@withLock null
        val prefs=ctx.prefs
        val now=System.currentTimeMillis()
        if(!manual&&now-prefs.getLong("releaseChecked",0) in 0L until 15*60*1000L)return@withLock null
        val release=withContext(Dispatchers.IO){latest()}
        prefs.edit().putLong("releaseChecked",now).putInt("availableCode",release.code)
            .putString("availableVersion",release.version).apply()
        if(manual)prefs.edit().putInt("notifiedCode",release.code).apply()
        display(ctx)
        release
    }
    fun seen(ctx:Context){
        ctx.getSystemService(NotificationManager::class.java).cancel(ID)
        ctx.prefs.edit().putInt("notifiedCode",ctx.prefs.getInt("availableCode",0)).apply()
    }
}

class ReleaseJob:JobService(){
    private var work:Job?=null
    override fun onStartJob(params:JobParameters):Boolean{
        work=CoroutineScope(Dispatchers.Main).launch{
            val result=runCatching{ReleaseAlerts.check(applicationContext)}
            if(isActive)jobFinished(params,result.isFailure)
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean{
        work?.cancel()
        return true
    }
}
