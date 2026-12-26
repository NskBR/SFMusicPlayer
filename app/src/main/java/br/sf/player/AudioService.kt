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
    private var tail:ExoPlayer?=null
    private var tailGain=1f
    private var requestedAt=0L
    private lateinit var playbackListener:Player.Listener
    private var window=0L
    private var nextMixer=Mixer()
    private fun stopFade(){
        val b=incoming
        incoming=null
        tail?.release()
        tail=null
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
        val gain=exo.volume
        val list=newList?:List(exo.mediaItemCount){exo.getMediaItemAt(it)}
        val player=runCatching{secondPlayer()}.getOrNull()?:return false
        incoming?.release()
        incoming=player
        player.setMediaItems(list,index,0)
        player.prepare()
        beginMix(player,gain)
        handler.removeCallbacks(fadeLoop)
        handler.post(fadeLoop)
        return true
    }
    private fun controls()=object:ForwardingPlayer(exo){
        fun skip(forward:Boolean){
            val base=exo.currentMediaItemIndex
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
    // The session switches at the start of the mix. Only the old audio remains.
    private fun beginMix(active:ExoPlayer,gain:Float){
        val old=exo
        accrue()
        last=0L
        tail?.release()
        tail=old
        tailGain=gain
        incoming=null
        old.removeListener(playbackListener)
        old.pauseAtEndOfMediaItems=true
        old.setAudioAttributes(AudioAttributes.DEFAULT,false)
        active.repeatMode=old.repeatMode
        active.shuffleModeEnabled=old.shuffleModeEnabled
        active.setAudioAttributes(AudioAttributes.DEFAULT,true)
        exo=active
        mixer=nextMixer
        nextMixer=Mixer()
        requestedAt=SystemClock.elapsedRealtime()
        window=minOf(prefs.getInt("fadeSec",4)*1000L,old.duration-old.currentPosition-50).coerceAtLeast(100)
        current=active.currentMediaItem?.mediaId.orEmpty()
        counted=false
        active.addListener(playbackListener)
        active.play()
        session.setPlayer(controls())
        prefs.edit().also{checkpoint(it,true)}.apply()
        publishCover(active.currentMediaItem)
        if(active.audioSessionId>0&&active.audioSessionId!=old.audioSessionId)effects(active.audioSessionId)
    }
    private fun fadeStep(){
        if(!prefs.getBoolean("fade",false)||!exo.playWhenReady){
            if(incoming!=null||tail!=null)stopFade()
            return
        }
        tail?.let{old->
            if(!old.isPlaying||exo.playerError!=null||SystemClock.elapsedRealtime()-requestedAt>window+5000){
                stopFade();return
            }
            if(!exo.isPlaying)return
            val length=minOf(window,(exo.duration.takeIf{it>0}?:24000L)/2).coerceAtLeast(1)
            val x=(exo.currentPosition.toFloat()/length).coerceIn(0f,1f)
            if(x>=1f){stopFade();return}
            if(prefs.getInt("curve",0)==0){
                exo.volume=kotlin.math.sin(x*1.5707963f)
                old.volume=tailGain*kotlin.math.cos(x*1.5707963f).coerceAtLeast(0f)
            }else{exo.volume=x;old.volume=tailGain*(1-x)}
            return
        }
        val active=incoming
        val left=exo.duration-exo.currentPosition
        if(exo.repeatMode==Player.REPEAT_MODE_ONE){if(active!=null)stopFade();return}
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
        if(length<=0||left>length||left<300)return
        val list=List(exo.mediaItemCount){exo.getMediaItemAt(it)}
        if(next>0)active.addMediaItems(0,list.subList(0,next))
        if(next<list.lastIndex)active.addMediaItems(list.subList(next+1,list.size))
        beginMix(active,1f)
    }
    private val fadeLoop=object:Runnable{
        override fun run(){
            runCatching{fadeStep()}.onFailure{android.util.Log.w("SFMusic","Falha no crossfade",it);stopFade()}
            handler.postDelayed(this,if(incoming!=null||tail!=null)16L else if(exo.isPlaying)350L else 1200L)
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
            checkpoint(edit)
            edit.apply()
        }
        last=if(exo.isPlaying) now else 0
    }
    // Persist progress with the existing statistics write, including paused seeks.
    private fun checkpoint(edit:SharedPreferences.Editor,queueChanged:Boolean=false){
        val item=exo.currentMediaItem ?: return
        edit.putString("resumeId",item.mediaId)
            .putLong("resumeMs",exo.currentPosition.coerceAtLeast(0))
            .putInt("resumeIndex",exo.currentMediaItemIndex)
        if(queueChanged)edit.putString("resumeQueue",(0 until exo.mediaItemCount).joinToString(","){exo.getMediaItemAt(it).mediaId})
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
            override fun onEvents(player:Player,events:Player.Events){
                if(player!==exo)return
                val changed=events.contains(Player.EVENT_TIMELINE_CHANGED)
                if(!changed&&!events.containsAny(Player.EVENT_POSITION_DISCONTINUITY,Player.EVENT_IS_PLAYING_CHANGED,Player.EVENT_MEDIA_ITEM_TRANSITION))return
                val edit=prefs.edit()
                if(changed&&player.mediaItemCount==0){
                    edit.remove("resumeId").remove("resumeMs").remove("resumeIndex").remove("resumeQueue")
                }else checkpoint(edit,changed)
                edit.apply()
            }
            override fun onIsPlayingChanged(isPlaying:Boolean){ accrue();if(!exo.playWhenReady&&incoming!=null)stopFade() }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){if(!playWhenReady&&(incoming!=null||tail!=null))stopFade()}
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
                if((incoming!=null||tail!=null)&&reason==Player.DISCONTINUITY_REASON_SEEK)stopFade()
            }
            override fun onMediaItemTransition(item:MediaItem?, reason:Int){
                accrue()
                if(incoming!=null||tail!=null)stopFade()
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
        prefs.edit().also{checkpoint(it)}.apply()
        serviceScope.cancel()
        handler.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        eq?.release();bass?.release()
        stopFade();session.release();exo.release()
        super.onDestroy()
    }
}
