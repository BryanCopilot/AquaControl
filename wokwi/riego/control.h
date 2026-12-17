#pragma once
#include <stdint.h>
#include <string.h>

// Parámetros del banco simulado, no recomendaciones agronómicas.
struct Control {
  static constexpr int DRY_BELOW=35, WET_AT=55;
  static constexpr float DOSE_TARGET_L=0.10f, SESSION_LIMIT_L=0.50f;
  static constexpr float PULSES_PER_L=450.0f;
  bool pump=false, automatic=false, blocked=false, waiting=false, demand=false;
  bool episodeServed=false;
  float dose=0, session=0, total=0;
  uint32_t dosePulses=0;
  uint32_t started=0,lastFlow=0,endedMs=0;
  uint32_t duration(uint32_t now) const {return pump ? now-started : endedMs;}
  const char* reason="DETENIDO";
  void stop(const char* why,bool fault=false) {
    pump=false; waiting=false;
    if(!blocked) reason=why;
    blocked=blocked||fault;
  }
  void command(char op,uint32_t now,bool fresh,bool water) {
    if(pump)endedMs=now-started;
    if(op=='S'){automatic=false;demand=false;stop("PARADA_MANUAL");return;}
    if(op=='X') {
      if(pump || !water || !fresh) return;
      // Rearmar una falla no equivale a un episodio húmedo.
      blocked=false;automatic=false;waiting=false;demand=false;session=0;
      reason="REARMADO";return;
    }
    if(blocked || !fresh || !water || pump || waiting)return;
    if(op=='A'){
      if(!automatic){automatic=true;session=0;reason="AUTO_LISTO";}
      return;
    }
    if(op=='R'){automatic=false;session=0;begin(now);}
  }
  void begin(uint32_t now){pump=true;waiting=false;dose=0;dosePulses=0;endedMs=0;started=lastFlow=now;reason="REGANDO_SIMULADO";}
  void tick(uint32_t now,int humidity,bool fresh,bool water,uint32_t pulses){
    if(pump)endedMs=now-started;
    if(pump && pulses){
      // Mantener el volumen por dosis a partir del número entero de pulsos.
      dosePulses+=pulses;dose=dosePulses/PULSES_PER_L;
      float v=pulses/PULSES_PER_L;session+=v;total+=v;lastFlow=now;
    }
    if(!water){stop("TANQUE_VACIO",true);return;}
    if(!fresh){
      // Incluso en reposo, el modo automático no puede reactivarse tras un corte.
      if(automatic||pump||waiting)stop("DATOS_VENCIDOS",true);
      else if(!blocked)reason="ESPERA_SUELO";
      return;
    }
    if(blocked)return;
    if(humidity>=WET_AT){demand=false;episodeServed=false;}
    else if(humidity<DRY_BELOW)demand=true;
    if(pump){
      if(now-lastFlow>=3000){stop("SIN_CAUDAL",true);return;}
      if(session>=SESSION_LIMIT_L){stop("LIMITE_SESION",true);return;}
      if(now-started>=10000){stop("LIMITE_TIEMPO",true);return;}
      if(automatic && humidity>=WET_AT){stop("HUMEDAD_SUFICIENTE");return;}
      if(dose>=DOSE_TARGET_L){stop("DOSIS_COMPLETA");return;}
    }
    if(!pump && automatic){
      if(demand && !episodeServed){episodeServed=true;begin(now);}
      else if(episodeServed)reason="ESPERA_HUMECTACION";
      else reason=humidity>=WET_AT?"HUMEDAD_SUFICIENTE":"AUTO_LISTO";
    }else if(!pump && !automatic && strcmp(reason,"ESPERA_SUELO")==0){
      reason="DETENIDO";
    }
  }
};
