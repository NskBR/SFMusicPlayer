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
fun Context.readSongs():List<Song>{
    val columns=mutableListOf("_id","title","artist","album","_data","duration","track","year","_size")
    if(Build.VERSION.SDK_INT>=30)columns.add("genre")
    val songs=mutableListOf<Song>()
    contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,columns.toTypedArray(),"is_music != 0",null,null)?.use{c->
        while(c.moveToNext()){
            val id=c.getString(0)
            fun field(i:Int)=prefs.getString("tag$id.$i",null)?:prefs.getString("raw$id.$i",null)?:c.getString(i)?.takeUnless{it=="<unknown>"}?:"Desconhecido"
            songs.add(Song(id,field(1),field(2),field(3),c.getString(4)?.substringBeforeLast('/')?.substringAfterLast('/')?:"Música",prefs.getString("tag$id.4",null)?:prefs.getString("raw$id.4",null)?:if(c.columnCount>9)c.getString(9)?:"Sem gênero" else "Sem gênero",prefs.getString("raw$id.5",null)?.toLongOrNull()?:c.getLong(5),c.getString(4).orEmpty(),
                prefs.getString("tag$id.5",null)?:prefs.getString("raw$id.6",null)?:(c.getInt(6)%1000).toString(),
                prefs.getString("tag$id.6",null)?:prefs.getString("raw$id.7",null)?:(c.getInt(6)/1000).takeIf{it>0}?.toString().orEmpty(),
                prefs.getString("raw$id.8",null)?:c.getString(7).orEmpty(),c.getLong(8)))
        }
    }
    return songs.sortedBy{it.title.simple()}
}
data class Art(val bitmap:Bitmap?,val tint:Int,val secondary:Int)
private val cache=android.util.LruCache<String,Art>(32)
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
