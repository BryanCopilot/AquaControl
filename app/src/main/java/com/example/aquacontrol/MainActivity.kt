package com.example.aquacontrol

import android.os.Bundle
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Green=Color(0xFF437E70)
private val Ink=Color(0xFF17342F)
private val Muted=Color(0xFF7C8985)
private val Bg=Color(0xFFF5F9F8)
private val Line=Color(0xFFE5ECE9)
private val Soft=Color(0xFFEAF5F0)
private val Red=Color(0xFFAD5C50)

class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{
  MaterialTheme(colorScheme=lightColorScheme(primary=Green,onPrimary=Color.White,background=Bg,surface=Color.White,onSurface=Ink,secondary=Green)) { AquaControl() }
 }}
}
@Composable private fun Txt(s:String,size:Int=13,color:Color=Ink,bold:Boolean=false){Text(s,fontSize=size.sp,color=color,fontWeight=if(bold)FontWeight.SemiBold else FontWeight.Normal)}
@Composable private fun Glyph(id:Int,size:Int=22,color:Color=Green){Icon(painterResource(id),contentDescription=null,tint=color,modifier=Modifier.size(size.dp))}
@Composable private fun Tag(s:String,color:Color=Green){Box(Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha=.09f)).padding(horizontal=8.dp,vertical=4.dp)){Txt(s,10,color,true)}}
@Composable private fun Panel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
 Surface(modifier=modifier.fillMaxWidth(),color=Color.White,shape=RoundedCornerShape(18.dp),border=BorderStroke(1.dp,Line),shadowElevation=1.dp){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(7.dp),content=content)}
}
@Composable private fun AquaControl(){
 val auth=remember{FirebaseAuth.getInstance()}
 var signed by remember{mutableStateOf(auth.currentUser!=null)}
 var page by rememberSaveable{mutableStateOf("Inicio")}
 var soil by remember{mutableStateOf<DataSnapshot?>(null)}
 var irrigation by remember{mutableStateOf<DataSnapshot?>(null)}
 var error by remember{mutableStateOf("")}
 var now by remember{mutableLongStateOf(System.currentTimeMillis())}
 LaunchedEffect(signed){if(signed)while(true){now=System.currentTimeMillis();kotlinx.coroutines.delay(1000)}}
 DisposableEffect(signed){
  if(!signed)onDispose{} else {
   val ref=FirebaseDatabase.getInstance("https://aquacontrol-7583a-default-rtdb.firebaseio.com/").getReference("aquacontrol/actual")
   val listener=object:ValueEventListener{
    override fun onDataChange(snapshot:DataSnapshot){soil=snapshot.child("sueloObservado");irrigation=snapshot.child("riego");error=""}
    override fun onCancelled(e:DatabaseError){error=e.message}
   }
   ref.addValueEventListener(listener);onDispose{ref.removeEventListener(listener)}
  }
 }
 Surface(Modifier.fillMaxSize(),color=Bg){Column(Modifier.fillMaxSize().safeDrawingPadding()){
 if(!signed) Login(onLogin={e,p,done->auth.signInWithEmailAndPassword(e,p).addOnCompleteListener{task->if(task.isSuccessful){signed=true;done("")}else done(task.exception?.localizedMessage?:"No se pudo iniciar sesión")}}) else {
 Row(Modifier.fillMaxWidth().background(Color.White).padding(22.dp,18.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){Tag("DATOS EN VIVO");Txt(if(page=="Control")"Control de riego" else page,24,bold=true)};OutlinedIconButton(onClick={auth.signOut();signed=false},shape=RoundedCornerShape(13.dp)){Glyph(R.drawable.aq_logout)}}
 Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
 if(error.isNotEmpty())Panel{Txt("Firebase: $error",12,Red)}
 when(page){"Inicio"->Home(soil,irrigation,now);"Control"->Control(irrigation,now);"Alertas"->Alerts(irrigation,now);"Historial"->History()}
 }
 Row(Modifier.fillMaxWidth().background(Color.White).border(BorderStroke(1.dp,Line)).padding(horizontal=8.dp)){
 listOf("Inicio" to R.drawable.aq_home,"Control" to R.drawable.aq_sliders,"Alertas" to R.drawable.aq_bell,"Historial" to R.drawable.aq_history).forEach{(label,icon)->
 Column(Modifier.weight(1f).clickable{page=label}.padding(bottom=14.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
 Box(Modifier.width(32.dp).height(3.dp).background(if(page==label)Green else Color.Transparent,RoundedCornerShape(3.dp)))
 Spacer(Modifier.height(5.dp));Glyph(icon,23,if(page==label)Green else Muted);Txt(label,11,if(page==label)Green else Muted,page==label)
 }}}
 }
 }}
}
private fun DataSnapshot?.field(key:String)=this?.child(key)?.value?.toString()
private fun DataSnapshot?.age(now:Long):Long=now-(this?.child("recibidoEn")?.getValue(Long::class.java)?:0L)
private fun DataSnapshot?.live(now:Long)=this?.field("vigente")=="1" && this.age(now) in 0..6000
@Composable private fun Login(onLogin:(String,String,(String)->Unit)->Unit){
 var email by rememberSaveable{mutableStateOf("")};var pass by rememberSaveable{mutableStateOf("")};var show by rememberSaveable{mutableStateOf(false)};var message by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)}
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
 Spacer(Modifier.height(22.dp));Tag("ACCESO SEGURO")
 Box(Modifier.padding(top=12.dp).size(84.dp).clip(RoundedCornerShape(27.dp)).background(Brush.linearGradient(listOf(Color(0xFF67A590),Color(0xFF5793B3)))),contentAlignment=Alignment.Center){Glyph(R.drawable.aq_drop,45,Color.White)}
 Txt("AquaControl",29,bold=true);Txt("Tu cultivo, siempre bajo control",12,Muted);Spacer(Modifier.height(14.dp))
 Panel{Txt("Bienvenido",23,bold=true);Txt("Accede para supervisar tu cultivo",12,Muted);Txt("Correo electrónico",12,bold=true)
 OutlinedTextField(email,{email=it},singleLine=true,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth())
 Txt("Contraseña",12,bold=true)
 OutlinedTextField(pass,{pass=it},visualTransformation=if(show)VisualTransformation.None else PasswordVisualTransformation(),singleLine=true,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth())
 Row(verticalAlignment=Alignment.CenterVertically){Checkbox(show,{show=it});Txt("Mostrar contraseña",12,Muted)}
 Button(onClick={busy=true;onLogin(email.trim(),pass){message=it;busy=false}},enabled=!busy&&email.isNotBlank()&&pass.isNotBlank(),shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth().height(48.dp)){Txt(if(busy)"Conectando…" else "Iniciar sesión",13,Color.White,true)}
 }
 if(message.isNotEmpty())Txt(message,12,Red)
 }
}
@Composable private fun Home(soil:DataSnapshot?, irrigation:DataSnapshot?,now:Long){
 val fresh=irrigation.live(now)
 val connected=irrigation.age(now) in 0..6000
 val index=if(fresh)irrigation.field("indice")?.toIntOrNull() else null
 Panel{Txt("ZONA SUPERVISADA",10,Muted,true);Txt("Zona de cultivo 01",20,bold=true);Txt("Sensor de suelo · posición manual",11,Muted)}
 Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Soft,Color(0xFFEAF3F5)))),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Glyph(R.drawable.aq_drop,28);Txt("SENSOR-01",12,bold=true)}}
 Panel{Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Txt("Índice relativo de humedad",12,Muted);Txt(index?.let{"$it /100"}?:"— /100",30,bold=true)};Tag(if(fresh)"Lectura vigente" else if(connected)"Datos vencidos" else "Sin conexión",if(fresh)Green else Red)}
 Box(Modifier.fillMaxWidth().height(6.dp).background(Line,RoundedCornerShape(5.dp))){Box(Modifier.fillMaxWidth((index?:0).coerceIn(0,100)/100f).fillMaxHeight().background(Green,RoundedCornerShape(5.dp)))}
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Txt("Seco",9,Muted);Txt("Óptimo",9,Muted);Txt("Húmedo",9,Muted)}}
 Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){Mini("Tanque",if(connected)if(irrigation.field("tanqueOK")=="1")"Disponible" else "Vacío" else "Sin datos",R.drawable.aq_tank,Modifier.weight(1f));Mini("Riego",if(connected)if(irrigation.field("riego")=="1")"Activo" else "Detenido" else "Sin datos",R.drawable.aq_pump,Modifier.weight(1f))}
 Panel{Txt("Volumen simulado acumulado",10,Muted);Txt(if(connected)"${irrigation.field("total_sim")?:"0.000"} L" else "Sin medición actual",14,bold=true)}
 Panel{Txt("Conexión",12,bold=true);Txt(if(connected)"Estado recibido del nodo B" else "Nodo B sin informe reciente",12,if(connected)Green else Red);Txt("Suelo observado: ${soil.field("indice")?:"—"}/100 (no acredita vigencia)",11,Muted)}
}
@Composable private fun Control(irrigation:DataSnapshot?,now:Long){
 val online=irrigation.age(now) in 0..6000
 val valid=irrigation.live(now)
 Panel{Txt("ESTADO DEL SISTEMA",10,Muted,true);Txt(if(online)irrigation.field("estado")?:"Sin datos" else "Sin conexión",20,bold=true);Tag(if(valid)"Lectura vigente" else "Inicio bloqueado",if(valid)Green else Red)}
 Box(Modifier.fillMaxWidth().height(172.dp).clip(RoundedCornerShape(18.dp)).background(Soft),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Glyph(R.drawable.aq_pump,40);Txt(if(online&&irrigation.field("riego")=="1")"Regando" else "Detenido",21);Txt("Salida informada por nodo B",11,Muted)}}
 Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){Mini("Tanque",if(online)if(irrigation.field("tanqueOK")=="1")"Disponible" else "Vacío" else "Sin datos",R.drawable.aq_tank,Modifier.weight(1f));Mini("Dosis",if(online)"${irrigation.field("dosis_sim")?:"0.000"} L" else "Sin datos",R.drawable.aq_drop,Modifier.weight(1f))}
 Panel{Txt("Órdenes remotas",14,bold=true);Txt("Aún no habilitadas desde Android. Para demostrar una dosis usa R en el monitor serial de A y observa la confirmación del nodo B.",12,Muted)}
}
@Composable private fun Alerts(irrigation:DataSnapshot?,now:Long){
 val online=irrigation.age(now) in 0..6000
 val state=if(online)irrigation.field("estado")?:"Sin datos" else "DISPOSITIVO_DESCONECTADO"
 Panel{Txt("Estado actual",12,Muted);Txt(state,18,if(state=="ESPERA_SUELO"||state.contains("DESCONECTADO"))Red else Ink,true)}
 if(!online||irrigation.field("vigente")!="1")Panel{Glyph(R.drawable.aq_warning);Txt("Lectura no vigente o nodo desconectado",13,Red,true);Txt("El controlador impide iniciar riego con datos vencidos.",11,Muted)}
 if(online&&irrigation.field("bloqueo")=="1")Panel{Txt("Protección activada: $state",14,Red,true);Txt("Comprueba la causa antes de rearmar en el nodo B.",11,Muted)}
}
@Composable private fun History(){Panel{Txt("Historial",20,bold=true);Txt("Aún no hay historial sincronizado en esta versión. El estado actual y las mediciones provienen de Firebase en tiempo real.",12,Muted)}}
@Composable private fun Mini(label:String,value:String,icon:Int,modifier:Modifier){Surface(modifier,color=Color.White,shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,Line)){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Box(Modifier.background(Soft,RoundedCornerShape(10.dp)).padding(8.dp)){Glyph(icon,19)};Column{Txt(label,9,Muted);Txt(value,11,bold=true)}}}}
@Composable private fun Segments(items:List<String>,selected:String,onSelect:(String)->Unit){Row(Modifier.fillMaxWidth().background(Color(0xFFEDF2F0),RoundedCornerShape(10.dp)).padding(3.dp)){items.forEach{item->Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if(item==selected)Color.White else Color.Transparent).clickable{onSelect(item)}.padding(vertical=10.dp),contentAlignment=Alignment.Center){Txt(item,10,if(item==selected)Green else Muted,item==selected)}}}}
