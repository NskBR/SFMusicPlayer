package br.sf.player

import android.content.*
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.*
import android.net.Uri
import java.text.Normalizer

data class Song(val id:String,val title:String,val artist:String,val album:String,val folder:String,val genre:String,val ms:Long,val path:String="",val track:String="",val disc:String="",val year:String="",val bytes:Long=0){
    val uri:Uri get()=ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,id.toLong())
    fun item()=MediaItem.Builder().setMediaId(id).setUri(uri).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()
}
fun String.simple()=Normalizer.normalize(this,Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"").uppercase()
private val damaged=Regex("""[?？]{3,}|[\uFFFD\u0000]""")
private val mangled=Regex("""Ã[\u0080-\u00bf]|Â[\u0080-\u00bf]|â€|ðŸ|(?:[ÐÑ][^\s]){2,}|(?:[ãäåæçèé][\u0080-\u00bf]{2})+""")
fun String.trackSection():Char{
    val initial=trimStart().simple().firstOrNull()
    return when{
        damaged.containsMatchIn(this)||mangled.containsMatchIn(this)->'#'
        initial in 'A'..'Z'->initial!!
        initial in '0'..'9'->'0'
        else->'#'
    }
}
fun String?.cleanTag():String?{
    val s=this?.trim()?.trim('\u0000')?.takeUnless{it.isBlank()||it=="<unknown>"||damaged.containsMatchIn(it)}?:return null
    if(mangled.containsMatchIn(s)){
        for(charset in listOf(Charsets.ISO_8859_1,charset("windows-1252"))){
            val bytes=s.toByteArray(charset)
            if(String(bytes,charset)!=s)continue
            val fixed=String(bytes,Charsets.UTF_8)
            if(fixed.toByteArray().contentEquals(bytes)&&fixed!=s&&!damaged.containsMatchIn(fixed))return fixed
        }
    }
    return Normalizer.normalize(s,Normalizer.Form.NFC)
}
fun Context.directTags(id:String,path:String):Map<Int,String>{
    if(!path.endsWith(".mp3",true))return emptyMap()
    return runCatching{
        val uri=ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,id.toLong())
        java.io.DataInputStream(contentResolver.openInputStream(uri)!!).use{input->
            val header=ByteArray(10)
            input.readFully(header)
            if(String(header,0,3,Charsets.US_ASCII)!="ID3")return emptyMap()
            var n=0
            for(i in 6..9)n=(n shl 7) or (header[i].toInt() and 127)
            if(n !in 1..8388608)return emptyMap()
            val bytes=header.copyOf(n+10)
            input.readFully(bytes,10,n)
            val meta=androidx.media3.extractor.metadata.id3.Id3Decoder{_,first,_,_,_->first==84}.decode(bytes,bytes.size)?:return emptyMap()
            val fields=mutableMapOf<Int,String>()
            for(i in 0 until meta.length()){
                val frame=meta[i] as? androidx.media3.extractor.metadata.id3.TextInformationFrame?:continue
                val key=when(frame.id){"TIT2","TT2"->1;"TPE1","TP1"->2;"TALB","TAL"->3;"TCON","TCO"->4;else->continue}
                frame.values.joinToString(" / ").cleanTag()?.let{fields[key]=it}
            }
            fields
        }
    }.getOrDefault(emptyMap())
}
private val voiceName=Regex("""(?i)^(?:PTT|AUD)[-_]\d{8}[-_]WA\d+.*""")
fun likelyMessage(path:String,artist:String?,title:String?):Boolean{
    val lower=path.lowercase(java.util.Locale.ROOT)
    val name=lower.substringAfterLast('/')
    if("whatsapp voice notes/" in lower||"whatsapp business voice notes/" in lower||name.startsWith("ptt-")&&voiceName.matches(name))return true
    val message=voiceName.matches(name)||"whatsapp audio/" in lower||"whatsapp business audio/" in lower||("whatsapp" in lower&&name.endsWith(".opus"))
    if(!message)return false
    val tagged=artist.cleanTag()!=null&&artist?.lowercase() !in listOf("whatsapp","unknown","desconhecido","unknown artist")&&title.cleanTag()!=null&&!voiceName.matches(title.orEmpty())
    return !tagged
}
fun Context.readSongs():List<Song>{
    val columns=mutableListOf("_id","title","artist","album","_data","duration","track","year","_size")
    if(Build.VERSION.SDK_INT>=30)columns.add("genre")
    val songs=mutableListOf<Song>()
    val filter=prefs.getBoolean("filterMessages",true)
    if(Build.VERSION.SDK_INT>=31)columns.add("is_recording")
    contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,columns.toTypedArray(),"is_music != 0",null,null)!!.use{c->
        while(c.moveToNext()){
            val id=c.getString(0)
            val path=c.getString(4).orEmpty()
            val filename=path.substringAfterLast('/').substringBeforeLast('.').cleanTag()
            if(filter&&((Build.VERSION.SDK_INT>=31&&c.getInt(10)!=0)||likelyMessage(path,c.getString(2),c.getString(1))))continue
            val direct by lazy{directTags(id,path)}
            fun field(i:Int):String{
                val manual=prefs.getString("tag$id.$i",null).cleanTag()
                if(manual!=null)return manual
                val raw=prefs.getString("raw$id.$i",null)
                val indexed=c.getString(i)
                val broken=damaged.containsMatchIn(raw.orEmpty())||damaged.containsMatchIn(indexed.orEmpty())
                if(broken)direct[i]?.let{return it}
                val best=raw.cleanTag()?:indexed.cleanTag()
                if(best!=null)return best
                return when(i){
                    1->filename?:"Faixa $id"
                    2->filename?.substringBefore(" - ","")?.takeIf{it.isNotBlank()}?:"Desconhecido"
                    else->"Desconhecido"
                }
            }
            songs.add(Song(id,field(1),field(2),field(3),c.getString(4)?.substringBeforeLast('/')?.substringAfterLast('/')?:"Música",prefs.getString("tag$id.4",null)?:prefs.getString("raw$id.4",null).cleanTag()?:if(c.columnCount>9)c.getString(9).cleanTag()?:"Sem gênero" else "Sem gênero",prefs.getString("raw$id.5",null)?.toLongOrNull()?:c.getLong(5),c.getString(4).orEmpty(),
                prefs.getString("tag$id.5",null)?:prefs.getString("raw$id.6",null)?:(c.getInt(6)%1000).toString(),
                prefs.getString("tag$id.6",null)?:prefs.getString("raw$id.7",null)?:(c.getInt(6)/1000).takeIf{it>0}?.toString().orEmpty(),
                prefs.getString("raw$id.8",null)?:c.getString(7).orEmpty(),c.getLong(8)))
        }
    }
    return songs.sortedBy{it.title.trimStart().simple()}.sortedBy{it.title.trackSection()=='#'}
}
data class Art(val bitmap:Bitmap?,val tint:Int,val secondary:Int)
private val cache=object:android.util.LruCache<String,Art>(24*1024){
    override fun sizeOf(key:String,value:Art)=maxOf(64,(value.bitmap?.allocationByteCount?:0)/1024)
}
fun cachedArt(s:Song,large:Boolean)=cache.get(s.id+large)
fun Context.loadArt(s:Song,large:Boolean):Art{
    val key=s.id+large
    cache.get(key)?.let{return it}
    val bmp=runCatching{
        val r=MediaMetadataRetriever()
        val bytes=try{r.setDataSource(this,s.uri);r.embeddedPicture}finally{r.release()}?:return@runCatching null
        val opts=BitmapFactory.Options()
        opts.inJustDecodeBounds=true
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
        opts.inJustDecodeBounds=false
        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1) > (if(large)1200 else 400))opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
    }.getOrNull()
    val mini=bmp?.let{Bitmap.createScaledBitmap(it,12,12,true)}
    fun region(start:Int):Int{
        if(mini==null)return 0xff454545.toInt()
        var r=0;var g=0;var b=0;var n=0
        for(y in 1..10)for(x in start until start+7){
            val pixel=mini.getPixel(x,y)
            val red=Color.red(pixel);val green=Color.green(pixel);val blue=Color.blue(pixel)
            if(maxOf(red,green,blue)<20)continue
            r+=red;g+=green;b+=blue;n++
        }
        if(n==0)return 0xff303030.toInt()
        return Color.rgb(r/n,g/n,b/n)
    }
    return Art(bmp,region(0),region(5)).also{cache.put(key,it)}
}


fun clearArtwork(){cache.evictAll()}
