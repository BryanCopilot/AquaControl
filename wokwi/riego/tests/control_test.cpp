#include "control.h"
#include <cassert>
#include <cstring>
#include <cmath>
#include <cstdio>

static bool near(float a,float b){return std::fabs(a-b)<0.0001f;}
static void dose(Control& c,uint32_t start,int humidity){
  for(unsigned n=1;n<=45;++n)c.tick(start+n*67,humidity,true,true,1);
  assert(!c.pump&&near(c.dose,0.100f));
}
int main(){
  Control a;
  a.tick(0,10,true,true,0); assert(!a.pump);
  a.command('A',100,true,true);
  a.tick(101,59,true,true,0); assert(!a.pump);
  a.tick(200,34,true,true,0); assert(a.pump && a.episodeServed);
  dose(a,200,34); assert(near(a.total,0.100f));
  for(unsigned i=3500;i<20000;i+=20) a.tick(i,34,true,true,20);
  assert(!a.pump&&near(a.total,0.100f));
  a.tick(20100,54,true,true,0); assert(!a.pump);
  a.tick(20200,55,true,true,0); assert(!a.episodeServed);
  a.tick(20300,35,true,true,0); assert(!a.pump);
  a.tick(20400,34,true,true,0); assert(a.pump && a.episodeServed);
  dose(a,20400,34); assert(near(a.total,0.200f));

  Control b;
  b.command('A',10,true,true); b.tick(20,25,true,true,0);
  b.tick(50,25,true,true,1); b.tick(60,25,false,true,0);
  assert(!b.pump&&b.blocked&&!std::strcmp(b.reason,"DATOS_VENCIDOS"));
  b.tick(70,25,true,true,0); assert(!b.pump);
  b.command('X',80,true,true); b.command('A',90,true,true); b.tick(100,25,true,true,0);
  assert(!b.pump&&b.episodeServed);
  b.tick(110,60,true,true,0); b.tick(120,25,true,true,0); assert(b.pump);

  Control c;
  c.command('A',10,true,true); c.tick(20,65,true,true,0);
  c.tick(30,65,false,true,0); assert(c.blocked&&!c.pump);
  c.tick(40,25,true,true,0); assert(!c.pump);
  c.command('X',50,true,true); assert(!c.automatic); c.tick(60,25,true,true,0); assert(!c.pump);

  Control d;
  d.command('R',100,true,true); assert(d.pump&&!d.automatic); dose(d,100,90);
  assert(near(d.total,0.100f)&&!std::strcmp(d.reason,"DOSIS_COMPLETA"));
  d.command('R',3200,true,true); d.tick(6201,90,true,true,0);
  assert(!d.pump&&d.blocked&&!std::strcmp(d.reason,"SIN_CAUDAL"));

  Control e;
  e.command('A',100,true,true); e.tick(101,25,true,true,0);
  e.tick(121,25,true,false,0); assert(!e.pump&&e.blocked&&!std::strcmp(e.reason,"TANQUE_VACIO"));

  Control f;
  f.command('A',100,true,true); f.tick(101,25,true,true,0);
  f.command('S',400,true,true); assert(!f.pump&&!f.automatic);
  f.command('A',500,true,true); f.tick(501,23,true,true,0); assert(!f.pump && f.episodeServed);

  Control g;
  g.tick(100,25,false,true,0); assert(!std::strcmp(g.reason,"ESPERA_SUELO"));
  g.tick(150,25,true,true,0); assert(!std::strcmp(g.reason,"DETENIDO")&&!g.pump);
  std::puts("7 pruebas de control simulado aprobadas");
}
