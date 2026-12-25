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

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.DefaultRenderersFactory

class MixerFactory(ctx:Context,val mixer:Mixer):DefaultRenderersFactory(ctx){
    override fun buildAudioSink(context:Context,enableFloatOutput:Boolean,enableAudioTrackPlaybackParams:Boolean)=
        DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(mixer)).build()
}
class Mixer:BaseAudioProcessor(){
    data class Settings(val left:Float,val right:Float,val widen:Float,val room:Int)
    @Volatile var config=Settings(1f,1f,0f,0)
    fun read(p:SharedPreferences){
        fun strength(key:String)=if(p.getBoolean(key+"On",false))p.getInt(key,0) else 0
        val gain=p.getInt("fxVol",100)/100f*10f.pow(strength("fxAmp")/2000f)
        config=Settings(gain*p.getInt("fxLeft",100)/100f,gain*p.getInt("fxRight",100)/100f,strength("fxWide")*.004f,p.getInt("fxRoom",0))
    }
    private var buffers=emptyArray<FloatArray>()
    private var cursor=IntArray(3)
    override fun onConfigure(input:AudioProcessor.AudioFormat)=if(input.encoding==C.ENCODING_PCM_16BIT&&input.channelCount in 1..2)input else AudioProcessor.AudioFormat.NOT_SET
    override fun onFlush(){
        buffers=arrayOf(29,37,47).map{FloatArray((inputAudioFormat.sampleRate*it/1000).coerceAtLeast(1)*2)}.toTypedArray()
        cursor.fill(0)
    }
    override fun queueInput(input:java.nio.ByteBuffer){
        if(!input.hasRemaining())return
        val out=replaceOutputBuffer(input.remaining())
        val c=config
        if(c==Settings(1f,1f,0f,0)){out.put(input);out.flip();return}
        val stereo=inputAudioFormat.channelCount==2
        while(input.remaining()>=if(stereo)4 else 2){
            val a=input.short.toFloat();val b=if(stereo)input.short.toFloat() else a
            var l=a+(a-b)*c.widen;var r=b+(b-a)*c.widen
            for(i in buffers.indices){
                val line=buffers[i];val j=cursor[i]
                val x=line[j];val y=line[j+1]
                val fb=if(c.room==0)0f else .29f+c.room*.14f
                line[j]=if(c.room==0)0f else a+y*fb;line[j+1]=if(c.room==0)0f else b+x*fb
                cursor[i]=(j+2)%line.size
                l+=x*c.room*.04f;r+=y*c.room*.04f
            }
            out.putShort((l*c.left).roundToInt().coerceIn(-32768,32767).toShort())
            if(stereo)out.putShort((r*c.right).roundToInt().coerceIn(-32768,32767).toShort())
        }
        out.flip()
    }
}
