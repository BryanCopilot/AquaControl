package com.example.aquacontrol

import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.launch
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
 val context=LocalContext.current
 val credentials=remember(context){CredentialManager.create(context)}
 val scope=rememberCoroutineScope()
 // Google Services generates this resource only after Firebase supplies a web OAuth client.
 val googleClientId=remember(context){
  val id=context.resources.getIdentifier("default_web_client_id","string",context.packageName)
  if(id==0) null else context.getString(id).takeIf{it.isNotBlank()}
 }
 var signed by remember{mutableStateOf(auth.currentUser!=null)}
 DisposableEffect(auth){
  val listener=FirebaseAuth.AuthStateListener{signed=it.currentUser!=null}
  auth.addAuthStateListener(listener)
  onDispose{auth.removeAuthStateListener(listener)}
 }
 val database=remember{FirebaseDatabase.getInstance("https://aquacontrol-7583a-default-rtdb.firebaseio.com/")}
 var page by rememberSaveable{mutableStateOf("Inicio")}
 var soil by remember{mutableStateOf<DataSnapshot?>(null)}
 var irrigation by remember{mutableStateOf<DataSnapshot?>(null)}
 var manual by remember{mutableStateOf<DataSnapshot?>(null)}
 var lastValid by remember{mutableStateOf<DataSnapshot?>(null)}
 var firebaseOnline by remember{mutableStateOf(false)}
 var offset by remember{mutableStateOf<Long?>(null)}
 var error by remember{mutableStateOf("")}
 var clock by remember{mutableLongStateOf(System.currentTimeMillis())}
 var orderId by rememberSaveable{mutableStateOf<String?>(null)}
 var orderWall by rememberSaveable{mutableLongStateOf(0L)}
 var ack by remember{mutableStateOf<DataSnapshot?>(null)}
 var orderError by remember{mutableStateOf("")}
 var confirm by remember{mutableStateOf(false)}
 val now=clock+(offset?:0L)
 fun linkAt(at:Long)=telemetryState(firebaseOnline,offset!=null,at,irrigation.ms("recibidoEn"),irrigation.truth("vigente")&&irrigation.index()!=null)
 fun availabilityAt(at:Long)=manualAvailability(linkAt(at),at,manual.ms("recibidoEn"),manual.truth("ready"),
  irrigation.truth("tanqueOK"),irrigation.field("riego")!="0",irrigation.field("bloqueo")!="0")
 val state=linkAt(now)
 val availability=availabilityAt(now)
 val ready=availability==ManualAvailability.READY
 val phase=ack.field("estado")
 val settled=phase in setOf("TERMINADA","RECHAZADA","SIN_CONFIRMACION")
 val timedOut=orderId!=null&&!settled&&(clock-orderWall>=20_000L)
 fun requestDose(){
  val intent=System.currentTimeMillis()+(offset?:0L)
  val blocked=availabilityAt(intent)
  if(blocked!=ManualAvailability.READY){orderError=blocked.explanation();return}
  if(orderId!=null)return
  val r=database.getReference("aquacontrol/ordenes").push()
  val id=r.key?:return
  orderId=id;orderWall=System.currentTimeMillis();ack=null;orderError=""
  r.setValue(mapOf("op" to "R","creadaEn" to ServerValue.TIMESTAMP,"intentAt" to intent))
   .addOnFailureListener{if(orderId==id){orderId=null;orderError="Firebase no aceptó la solicitud. Revisa tu conexión y permisos."}}
 }
 LaunchedEffect(signed){if(signed)while(true){clock=System.currentTimeMillis();kotlinx.coroutines.delay(500)}}
 DisposableEffect(signed){
  if(!signed){
   soil=null;irrigation=null;manual=null;lastValid=null;firebaseOnline=false;offset=null;error=""
   orderId=null;ack=null;orderError="";confirm=false;onDispose{}
  }else{
   val actual=database.getReference("aquacontrol/actual")
   val live=database.getReference(".info/connected")
   val skew=database.getReference(".info/serverTimeOffset")
   val a=actual.observe({s->
    soil=s.child("sueloObservado");irrigation=s.child("riego");manual=s.child("manual")
    val current=irrigation
    if(current.truth("vigente")&&current.index()!=null&&
       (current.ms("recibidoEn")?:0L)>(lastValid.ms("recibidoEn")?:0L))lastValid=current
    error="";clock=System.currentTimeMillis()
   },{error="No se pudo leer la telemetría de Firebase."})
   val c=live.observe({s->firebaseOnline=s.getValue(Boolean::class.java)==true;clock=System.currentTimeMillis()},
      {firebaseOnline=false})
   val k=skew.observe({s->offset=(s.value as? Number)?.toLong();clock=System.currentTimeMillis()},
      {offset=null})
   onDispose{actual.removeEventListener(a);live.removeEventListener(c);skew.removeEventListener(k)}
  }
 }
 DisposableEffect(signed,orderId){
  val id=orderId
  if(!signed||id==null)onDispose{} else {
   val ref=database.getReference("aquacontrol/ordenes").child(id)
   val l=ref.observe({ack=it},{orderError="Sin acceso a la confirmación de la orden."})
   onDispose{ref.removeEventListener(l)}
  }
 }
 if(signed&&confirm)AlertDialog(
  onDismissRequest={confirm=false},
  title={Text("Riego manual simulado")},
  text={Text("Enviar una sola dosis simulada de 0,100 L. El nodo B puede rechazarla si cambia alguna condición.")},
  confirmButton={TextButton(onClick={confirm=false;requestDose()},enabled=ready&&orderId==null){Text("Enviar dosis")}},
  dismissButton={TextButton(onClick={confirm=false}){Text("Cancelar")}}
 )
 Surface(Modifier.fillMaxSize(),color=Bg){Column(Modifier.fillMaxSize().safeDrawingPadding()){
 if(!signed) Login(
  onLogin={email,password,done->
   auth.signInWithEmailAndPassword(email,password).addOnCompleteListener{
    done(if(it.isSuccessful) "" else "No se pudo iniciar sesión. Revisa tus datos y tu conexión.")
   }
  },
  onGoogle={done->
   val clientId=googleClientId
   if(clientId==null)done("Acceso con Google pendiente de configurar en Firebase.")
   else scope.launch {
    try {
     val option=GetSignInWithGoogleOption.Builder(clientId).build()
     val request=GetCredentialRequest.Builder().addCredentialOption(option).build()
     val credential=credentials.getCredential(context,request).credential
     if(credential !is CustomCredential ||
        credential.type!=GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL){
      done("No se recibió una credencial válida de Google.")
     } else {
      val token=GoogleIdTokenCredential.createFrom(credential.data).idToken
      auth.signInWithCredential(GoogleAuthProvider.getCredential(token,null)).addOnCompleteListener{
       done(if(it.isSuccessful) "" else "Firebase no pudo iniciar sesión con Google. Revisa la cuenta y la conexión.")
      }
     }
    } catch(_:GetCredentialCancellationException){
     done("")
    } catch(_:NoCredentialException){
     done("No hay una cuenta de Google disponible en este dispositivo.")
    } catch(_:GetCredentialException){
     done("No se pudo abrir el acceso con Google. Revisa Google Play y la conexión.")
    } catch(_:GoogleIdTokenParsingException){
     done("No se pudo verificar la credencial de Google.")
    }
   }
  }
 ) else {
 Row(Modifier.fillMaxWidth().background(Color.White).padding(22.dp,18.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){Tag(if(state==LinkState.VALID)"DATOS EN VIVO" else "SUPERVISIÓN",if(state==LinkState.VALID)Green else Muted);Txt(if(page=="Control")"Control de riego" else page,24,bold=true)};OutlinedIconButton(onClick={
  auth.signOut()
  scope.launch{try{credentials.clearCredentialState(ClearCredentialStateRequest())}catch(_:ClearCredentialException){}}
 },shape=RoundedCornerShape(13.dp)){Glyph(R.drawable.aq_logout)}}
 Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
 if(error.isNotEmpty())Panel{Txt("Firebase: $error",12,Red)}
 when(page){
  "Inicio"->Home(soil,irrigation,lastValid,now,state)
  "Control"->Control(irrigation,now,state,availability,orderId,phase,ack.field("motivo"),timedOut,orderError,
   onDose={confirm=true},onClear={orderId=null;ack=null;orderError=""})
  "Alertas"->Alerts(irrigation,state)
  "Historial"->History()
 }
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
private fun DataSnapshot?.ms(key:String)=(this?.child(key)?.value as? Number)?.toLong()
private fun DataSnapshot?.truth(key:String)=this.field(key) in setOf("1","true")
private fun DataSnapshot?.index()=this.field("indice")?.toIntOrNull()?.takeIf{it in 0..100}
private fun DatabaseReference.observe(updated:(DataSnapshot)->Unit,failed:()->Unit):ValueEventListener =
 addValueEventListener(object:ValueEventListener{
  override fun onDataChange(snapshot:DataSnapshot){updated(snapshot)}
  override fun onCancelled(error:DatabaseError){failed()}
 })
private fun LinkState.badge()=when(this){
 LinkState.FIREBASE_OFFLINE->"Firebase sin conexión"
 LinkState.SYNCING->"Sincronizando reloj"
 LinkState.WAITING_B->"Esperando primer informe"
 LinkState.STALE_B->"Nodo B sin informe reciente"
 LinkState.STALE_SOIL->"Suelo no vigente"
 LinkState.VALID->"Lectura vigente"
}
private fun LinkState.hasRecentB()=this in setOf(LinkState.VALID,LinkState.STALE_SOIL)
private fun since(now:Long, stamp:Long?):String = when {
 stamp==null||stamp<=0 -> "Sin registro"
 now<stamp -> "Hora pendiente de sincronizar"
 now-stamp<60_000 -> "Hace ${(now-stamp)/1000} s"
 else -> "Hace ${(now-stamp)/60_000} min"
}
@Composable private fun Login(
 onLogin:(String,String,(String)->Unit)->Unit,
 onGoogle:((String)->Unit)->Unit
){
 var email by rememberSaveable{mutableStateOf("")};var pass by remember{mutableStateOf("")};var show by rememberSaveable{mutableStateOf(false)};var message by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)}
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
 OutlinedButton(
  onClick={busy=true;message="";onGoogle{message=it;busy=false}},
  enabled=!busy,
  shape=RoundedCornerShape(12.dp),
  modifier=Modifier.fillMaxWidth().height(48.dp)
 ){Txt("Continuar con Google",13,Ink,true)}
 }
 if(message.isNotEmpty())Txt(message,12,Red)
 }
}
@Composable private fun Home(soil:DataSnapshot?, b:DataSnapshot?, last:DataSnapshot?, now:Long,state:LinkState){
 val fresh=state==LinkState.VALID
 val index=displayedIndex(state,b.index(),last.index())
 Panel{
  Txt("Zona de cultivo 01",20,bold=true)
  Tag(state.badge(),if(fresh)Green else Red)
  Txt("Sensor de suelo · SENSOR-01",11,Muted)
 }
 Panel{
  Txt("Índice relativo de humedad",12,Muted)
  Txt(index?.let{"$it /100"}?:"- /100",30,bold=true)
  if(index!=null)Txt(if(fresh)"Validado por nodo B" else "Última lectura validada · no vigente",11,Muted)
  if(index!=null)Box(Modifier.fillMaxWidth().height(6.dp).background(Line,RoundedCornerShape(6.dp))){
   Box(Modifier.fillMaxWidth(index/100f).fillMaxHeight().background(if(fresh)Green else Muted))
  }
 }
 if(b?.exists()==true)Panel{
  Txt(if(state.hasRecentB())"Último estado informado por Riego" else "Último estado guardado · no vigente",12,bold=true)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
   Mini("Tanque",when(b.field("tanqueOK")){"1"->"Disponible";"0"->"Vacío";else->"Sin datos"},R.drawable.aq_tank,Modifier.weight(1f))
   Mini("Salida",when(b.field("riego")){"1"->"Activa";"0"->"Detenida";else->"Sin datos"},R.drawable.aq_pump,Modifier.weight(1f))
  }
  Txt("Dosis simulada: ${b.field("dosis_sim")?:"-"} L",12)
  Txt("Acumulado simulado: ${b.field("total_sim")?:"-"} L",12)
  Txt("Duración de dosis: ${b.field("duracion_dosis_s")?:"-"} s",12)
  Txt("Informe B: ${since(now,b.ms("recibidoEn"))}",11,Muted)
 }
 if(soil.index()!=null)Panel{
  Txt("Sensor A: ${soil.index()} /100",13,bold=true)
  Txt("${since(now,soil.ms("recibidaEn"))} · observación, no habilita el riego",11,Muted)
 }
}
private fun ManualAvailability.explanation()=when(this){
 ManualAvailability.READY->"Riego manual disponible."
 ManualAvailability.FIREBASE_OFFLINE->"Sin conexión con Firebase. No se puede enviar una dosis."
 ManualAvailability.SYNCING->"Sincronizando el reloj. Espera antes de enviar una dosis."
 ManualAvailability.WAITING_B->"Todavía no llega un informe del nodo B."
 ManualAvailability.NODE_REPORT_STALE->"El informe del nodo B venció. Verifica que B siga ejecutándose y que el puente esté activo."
 ManualAvailability.SOIL_STALE->"Riego recibe informes, pero no tiene una lectura vigente del suelo."
 ManualAvailability.PROTECTED->"Protección del nodo B activada. Revisa la causa antes de rearmarlo."
 ManualAvailability.PUMPING->"Hay una dosis en curso. Espera a que termine."
 ManualAvailability.TANK_EMPTY->"El tanque no está disponible."
 ManualAvailability.LINK_NOT_PAIRED->"La lectura es vigente, pero falta el enlace de control. Inicia el puente en modo manual y empareja el nodo B."
 ManualAvailability.LINK_STALE->"La lectura es vigente, pero venció el enlace manual. Revisa el puente en modo manual y su emparejamiento."
 ManualAvailability.NODE_NOT_READY->"El enlace manual está activo, pero el nodo B todavía no autoriza una dosis."
}

private fun DataSnapshot?.metric(key:String, digits:Int):String =
 this.field(key)?.toDoubleOrNull()?.takeIf{it.isFinite()&&it>=0}
  ?.let{String.format(java.util.Locale.forLanguageTag("es-CL"),"%.${digits}f",it)} ?: "—"

@Composable private fun Control(
 b:DataSnapshot?,now:Long,state:LinkState,availability:ManualAvailability,orderId:String?,phase:String?,reason:String?,
 timedOut:Boolean,orderError:String,onDose:()->Unit,onClear:()->Unit
){
 val end=phase in setOf("TERMINADA","RECHAZADA","SIN_CONFIRMACION")
 Panel{
  Txt("Estado del sistema",20,bold=true)
  Tag(state.badge(),if(state==LinkState.VALID)Green else Red)
  if(b?.exists()==true){
   Txt((if(state.hasRecentB()) "" else "Último estado: ")+(b.field("estado")?:"Sin datos"),14,bold=true)
   Txt("Informe B: ${since(now,b.ms("recibidoEn"))}",11,Muted)
  }
 }
 Panel{
  Txt("Riego manual simulado",17,bold=true)
  Txt("Una pulsación solicita una dosis de 0,100 L. El nodo B decide si puede ejecutarla.",12,Muted)
  if(availability!=ManualAvailability.READY)Txt(availability.explanation(),12,Red)
  Button(onClick=onDose,enabled=availability==ManualAvailability.READY&&orderId==null,modifier=Modifier.fillMaxWidth()){Text("Solicitar dosis manual")}
  if(orderId!=null){
   val status=when(phase){
    "ENVIADA"->"Enviada al nodo; falta confirmación"
    "EJECUTADA"->"El nodo B confirmó el inicio"
    "TERMINADA"->"El nodo B confirmó el término"
    "RECHAZADA"->"Orden rechazada"
    "SIN_CONFIRMACION"->"Sin confirmación: resultado desconocido"
    else->if(timedOut)"Sin confirmación: resultado desconocido" else "Solicitud registrada; esperando al puente"
   }
   Txt(status,13,if(timedOut||phase=="RECHAZADA"||phase=="SIN_CONFIRMACION")Red else Ink,true)
   if(!reason.isNullOrBlank())Txt(reason.replace('_',' '),11,Muted)
   if(timedOut||phase=="SIN_CONFIRMACION")Txt("Verifica la salida del nodo B antes de solicitar otra dosis.",11,Red)
   if(end||timedOut)OutlinedButton(onClick=onClear){Text("Cerrar seguimiento")}
  }
  if(orderError.isNotEmpty())Txt(orderError,11,Red)
 }
 if(b?.exists()==true)Panel{
  Txt("Consumo de agua simulado",17,bold=true)
  Txt(if(state.hasRecentB()) "Datos del informe reciente del nodo B." else "Último informe · no vigente.",11,Muted)
  when(b.field("modo")?.uppercase()){
   "AUTO","AUTOMATICO"->Txt("Modo del nodo B: automático",12)
   "MANUAL"->Txt("Modo del nodo B: manual",12)
  }
  Txt("Dosis: ${b.metric("dosis_sim",3)} L",13)
  Txt("Acumulado desde el arranque del nodo: ${b.metric("total_sim",3)} L",13)
  Txt("Duración de la dosis: ${b.metric("duracion_dosis_s",1)} s",12,Muted)
 }
}
@Composable private fun Alerts(irrigation:DataSnapshot?,link:LinkState){
 val online=link.hasRecentB()
 val state=if(online)irrigation.field("estado")?:"Sin datos" else link.badge()
 Panel{Txt("Estado actual",18,bold=true);Txt(state,14,if(link==LinkState.VALID)Green else Red,true)}
 if(link!=LinkState.VALID)Panel{Glyph(R.drawable.aq_warning);Txt("Riego manual no disponible",13,Red,true);Txt("El nodo B no debe iniciar una dosis con datos vencidos.",11,Muted)}
 if(online&&irrigation.truth("bloqueo"))Panel{Txt("Protección activada: $state",14,Red,true);Txt("Comprueba la causa antes de rearmar en el nodo B.",11,Muted)}
}
@Composable private fun History(){Panel{Txt("Historial",20,bold=true);Txt("Aún no hay historial sincronizado en esta versión. El estado actual y las mediciones provienen de Firebase en tiempo real.",12,Muted)}}
@Composable private fun Mini(label:String,value:String,icon:Int,modifier:Modifier){Surface(modifier,color=Color.White,shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,Line)){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Box(Modifier.background(Soft,RoundedCornerShape(10.dp)).padding(8.dp)){Glyph(icon,19)};Column{Txt(label,9,Muted);Txt(value,11,bold=true)}}}}
@Composable private fun Segments(items:List<String>,selected:String,onSelect:(String)->Unit){Row(Modifier.fillMaxWidth().background(Color(0xFFEDF2F0),RoundedCornerShape(10.dp)).padding(3.dp)){items.forEach{item->Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if(item==selected)Color.White else Color.Transparent).clickable{onSelect(item)}.padding(vertical=10.dp),contentAlignment=Alignment.Center){Txt(item,10,if(item==selected)Green else Muted,item==selected)}}}}
