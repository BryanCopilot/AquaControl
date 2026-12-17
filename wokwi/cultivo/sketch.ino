#include <Arduino.h>
#include <WiFi.h>
#include <PubSubClient.h>
// SOLO simulacion: broker publico SIN TLS. No usar para una bomba real.
const char* BROKER="broker.hivemq.com";
const char* BASE="aquacontrol/bryan/ensayo03/481774607976396801"; // mismo valor en B
const int SOIL=34,DRY_LED=23,ON_BTN=18,OFF_BTN=19;
WiFiClient net; PubSubClient mqtt(net);
String soilTopic=String(BASE)+"/suelo",cmdTopic=String(BASE)+"/orden",stateTopic=String(BASE)+"/estado";
uint32_t bootId,seq=0,cmdId=0,lastRead=0,lastSend=0,retryAt=0;
int adc=0,indexSoil=100;bool dry=false;
bool onRaw=false,offRaw=false,onStable=false,offStable=false;
uint32_t onChanged=0,offChanged=0;
// El reloj de Riego determina el plazo de cada solicitud de muestra.
unsigned long receiverSession=0, challenge=0;
char lastOrder[120]={};
bool telemetry=true;
int measure(){
  long sum=0;
  for(int i=0;i<8;i++) sum+=analogRead(SOIL);
  adc=sum/8;
  return constrain(adc*100L/4095,0L,100L);
}
void publishSample(){
  if(!telemetry || !receiverSession || !mqtt.connected())return;
  char sample[100];
  indexSoil=measure();
  snprintf(sample,sizeof(sample),"%lu,%lu,%lu,%lu,%d",receiverSession,challenge,(unsigned long)bootId,(unsigned long)++seq,indexSoil);
  mqtt.publish(soilTopic.c_str(),sample,false);
}
void received(char* topic,byte* data,unsigned int len){
  char msg[384]; if(len>=sizeof(msg))return;
  memcpy(msg,data,len);msg[len]=0;
  unsigned long session,token;char extra;
  if(sscanf(msg,"MUESTREAR %lu %lu%c",&session,&token,&extra)==2){
    receiverSession=session;challenge=token;publishSample();return;
  }
  if (strncmp(msg, "estado=", 7) != 0) Serial.printf("RX B | %s\n", msg);
}
void command(char op){
  if(op=='P'){telemetry=!telemetry;Serial.printf("TELEMETRIA=%d\n",telemetry);return;}
  if(!mqtt.connected()||!receiverSession){Serial.println("SIN ENLACE: no enviada");return;}
  if(op=='T'){
    if(lastOrder[0])mqtt.publish(cmdTopic.c_str(),lastOrder,false);
    return;
  }
  // La muestra se adquiere justo antes de enviar la orden por la misma conexion.
  publishSample();
  snprintf(lastOrder,sizeof(lastOrder),"%lu,%lu,%lu,%lu,%c",receiverSession,challenge,(unsigned long)bootId,(unsigned long)++cmdId,op);
  bool sent=mqtt.publish(cmdTopic.c_str(),lastOrder,false);
  Serial.printf("ORDEN id=%lu op=%c envio=%d. Sin respuesta: resultado desconocido; T repite el mismo ID.\n",(unsigned long)cmdId,op,sent);
}
void button(int pin,bool& raw,bool& stable,uint32_t& changed,char op){
  bool v=digitalRead(pin)==LOW;uint32_t now=millis();
  if(v!=raw){raw=v;changed=now;}
  if(now-changed>=40&&stable!=raw){stable=raw;if(stable)command(op);}
}
void connectNetwork(){
  if(mqtt.connected()||WiFi.status()!=WL_CONNECTED||millis()-retryAt<5000)return;
  retryAt=millis();String id="A-"+String(bootId,HEX);
  if(mqtt.connect(id.c_str())){receiverSession=0;challenge=0;mqtt.subscribe(stateTopic.c_str());Serial.println("MQTT A conectado");}
  else Serial.printf("MQTT error=%d\n",mqtt.state());
}
void setup(){
  Serial.begin(115200);pinMode(SOIL,INPUT);pinMode(DRY_LED,OUTPUT);
  pinMode(ON_BTN,INPUT_PULLUP);pinMode(OFF_BTN,INPUT_PULLUP);
  analogReadResolution(12);bootId=esp_random();if(!bootId)bootId=1;
  mqtt.setServer(BROKER,1883);mqtt.setCallback(received);mqtt.setBufferSize(384);mqtt.setSocketTimeout(1);
  WiFi.setAutoReconnect(true);WiFi.begin("Wokwi-GUEST","",6);
  Serial.println("A v0.3 | P pausa/reanuda muestras; T repite mismo ID | LED=suelo seco; NO confirma bomba. Serial: R dosis, S parar, A automatico, X rearmar");
}
void loop(){
  if(millis()-lastRead>=250){
    lastRead=millis();long sum=0;for(int i=0;i<8;i++)sum+=analogRead(SOIL);
    adc=sum/8;indexSoil=constrain(adc*100L/4095,0L,100L);
    if(indexSoil<35)dry=true;else if(indexSoil>=55)dry=false;
    digitalWrite(DRY_LED,dry);Serial.printf("ADC=%d indice_relativo=%d seco=%d\n",adc,indexSoil,dry);
  }
  connectNetwork();mqtt.loop();
  // Parada tiene prioridad si ambos botones estan pulsados.
  button(OFF_BTN,offRaw,offStable,offChanged,'S');
  if(!offRaw)button(ON_BTN,onRaw,onStable,onChanged,'R');
  while(Serial.available()){char c=toupper(Serial.read());if(c=='T'||c=='P'||c=='R'||c=='S'||c=='A'||c=='X')command(c);}
  delay(2);
}
