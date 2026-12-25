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

import androidx.compose.ui.layout.layout
val orange=Color(0xffff9200)
@Composable fun EqualizerPanel(){
    val prefsContext=LocalContext.current
    val prefs=LocalContext.current.prefs
    var version by remember{mutableIntStateOf(0)}
    DisposableEffect(prefs){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->version++}
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val values=remember(version){prefs.all}
    val pager=rememberPagerState{2}
    val scope=rememberCoroutineScope()
    val bands=(values["bands"] as? String).orEmpty().split(",").filter{it.isNotBlank()}
    val on=values["fxOn"]==true
    fun write(k:String,v:Int){prefs.edit().putInt(k,v).apply()}
    Column(Modifier.fillMaxSize()){
        Row{
            listOf("EQUALIZADOR","EFEITOS SONOROS").forEachIndexed{i,t->
                Column(Modifier.clickable{scope.launch{pager.animateScrollToPage(i)}}.width(IntrinsicSize.Max)){
                    Text(t,Modifier.padding(12.dp),fontSize=14.sp,letterSpacing=1.sp,fontWeight=FontWeight.Bold,color=if(i==pager.currentPage)Color.White else gray)
                    if(i==pager.currentPage)Spacer(Modifier.fillMaxWidth().height(2.dp).background(Color.White))
                }
            }
        }
        HorizontalPager(pager,Modifier.weight(1f)){page->
            if(page==0)Column(Modifier.fillMaxSize().padding(horizontal=12.dp)){
                Row(Modifier.fillMaxWidth(),Arrangement.SpaceBetween){
                    Switch(on,{prefs.edit().putBoolean("fxOn",it).apply()},enabled=bands.isNotEmpty())
                    Action(Icons.Default.Save,"Salvar ajuste"){
                        val edit=prefs.edit()
                        bands.indices.forEach{edit.putInt("saved$it",prefs.getInt("fx$it",0))}
                        edit.putBoolean("saved",true).apply()
                        Toast.makeText(prefsContext,"Ajuste salvo",Toast.LENGTH_SHORT).show()
                    }
                }
                if(bands.isEmpty())Text("Inicie a reprodução para verificar as bandas disponíveis.",Modifier.weight(1f))
                else Row(Modifier.fillMaxWidth().weight(1f).horizontalScroll(rememberScrollState())){
                    val w=((LocalConfiguration.current.screenWidthDp-24)/bands.size).coerceAtLeast(52).dp
                    bands.forEachIndexed{i,hz->
                        val v=values["fx$i"] as? Int?:0
                        Column(Modifier.width(w).fillMaxHeight(),horizontalAlignment=Alignment.CenterHorizontally){
                            Text("$v dB",color=gray,fontSize=11.sp)
                            Slider(v.toFloat(),{write("fx$i",it.roundToInt())},Modifier.weight(1f).width(46.dp).graphicsLayer{rotationZ=-90f}.layout{measurable,c->
                                val p=measurable.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxHeight,c.maxWidth))
                                layout(c.maxWidth,c.maxHeight){p.place((c.maxWidth-c.maxHeight)/2,(c.maxHeight-c.maxWidth)/2)}
                            },enabled=on,valueRange=-12f..12f,steps=23)
                            Text("$hz Hz",color=gray,fontSize=11.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),Arrangement.SpaceEvenly){
                    TextButton({bands.indices.forEach{write("fx$it",0)}}){Text("Neutro")}
                    TextButton({bands.indices.forEach{write("fx$it",prefs.getInt("saved$it",0))}},enabled=values["saved"]==true){Text("Restaurar ajuste")}
                }
            }else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp)){
                listOf("fxBass" to "Reforço de graves","fxWide" to "Virtualizador estéreo","fxRoom" to "Reverberação","fxLeft" to "Balanço de som","fxRight" to "","fxVol" to "Volume","fxAmp" to "Amplificador").forEach{(k,t)->
                    val toggle=k in listOf("fxBass","fxWide","fxAmp")
                    val enabled=!toggle||values[k+"On"]==true
                    val supported=k!="fxBass"||values["boost"]==true
                    val v=values[k] as? Int?:if(toggle||k=="fxRoom")0 else 100
                    if(t.isNotBlank())Row(Modifier.heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(t.uppercase(),Modifier.weight(1f),fontSize=17.sp,fontWeight=FontWeight.Bold)
                        if(toggle)Switch(enabled,{prefs.edit().putBoolean(k+"On",it).apply()},enabled=supported)
                    }
                    if(!supported)Text("Indisponível nesta sessão",color=gray)
                    else if(k=="fxRoom"){
                        var menu by remember{mutableStateOf(false)}
                        val names=listOf("Nenhuma","Sala pequena","Sala ampla","Salão")
                        Box{
                            Option(Icons.Default.ArrowDropDown,names[v]){menu=true}
                            DropdownMenu(menu,{menu=false}){names.forEachIndexed{i,n->DropdownMenuItem({Text(n)},{write(k,i);menu=false})}}
                        }
                    }else Row(verticalAlignment=Alignment.CenterVertically){
                        if(k=="fxLeft"||k=="fxRight")Text(if(k=="fxLeft")"Esquerda" else "Direita",fontSize=12.sp,modifier=Modifier.width(65.dp))
                        Slider(v.toFloat(),{write(k,it.roundToInt())},Modifier.weight(1f),enabled=enabled,valueRange=0f..(if(k=="fxAmp")600f else 100f))
                        Text(" "+v+if(k=="fxAmp")" mB" else "%",color=gray,fontSize=13.sp)
                    }
                }
                Text("O ganho pode causar distorção. Comece com volume baixo.",color=gray,fontSize=12.sp)
            }
        }
    }
}

