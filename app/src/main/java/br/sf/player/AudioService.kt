package br.sf.player

import android.content.*
import kotlinx.coroutines.*
import android.media.audiofx.*
import android.os.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*
import java.time.YearMonth

val Context.prefs get() = getSharedPreferences("music", Context.MODE_PRIVATE)
class AudioService: MediaSessionService(), SharedPreferences.OnSharedPreferenceChangeListener {
    lateinit var exo: ExoPlayer
    lateinit var session: MediaSession
    val handler = Handler(Looper.getMainLooper())
    var eq: Equalizer? = null
    var bass: BassBoost? = null
    var last = 0L
    var current = ""
    val mixer=Mixer()
    var counted = false
    val serviceScope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main+kotlinx.coroutines.SupervisorJob())
    var coverJob:kotlinx.coroutines.Job?=null
    fun publishCover(item:MediaItem?){
        coverJob?.cancel()
        if(item==null || item.mediaMetadata.artworkData!=null)return
        coverJob=serviceScope.launch{
            val data=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                val song=Song(item.mediaId,"","","","","",0)
                val bitmap=loadArt(song,false).bitmap?:return@withContext null
                java.io.ByteArrayOutputStream().use{
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,86,it)
                    it.toByteArray()
                }
            }?:return@launch
            val active=exo.currentMediaItem?:return@launch
            if(active.mediaId!=item.mediaId)return@launch
            val metadata=active.mediaMetadata.buildUpon().setArtworkData(data,MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
            exo.replaceMediaItem(exo.currentMediaItemIndex,active.buildUpon().setMediaMetadata(metadata).build())
        }
    }

    private var incoming:ExoPlayer?=null
    private var destination=-1
    private var sourceIndex=-1
    private var handingOff=false
    private var window=0L
    private val nextMixer=Mixer()
    private fun stopFade(){
        val b=incoming
        incoming=null
        handingOff=false
        destination=-1
        b?.release()
        exo.volume=1f
    }
    private fun fadeStep(){
        if(!prefs.getBoolean("fade",false)||!exo.playWhenReady||exo.repeatMode==Player.REPEAT_MODE_ONE){
            if(incoming!=null)stopFade()
            return
        }
        val active=incoming
        if(handingOff&&active!=null){
            if(exo.playbackState==Player.STATE_READY||exo.playerError!=null)stopFade()
            return
        }
        val left=exo.duration-exo.currentPosition
        val next=exo.nextMediaItemIndex
        if(!exo.isPlaying||next<0||exo.duration<2500){
            if(active!=null)stopFade()
            return
        }
        val item=exo.getMediaItemAt(next)
        val desired=minOf(prefs.getInt("fadeSec",4)*1000L,exo.duration/2)
        if(left>desired+1800||prefs.getBoolean("sameAlbum",false)&&item.mediaMetadata.albumTitle!=null&&item.mediaMetadata.albumTitle==exo.currentMediaItem?.mediaMetadata?.albumTitle){
            if(active!=null)stopFade()
            return
        }
        if(active==null){
            nextMixer.read(prefs)
            destination=next
            sourceIndex=exo.currentMediaItemIndex
            incoming=ExoPlayer.Builder(this,MixerFactory(this,nextMixer)).setAudioAttributes(AudioAttributes.DEFAULT,false).build().also{
                it.volume=0f;it.setMediaItem(item);it.prepare()
            }
            return
        }
        if(active.playerError!=null||next!=destination||sourceIndex!=exo.currentMediaItemIndex||active.currentMediaItem?.mediaId!=item.mediaId){
            stopFade();return
        }
        if(active.playbackState!=Player.STATE_READY)return
        val length=minOf(desired,active.duration/2)
        if(length<=0||left>length){
            if(active.playWhenReady)stopFade()
            return
        }
        if(!active.playWhenReady){
            if(left<300)return
            window=left
            active.play()
        }
        if(left<=180&&active.isPlaying){
            handingOff=true
            active.volume=1f
            exo.volume=0f
            exo.seekTo(destination,active.currentPosition)
            return
        }
        val x=(1f-left.toFloat()/window.coerceAtLeast(1)).coerceIn(0f,1f)
        if(prefs.getInt("curve",0)==0){
            active.volume=kotlin.math.sin(x*1.5707963f)
            exo.volume=kotlin.math.cos(x*1.5707963f).coerceAtLeast(0f)
        }else{active.volume=x;exo.volume=1-x}
    }
    private val fadeLoop=object:Runnable{
        override fun run(){
            runCatching{fadeStep()}.onFailure{stopFade()}
            handler.postDelayed(this,if(incoming!=null)32L else if(exo.isPlaying)350L else 1200L)
        }
    }
    private fun accrue() {
        val now = SystemClock.elapsedRealtime()
        if (last != 0L && current.isNotEmpty()) {
            val dt = now-last
            val month = "month"+YearMonth.now()
            val edit = prefs.edit()
            for (k in listOf("total",month,"ms$current"))
                edit.putLong(k,prefs.getLong(k,0)+dt)
            if (!counted && dt > 0) {
                edit.putInt("n$current",prefs.getInt("n$current",0)+1)
                edit.putInt("plays",prefs.getInt("plays",0)+1)
                edit.putLong("recent$current",System.currentTimeMillis())
                val key="plays"+YearMonth.now()
                edit.putInt(key,prefs.getInt(key,0)+1)
                counted=true
            }
            edit.apply()
        }
        last=if(exo.isPlaying) now else 0
    }
    private val tick=object:Runnable {
        override fun run(){
            accrue()
            handler.postDelayed(this,1000)
        }
    }
    override fun onCreate(){
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply{setSmallIcon(R.drawable.ic_status)})
        mixer.read(prefs)
        exo=ExoPlayer.Builder(this,MixerFactory(this,mixer)).setAudioAttributes(AudioAttributes.DEFAULT,true)
            .setWakeMode(C.WAKE_MODE_LOCAL).setHandleAudioBecomingNoisy(true).build()
        session=MediaSession.Builder(this,exo).setSessionActivity(android.app.PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)).build()
        prefs.registerOnSharedPreferenceChangeListener(this)
        exo.addListener(object:Player.Listener{
            override fun onIsPlayingChanged(isPlaying:Boolean){ accrue();if(!exo.playWhenReady&&incoming!=null)stopFade() }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){if(!playWhenReady&&incoming!=null)stopFade()}
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
                if(incoming!=null&&!handingOff&&reason==Player.DISCONTINUITY_REASON_SEEK)stopFade()
            }
            override fun onMediaItemTransition(item:MediaItem?, reason:Int){
                accrue()
                val b=incoming
                if(b!=null&&!handingOff){
                    if(reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO&&destination==exo.currentMediaItemIndex&&b.isPlaying&&b.currentMediaItem?.mediaId==item?.mediaId){
                        handingOff=true
                        exo.volume=0f;b.volume=1f
                        exo.seekTo(b.currentPosition)
                    }else stopFade()
                }
                current=item?.mediaId.orEmpty()
                counted=false
                publishCover(item)
            }
            override fun onAudioSessionIdChanged(audioSessionId:Int){ effects(audioSessionId) }
        })
        effects(exo.audioSessionId)
        handler.post(tick);handler.post(fadeLoop)
    }
    fun effects(id:Int){
        eq?.release();bass?.release()
        eq=null;bass=null
        if(id<=0)return
        eq=runCatching{Equalizer(0,id)}.getOrNull()
        bass=runCatching{BassBoost(0,id)}.getOrNull()
        val bands=runCatching{eq?.let{e->(0 until e.numberOfBands.toInt()).joinToString(","){(e.getCenterFreq(it.toShort())/1000).toString()}}}.getOrNull()
        prefs.edit().putString("bands",bands).putBoolean("boost",bass!=null).apply()
        adjust()
    }
    fun adjust(){
        mixer.read(prefs)
        runCatching{
            eq?.let{e->
                val range=e.bandLevelRange
                repeat(e.numberOfBands.toInt()){i->e.setBandLevel(i.toShort(),(prefs.getInt("fx$i",0)*100).coerceIn(range[0].toInt(),range[1].toInt()).toShort())}
                e.enabled=prefs.getBoolean("fxOn",false)
            }
        }.onFailure{prefs.edit().remove("bands").apply()}
        runCatching{
            bass?.let{
                val v=prefs.getInt("fxBass",0)
                if(it.strengthSupported)it.setStrength((v*10).toShort())
                it.enabled=v>0 && prefs.getBoolean("fxBassOn",false)
            }
        }.onFailure{prefs.edit().putBoolean("boost",false).apply()}
    }
    override fun onSharedPreferenceChanged(p:SharedPreferences?, key:String?){
        if(key?.startsWith("fx")==true){adjust();nextMixer.read(prefs)}
    }
    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo)=session
    override fun onDestroy(){
        accrue()
        serviceScope.cancel()
        handler.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        eq?.release();bass?.release()
        stopFade();session.release();exo.release()
        super.onDestroy()
    }
}
