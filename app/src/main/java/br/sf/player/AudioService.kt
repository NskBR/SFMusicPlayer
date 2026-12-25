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
    var mixer=Mixer()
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
    private var manual=false
    private var pendingList:List<MediaItem>?=null
    private var requestedAt=0L
    private lateinit var playbackListener:Player.Listener
    private var window=0L
    private var nextMixer=Mixer()
    private fun stopFade(){
        val b=incoming
        incoming=null
        manual=false
        pendingList=null
        destination=-1
        b?.release()
        exo.volume=1f
    }
    private fun secondPlayer():ExoPlayer{
        nextMixer.read(prefs)
        val player=ExoPlayer.Builder(this,MixerFactory(this,nextMixer))
            .setAudioAttributes(AudioAttributes.DEFAULT,false).setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL).build()
        if(exo.audioSessionId>0)player.audioSessionId=exo.audioSessionId
        player.volume=0f
        return player
    }
    private fun requestMix(index:Int,newList:List<MediaItem>?=null):Boolean{
        if(!prefs.getBoolean("fade",false)||!exo.isPlaying||index<0)return false
        val item=if(newList!=null)newList.getOrNull(index)?:return false else {
            if(index>=exo.mediaItemCount)return false
            exo.getMediaItemAt(index)
        }
        if(item.mediaId==exo.currentMediaItem?.mediaId||exo.duration-exo.currentPosition<550){
            stopFade()
            return false
        }
        if(incoming!=null)stopFade()
        return runCatching{
            val other=secondPlayer()
            incoming=other
            manual=true
            pendingList=newList
            destination=index
            sourceIndex=exo.currentMediaItemIndex
            requestedAt=SystemClock.elapsedRealtime()
            other.volume=0f
            other.setMediaItem(item)
            other.prepare()
            handler.removeCallbacks(fadeLoop)
            handler.post(fadeLoop)
            true
        }.getOrElse{stopFade();false}
    }
    private fun controls()=object:ForwardingPlayer(exo){
        fun skip(forward:Boolean){
            val base=if(manual&&pendingList==null)destination else exo.currentMediaItemIndex
            val mode=if(exo.repeatMode==Player.REPEAT_MODE_ONE)Player.REPEAT_MODE_OFF else exo.repeatMode
            val timeline=exo.currentTimeline
            if(timeline.isEmpty)return
            val index=if(forward)timeline.getNextWindowIndex(base,mode,exo.shuffleModeEnabled)
                else timeline.getPreviousWindowIndex(base,mode,exo.shuffleModeEnabled)
            if(index==C.INDEX_UNSET){
                if(!forward){stopFade();exo.seekTo(0)}
                return
            }
            if(!requestMix(index))exo.seekToDefaultPosition(index)
        }
        override fun seekToNextMediaItem()=skip(true)
        override fun seekToNext()=skip(true)
        override fun seekToPreviousMediaItem()=skip(false)
        override fun seekToPrevious()=skip(false)
        override fun seekToDefaultPosition(mediaItemIndex:Int){
            if(!requestMix(mediaItemIndex))exo.seekToDefaultPosition(mediaItemIndex)
        }
        override fun seekTo(mediaItemIndex:Int,positionMs:Long){
            if(mediaItemIndex==exo.currentMediaItemIndex||positionMs>0||!requestMix(mediaItemIndex))exo.seekTo(mediaItemIndex,positionMs)
        }
        override fun setMediaItems(mediaItems:List<MediaItem>,startIndex:Int,startPositionMs:Long){
            if(startPositionMs<=0&&requestMix(startIndex,mediaItems.toList()))return
            stopFade()
            exo.setMediaItems(mediaItems,startIndex,startPositionMs)
        }
    }
    // Promote the already playing decoder. Never seek or reopen its current track.
    private fun completeMix(active:ExoPlayer){
        if(!active.isPlaying)return
        val outgoing=exo
        val list=pendingList?:List(outgoing.mediaItemCount){outgoing.getMediaItemAt(it)}
        val index=destination
        if(index !in list.indices||active.currentMediaItem?.mediaId!=list[index].mediaId){stopFade();return}
        accrue()
        outgoing.removeListener(playbackListener)
        incoming=null
        pendingList=null
        manual=false
        destination=-1
        outgoing.volume=0f
        active.volume=1f
        exo=active
        mixer=nextMixer
        nextMixer=Mixer()
        try{
            if(index>0)active.addMediaItems(0,list.subList(0,index))
            if(index<list.lastIndex)active.addMediaItems(list.subList(index+1,list.size))
            active.repeatMode=outgoing.repeatMode
            active.shuffleModeEnabled=outgoing.shuffleModeEnabled
            active.setAudioAttributes(AudioAttributes.DEFAULT,true)
            current=active.currentMediaItem?.mediaId.orEmpty()
            counted=false
            active.addListener(playbackListener)
            session.setPlayer(controls())
            publishCover(active.currentMediaItem)
            if(active.audioSessionId!=outgoing.audioSessionId)effects(active.audioSessionId)
        }finally{outgoing.release()}
    }
    private fun levels(active:ExoPlayer,x:Float){
        if(prefs.getInt("curve",0)==0){
            active.volume=kotlin.math.sin(x*1.5707963f)
            exo.volume=kotlin.math.cos(x*1.5707963f).coerceAtLeast(0f)
        }else{active.volume=x;exo.volume=1-x}
    }
    private fun fadeStep(){
        if(!prefs.getBoolean("fade",false)||!exo.playWhenReady||(!manual&&exo.repeatMode==Player.REPEAT_MODE_ONE)){
            if(incoming!=null)stopFade()
            return
        }
        val active=incoming
        val left=exo.duration-exo.currentPosition
        if(manual&&active!=null){
            if(!exo.isPlaying||sourceIndex!=exo.currentMediaItemIndex||active.playerError!=null||
                (pendingList==null&&(destination>=exo.mediaItemCount||exo.getMediaItemAt(destination).mediaId!=active.currentMediaItem?.mediaId))){
                stopFade();return
            }
            if(active.playbackState!=Player.STATE_READY){
                if(SystemClock.elapsedRealtime()-requestedAt>8000)stopFade()
                return
            }
            if(!active.playWhenReady){
                window=minOf(prefs.getInt("fadeSec",4)*1000L,left-200,(active.duration.takeIf{it>0}?:24000L)/2).coerceAtLeast(100)
                active.play()
            }
            val progress=active.currentPosition.toFloat()/window.coerceAtLeast(1)
            if(progress>=1f||left<=200)completeMix(active) else levels(active,progress.coerceIn(0f,1f))
            return
        }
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
            destination=next
            sourceIndex=exo.currentMediaItemIndex
            incoming=secondPlayer().also{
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
        if(left<=70&&active.isPlaying){completeMix(active);return}
        levels(active,(1f-left.toFloat()/window.coerceAtLeast(1)).coerceIn(0f,1f))
    }
    private val fadeLoop=object:Runnable{
        override fun run(){
            runCatching{fadeStep()}.onFailure{android.util.Log.w("SFMusic","Falha no crossfade",it);stopFade()}
            handler.postDelayed(this,if(incoming!=null)16L else if(exo.isPlaying)350L else 1200L)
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
        session=MediaSession.Builder(this,controls()).setSessionActivity(android.app.PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)).build()
        prefs.registerOnSharedPreferenceChangeListener(this)
        playbackListener=object:Player.Listener{
            override fun onIsPlayingChanged(isPlaying:Boolean){ accrue();if(!exo.playWhenReady&&incoming!=null)stopFade() }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){if(!playWhenReady&&incoming!=null)stopFade()}
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
                if(incoming!=null&&reason==Player.DISCONTINUITY_REASON_SEEK)stopFade()
            }
            override fun onMediaItemTransition(item:MediaItem?, reason:Int){
                accrue()
                if(incoming!=null)stopFade()
                current=item?.mediaId.orEmpty()
                counted=false
                publishCover(item)
            }
            override fun onAudioSessionIdChanged(audioSessionId:Int){ effects(audioSessionId) }
        }
        exo.addListener(playbackListener)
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
