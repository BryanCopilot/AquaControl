#include <Arduino.h>
#include <WiFi.h>
#include <PubSubClient.h>
#include "control.h"
#include <mbedtls/md.h>
#include <errno.h>
#include <stdlib.h>
// SOLO simulacion: broker publico SIN TLS. Salida representada por LED.
const char* BROKER="broker.hivemq.com";
const char* BASE="aquacontrol/bryan/ensayo03/481774607976396801";
const int PUMP=16,ALARM=22,BUZZER=21,TANK=26,FLOW=27,STOP_BTN=19,RESET_BTN=18;
WiFiClient net;PubSubClient mqtt(net);Control ctl;
String soilTopic=String(BASE)+"/suelo",cmdTopic=String(BASE)+"/orden",stateTopic=String(BASE)+"/estado";
const String manualTopic=String(BASE)+"/manual/v1",manualStatusTopic=String(BASE)+"/manual/v1/estado";
volatile uint32_t pulses=0;portMUX_TYPE mux=portMUX_INITIALIZER_UNLOCKED;
uint32_t soilBoot=0,soilSeq=0,lastSoil=0,lastCommand=0,lastTick=0,lastReport=0,retryAt=0,deviceBoot;
int humidity=100;bool hasSoil=false,resetRaw=false,resetStable=false;uint32_t resetChanged=0;
void IRAM_ATTR pulseISR(){portENTER_CRITICAL_ISR(&mux);pulses++;portEXIT_CRITICAL_ISR(&mux);}
const uint32_t MAX_AGE=6000;
unsigned long linkSession=0, ticket=0, lastPoll=0;
struct RequestTime {unsigned long id, issued;};
RequestTime requests[16]={};
struct Receipt {unsigned long boot,id;char op;char phase[18], reason[36];float liters;};
void emit(const Receipt &r,const char* phase,const char* why);
void record(Receipt &r,const char* phase,const char* why);
Receipt receipts[16]={};unsigned cursor=0;Receipt* activeDose=nullptr;
static uint8_t manualKey[16]={};
static bool manualPaired=false;
static unsigned long lastManualTicket=0,manualDoseSession=0;
static char manualDoseId[21]={};
static bool manualDose=false;
struct ManualReceipt {char id[21],phase[16],reason[36];};
static ManualReceipt* findManualReceipt(const char* id);
static ManualReceipt manualReceipts[16]={};
static unsigned manualCursor=0;
static bool capturePairing=false;
static unsigned pairingCount=0;
static uint32_t pairingStarted=0;
static char pairingInput[32]={};
void finishManualDose();
void manualReadiness();
void handleManual(byte* data,unsigned int len);
bool handleManualSerial(char raw);
bool fresh(){return mqtt.connected() && hasSoil && millis()-lastSoil<MAX_AGE;}
bool liveTicket(unsigned long id){auto &r=requests[id%16];return id && r.id==id && millis()-r.issued<MAX_AGE;}
void pollSensor(){
  if(!mqtt.connected()|| (ticket && millis()-lastPoll<750))return;
  lastPoll=millis();++ticket;requests[ticket%16]={ticket,lastPoll};
  char msg[80];snprintf(msg,sizeof(msg),"MUESTREAR %lu %lu",linkSession,ticket);
  mqtt.publish(stateTopic.c_str(),msg,false);
}
void emit(const Receipt &r,const char* phase,const char* why){
  char msg[190];snprintf(msg,sizeof(msg),"id=%lu/%lu op=%c fase=%s motivo=%s litros=%.3f",r.boot,r.id,r.op,phase,why,r.liters);
  Serial.println(msg);mqtt.publish(stateTopic.c_str(),msg,false);
}
void record(Receipt &r,const char* phase,const char* why){
  snprintf(r.phase,sizeof(r.phase),"%s",phase);snprintf(r.reason,sizeof(r.reason),"%s",why);emit(r,r.phase,r.reason);
}
void finishDose(){
  if(activeDose && !ctl.pump){activeDose->liters=ctl.dose;record(*activeDose,"TERMINADA",ctl.reason);activeDose=nullptr;}
  finishManualDose();
}

bool water(){return digitalRead(TANK)==LOW;}
void outputs(){
  digitalWrite(PUMP,ctl.pump);digitalWrite(ALARM,ctl.blocked);
  static bool sounding=false;
  if(sounding!=ctl.blocked){sounding=ctl.blocked;if(sounding)tone(BUZZER,1200);else noTone(BUZZER);}
}
void report(){
  char buf[300];snprintf(buf,sizeof(buf),"estado=%s indice=%d vigente=%d riego=%d tanqueOK=%d dosis_sim=%.3f sesion_sim=%.3f total_sim=%.3f duracion_dosis_s=%.1f bloqueo=%d modo=%s ciclo_servido=%d",
  ctl.reason,humidity,fresh(),ctl.pump,water(),ctl.dose,ctl.session,ctl.total,ctl.duration(millis())/1000.0f,ctl.blocked,ctl.automatic?"AUTO":"MANUAL",ctl.episodeServed);
  Serial.println(buf);if(mqtt.connected())mqtt.publish(stateTopic.c_str(),buf,false);
  manualReadiness();
}
void apply(char op){ctl.command(op,millis(),fresh(),water());outputs();report();}
void received(char* topic,byte* data,unsigned int len){
  if(strcmp(topic,manualTopic.c_str())==0){handleManual(data,len);return;}
  if(len>=100)return;char buf[100];memcpy(buf,data,len);buf[len]=0;
  unsigned long session,key,boot,seq;int hum;char extra,op;
  if(strcmp(topic,soilTopic.c_str())==0){
    if(sscanf(buf,"%lu,%lu,%lu,%lu,%d%c",&session,&key,&boot,&seq,&hum,&extra)!=5 || session!=linkSession || !liveTicket(key) || !boot || !seq || hum<0 || hum>100)return;
    if(soilBoot && boot!=soilBoot){ctl.stop("REINICIO_NODO_A",true);outputs();finishDose();lastCommand=0;soilSeq=0;
      // Invalidar solicitudes anteriores al cambio de emisor.
      memset(requests,0,sizeof(requests));soilBoot=boot;hasSoil=false;return;}
    if(boot==soilBoot && seq<=soilSeq)return;
    auto issued=requests[key%16].issued;
    if(hasSoil && (int32_t)(issued-lastSoil)<0)return;
    if(!fresh())Serial.printf("MUESTRA nueva seq=%lu indice=%d RTT_ms=%lu\n",seq,hum,millis()-issued);
    soilBoot=boot;soilSeq=seq;humidity=hum;hasSoil=true;lastSoil=issued;return;
  }
  if(strcmp(topic,cmdTopic.c_str()) || sscanf(buf,"%lu,%lu,%lu,%lu,%c%c",&session,&key,&boot,&seq,&op,&extra)!=5 || !boot || !seq || !strchr("RSAX",op))return;
  Receipt incoming={boot,seq,op};emit(incoming,"RECIBIDA","MQTT");
  for(auto &r:receipts)if(r.boot==boot && r.id==seq){emit(r,r.phase,r.reason);return;}
  if(session!=linkSession || boot!=soilBoot || seq<=lastCommand){emit(incoming,"SIN_EJECUTAR","SESION_O_ID_ANTERIOR");return;}
  lastCommand=seq;while(&receipts[cursor%16]==activeDose)++cursor;
  Receipt &r=receipts[cursor++%16];r=incoming;
  const char* reject=nullptr;
  if(op!='S'){
    if(!liveTicket(key) || !fresh())reject="DATOS_VENCIDOS";
    else if(!water())reject="TANQUE_VACIO";
    else if(ctl.blocked && op!='X')reject=ctl.reason;
    else if(ctl.pump || (ctl.waiting && op!='X'))reject="OCUPADO";
  }
  if(reject){record(r,"RECHAZADA",reject);return;}
  apply(op);finishDose();if(op=='R')activeDose=&r;
  record(r,"EJECUTADA",ctl.reason);
}
void connectNetwork(){
  // No iniciar una conexion potencialmente lenta durante riego o espera.
  if(ctl.pump||ctl.waiting||mqtt.connected()||WiFi.status()!=WL_CONNECTED||millis()-retryAt<5000)return;
  retryAt=millis();String id="B-"+String(deviceBoot,HEX);
  if(mqtt.connect(id.c_str())){linkSession=esp_random()|1UL;ticket=0;hasSoil=false;memset(requests,0,sizeof(requests));lastManualTicket=0;mqtt.subscribe(soilTopic.c_str());mqtt.subscribe(cmdTopic.c_str());if(manualPaired)mqtt.subscribe(manualTopic.c_str());Serial.println("MQTT B conectado");}
  else Serial.printf("MQTT error=%d\n",mqtt.state());
}
void setup(){
  Serial.begin(115200);deviceBoot=esp_random();
  digitalWrite(PUMP,LOW);pinMode(PUMP,OUTPUT);pinMode(ALARM,OUTPUT);pinMode(BUZZER,OUTPUT);
  pinMode(TANK,INPUT_PULLUP);pinMode(FLOW,INPUT_PULLDOWN);pinMode(STOP_BTN,INPUT_PULLUP);pinMode(RESET_BTN,INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(FLOW),pulseISR,RISING);
  mqtt.setServer(BROKER,1883);mqtt.setCallback(received);mqtt.setBufferSize(384);mqtt.setSocketTimeout(1);
  WiFi.setAutoReconnect(true);WiFi.begin("Wokwi-GUEST","",6);
  Serial.println("B v0.5 SOLO SIMULACION | R dosis, S parar, A auto dosis unica, X rearmar. 15Hz=2L/min SIMULADOS");
}
void loop(){
  uint32_t now=millis();
  if(digitalRead(STOP_BTN)==LOW){ctl.command('S',now,fresh(),water());outputs();}
  bool r=digitalRead(RESET_BTN)==LOW;
  if(r!=resetRaw){resetRaw=r;resetChanged=now;}
  if(now-resetChanged>=40&&resetStable!=resetRaw){resetStable=resetRaw;if(r)apply('X');}
  if(capturePairing && millis()-pairingStarted>=8000){
    capturePairing=false;pairingCount=0;memset(pairingInput,0,sizeof(pairingInput));
  }
  while(Serial.available()){
    char raw=(char)Serial.read();if(handleManualSerial(raw))continue;
    char c=toupper((unsigned char)raw);if(c=='R'||c=='S'||c=='A'||c=='X')apply(c);
  }
  now=millis(); // la consola pudo iniciar una dosis despues de la primera lectura del reloj.
  if(now-lastTick>=20){
    lastTick=now;portENTER_CRITICAL(&mux);uint32_t n=pulses;pulses=0;portEXIT_CRITICAL(&mux);
    ctl.tick(now,humidity,fresh(),water(),n);outputs();finishDose();
  }
  connectNetwork();mqtt.loop();pollSensor();finishDose();
  // Reaplicar parada local despues de cualquier comando remoto.
  if(digitalRead(STOP_BTN)==LOW){ctl.command('S',millis(),fresh(),water());outputs();}
  if(millis()-lastReport>=1000){lastReport=millis();report();}
  delay(2);
}


// Paired phone orders are enabled only on the Wokwi LED bench.
// No secret is stored in the sketch, sent over MQTT, or printed.
static int hexNibble(char c){
  if(c>='0' && c<='9')return c-'0';
  if(c>='a' && c<='f')return c-'a'+10;
  return -1;
}
static bool computeManualMac(const char* payload,uint8_t (&digest)[32]){
  const mbedtls_md_info_t* info=mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
  return info && mbedtls_md_hmac(info,manualKey,sizeof(manualKey),
    reinterpret_cast<const unsigned char*>(payload),strlen(payload),digest)==0;
}
static bool verifyManualMac(const char* payload,const char* tag){
  if(strlen(tag)!=64)return false;
  uint8_t digest[32];if(!computeManualMac(payload,digest))return false;
  unsigned diff=0;
  for(unsigned i=0;i<32;i++){
    int a=hexNibble(tag[i*2]),b=hexNibble(tag[i*2+1]);
    unsigned received=(a<0 || b<0)?256U:unsigned(a*16+b);
    diff|=received ^ digest[i];
  }
  return diff==0;
}
static void publishManual(const char* body){
  if(!manualPaired || !mqtt.connected())return;
  uint8_t mac[32];if(!computeManualMac(body,mac))return;
  char hex[65];
  for(unsigned i=0;i<32;i++){static const char h[]="0123456789abcdef";hex[i*2]=h[mac[i]>>4];hex[i*2+1]=h[mac[i]&15];}
  hex[64]=0;char packet[220];
  int n=snprintf(packet,sizeof(packet),"%s|%s",body,hex);
  if(n>0 && size_t(n)<sizeof(packet))mqtt.publish(manualStatusTopic.c_str(),packet,false);
}
static bool safeManual(){
  return manualPaired && mqtt.connected() && fresh() && water() &&
        digitalRead(STOP_BTN)==HIGH && !ctl.blocked && !ctl.pump && !ctl.waiting;
}
void manualReadiness(){
  if(!manualPaired || !linkSession || !ticket || !mqtt.connected())return;
  char body[90];snprintf(body,sizeof(body),"P|%lu|%lu|%d",linkSession,ticket,
                        safeManual() && liveTicket(ticket) && ticket>lastManualTicket?1:0);
  publishManual(body);
}
static void manualAck(unsigned long session,const char* id,const char* phase,const char* reason){
  char body[125];snprintf(body,sizeof(body),"K|%lu|%s|%s|%s",session,id,phase,reason);
  publishManual(body);
}
static ManualReceipt* findManualReceipt(const char* id){
  for(auto &r:manualReceipts)if(!strcmp(id,r.id))return &r;
  return nullptr;
}
static void rememberManual(const char* id,const char* phase,const char* reason){
  ManualReceipt* r=findManualReceipt(id);
  if(!r)r=&manualReceipts[manualCursor++%16];
  snprintf(r->id,sizeof(r->id),"%s",id);
  snprintf(r->phase,sizeof(r->phase),"%s",phase);
  snprintf(r->reason,sizeof(r->reason),"%s",reason);
}
void finishManualDose(){
  if(!manualDose || ctl.pump)return;
  rememberManual(manualDoseId,"TERMINADA",ctl.reason);
  manualAck(manualDoseSession,manualDoseId,"TERMINADA",ctl.reason);
  manualDose=false;manualDoseId[0]=0;
}
static bool parseManualNumber(const char* begin,const char** end,unsigned long &value){
  if(*begin<'0'||*begin>'9')return false;
  errno=0;char* next;value=strtoul(begin,&next,10);
  if(errno || next-begin>10 || *next!='|' || value==0)return false;
  *end=next+1;return true;
}
void handleManual(byte* data,unsigned int len){
  if(!manualPaired || len<91 || len>=128 || memchr(data,0,len))return;
  char line[128];memcpy(line,data,len);line[len]=0;
  char* delim=strrchr(line,'|');if(!delim)return;
  *delim=0;if(!verifyManualMac(line,delim+1))return;
  if(line[0]!='R'||line[1]!='|')return;
  const char* next=line+2;unsigned long session,selectedTicket;
  if(!parseManualNumber(next,&next,session)||!parseManualNumber(next,&next,selectedTicket))return;
  if(strlen(next)!=20)return;
  for(unsigned i=0;i<20;i++){
    char c=next[i];if(!((c>='0'&&c<='9')||(c>='A'&&c<='Z')||(c>='a'&&c<='z')||c=='-'||c=='_'))return;
  }
  if(session!=linkSession)return;
  if(auto* r=findManualReceipt(next)){manualAck(session,next,r->phase,r->reason);return;}
  const char* reject=nullptr;
  if(!liveTicket(selectedTicket)||!fresh())reject="DATOS_VENCIDOS";
  else if(selectedTicket<=lastManualTicket)reject="TICKET_YA_USADO";
  else if(digitalRead(STOP_BTN)==LOW)reject="PARADA_MANUAL";
  else if(!water())reject="TANQUE_VACIO";
  else if(ctl.blocked)reject=ctl.reason;
  else if(ctl.pump||ctl.waiting||manualDose)reject="OCUPADO";
  if(reject){
    rememberManual(next,"RECHAZADA",reject);manualAck(session,next,"RECHAZADA",reject);return;
  }
  // Consume the ticket before calling the same interlocked local controller.
  lastManualTicket=selectedTicket;
  ctl.command('R',millis(),fresh(),water());outputs();
  if(!ctl.pump){
    rememberManual(next,"RECHAZADA","NO_INICIADO");manualAck(session,next,"RECHAZADA","NO_INICIADO");return;
  }
  manualDose=true;manualDoseSession=session;snprintf(manualDoseId,sizeof(manualDoseId),"%s",next);
  rememberManual(next,"EJECUTADA",ctl.reason);manualAck(session,next,"EJECUTADA",ctl.reason);
  report();
}
bool handleManualSerial(char raw){
  if(!capturePairing){
    if(raw!='#')return false;
    capturePairing=true;pairingCount=0;pairingStarted=millis();memset(pairingInput,0,sizeof(pairingInput));return true;
  }
  if(raw=='\r')return true;
  if(raw!='\n'){
    if(pairingCount<sizeof(pairingInput))pairingInput[pairingCount++]=raw;
    else pairingCount=sizeof(pairingInput)+1;
    return true;
  }
  capturePairing=false;
  uint8_t candidate[16]={};
  bool valid=!manualPaired && !ctl.pump && pairingCount==sizeof(pairingInput);
  unsigned nonzero=0;
  for(unsigned i=0;i<16&&valid;i++){
    const int a=hexNibble(pairingInput[i*2]),b=hexNibble(pairingInput[i*2+1]);
    if(a<0||b<0)valid=false;
    else {candidate[i]=(uint8_t)(a*16+b);nonzero|=candidate[i];}
  }
  if(valid && nonzero){
    memcpy(manualKey,candidate,sizeof(candidate));manualPaired=true;
    if(mqtt.connected())mqtt.subscribe(manualTopic.c_str());
    Serial.println("CONTROL MANUAL EMPAREJADO | SOLO SIMULACION");
    manualReadiness();
  }
  memset(candidate,0,sizeof(candidate));memset(pairingInput,0,sizeof(pairingInput));pairingCount=0;
  return true;
}
