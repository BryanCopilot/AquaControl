#pragma once
#include <stdint.h>
#include <string.h>
// Valores de demostracion, no recomendaciones agronomicas.
struct Control {
  bool pump=false, automatic=false, blocked=false, waiting=false, demand=false;
  float dose=0, session=0, total=0;
  uint32_t started=0,lastFlow=0,waitAt=0,endedMs=0;
  uint32_t duration(uint32_t now) const {return pump ? now-started : endedMs;}
  const char* reason="DETENIDO";
  void stop(const char* why,bool fault=false) {
    // Duracion final se captura por tick o por el llamador antes de detener.
    pump=false; waiting=false;
    if(!blocked) reason=why;
    blocked=blocked||fault;
  }
  void command(char op,uint32_t now,bool fresh,bool water) {
    if(pump)endedMs=now-started;
    if(op=='S'){automatic=false;demand=false;stop("PARADA_MANUAL");return;}
    if(op=='X') {
      if(pump || !water || !fresh) return;
      blocked=false;automatic=false;waiting=false;demand=false;session=0;
      reason="REARMADO";return;
    }
    if(blocked || !fresh || !water || pump || waiting)return;
    if(op=='A'){automatic=true;session=0;reason="AUTO";return;}
    if(op=='R'){automatic=false;session=0;begin(now);}
  }
  void begin(uint32_t now){pump=true;waiting=false;dose=0;endedMs=0;started=lastFlow=now;reason="REGANDO_SIMULADO";}
  void tick(uint32_t now,int humidity,bool fresh,bool water,uint32_t pulses){
    if(pump)endedMs=now-started;
    if(pump && pulses){float v=pulses/450.0f;dose+=v;session+=v;total+=v;lastFlow=now;}
    if(!water){stop("TANQUE_VACIO",true);return;}
    if(!fresh){if(pump||waiting)stop("DATOS_VENCIDOS",true);else if(!blocked)reason="ESPERA_SUELO";return;}
    if(blocked)return;
    if(humidity>=55)demand=false;else if(humidity<35)demand=true;
    if(pump){
      if(now-lastFlow>=3000){stop("SIN_CAUDAL",true);return;}
      if(session>=0.50f){stop("LIMITE_SESION",true);return;}
      if(now-started>=10000){stop("LIMITE_TIEMPO",true);return;}
      if((automatic && humidity>=55) || dose>=0.10f){
        pump=false;reason=humidity>=55&&automatic?"HUMEDAD_SUFICIENTE":"DOSIS_COMPLETA";
        if(automatic){waiting=true;waitAt=now;reason="ESPERA_ABSORCION";}
        return;
      }
    }
    if(waiting){if(now-waitAt<5000)return;waiting=false;}
    if(!pump && automatic){
      if(demand){begin(now);}
      else {session=0;reason=humidity>=55?"HUMEDAD_SUFICIENTE":"HUMEDAD_INTERMEDIA";}
    }
  }
};
