"""AquaControl v0.3: telemetría MQTT a Firebase RTDB (solo simulación)."""
import os
import re
import time
import sys
import threading
from manual_control import ManualBridge, init_pairing

def observed_state(raw, now, retained=False):
    if retained or not raw.startswith("estado="):
        return None
    fields = dict(re.findall(r"([a-zA-Z_]+)=([^ ]+)", raw))
    try:
        return ({**fields, "recibidoEn": now} if fields.get("estado") and 0 <= int(fields.get("indice", -1)) <= 100 and fields.get("vigente") in {"0", "1"} and fields.get("riego") in {"0", "1"} else None)
    except (TypeError, ValueError):
        return None

if "--self-test" in sys.argv:
    p = "estado=ESPERA_SUELO indice=69 vigente=1 riego=0"
    assert observed_state(p, 1000)["recibidoEn"] == 1000
    assert observed_state(p, 2000)["recibidoEn"] == 2000
    assert observed_state(p, 2000, retained=True) is None
    assert observed_state("MUESTREAR 1 2", 2000) is None
    assert observed_state(p.replace("indice=69", "indice=99x"), 2000) is None
    assert observed_state(p.replace("vigente=1", "vigente=2"), 2000) is None
    print("6 pruebas offline de telemetria OK")
    sys.exit(0)

import firebase_admin
from firebase_admin import credentials, db
import paho.mqtt.client as mqtt

URL = "https://aquacontrol-7583a-default-rtdb.firebaseio.com/"
BASE = "aquacontrol/bryan/ensayo03/481774607976396801"
KEY = os.environ.get("AQUACONTROL_SERVICE_ACCOUNT", "service-account.json")
firebase_admin.initialize_app(credentials.Certificate(KEY), {"databaseURL": URL})
root = db.reference("aquacontrol/actual")
last = {"estado": {}, "suelo": {}}


def on_connect(client, userdata, flags, reason_code, properties):
    print("MQTT conectado:", reason_code, flush=True)
    client.subscribe([(BASE + "/estado", 0), (BASE + "/suelo", 0), (manual.status_topic, 1)])


def on_message(client, userdata, msg):
    try:
        if msg.topic == manual.status_topic:
            manual.handle(msg)
        else:
            on_telemetry(client, userdata, msg)
    except Exception as exc:
        print("Mensaje no escrito:", type(exc).__name__, flush=True)

def on_telemetry(client, userdata, msg):
    if msg.retain:
        return
    raw = msg.payload.decode("utf-8", errors="replace")
    now = int(time.time() * 1000)
    if msg.topic.endswith("/suelo"):
        parts = raw.split(",")
        if len(parts) != 5 or not all(p.isdigit() for p in parts):
            return
        session, ticket, boot, seq, value = map(int, parts)
        if not (session and ticket and boot and seq and 0 <= value <= 100):
            return
        # Esta es una muestra observada, no una validación de frescura por B.
        data = {"indice": value, "sesion": session, "ticket": ticket,
                "boot": boot, "seq": seq, "recibidaEn": now}
        if data["seq"] == last["suelo"].get("seq") and boot == last["suelo"].get("boot"):
            return
        last["suelo"] = data
        root.child("sueloObservado").set(data)
        print("Suelo observado:", value, "(esperar vigencia de B)", flush=True)
    elif msg.topic.endswith("/estado"):
        if raw.startswith("MUESTREAR "):
            return
        if raw.startswith("estado="):
            data = observed_state(raw, now)
            if data is None:
                return
            changed = {k: v for k, v in data.items() if k != "recibidoEn"}
            root.child("riego").set(data)
            if changed != last["estado"]:
                print("Riego:", data.get("estado"), "indice:", data.get("indice"),
                      "vigente:", data.get("vigente"), flush=True)
            last["estado"] = changed
        elif raw.startswith("id="):
            match = re.fullmatch(r"id=(\d+)/(\d+) op=([RSAX]) fase=(\S+) motivo=(\S+) litros=([\d.]+)", raw)
            if not match:
                return
            boot, seq, op, phase, reason, liters = match.groups()
            ref = db.reference(f"aquacontrol/confirmaciones/{boot}_{seq}")
            ref.set({"boot": int(boot), "id": int(seq), "op": op,
                     "fase": phase, "motivo": reason, "litrosSimulados": float(liters),
                     "recibidaEn": now})
            print("Confirmación:", boot, seq, phase, reason, flush=True)


client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2)
manual = ManualBridge(init_pairing(), client, db, BASE)
client.on_connect = on_connect
client.on_disconnect = lambda *args: manual.disconnected()
client.on_message = on_message
client.reconnect_delay_set(min_delay=1, max_delay=10)
client.connect("broker.hivemq.com", 1883, keepalive=30)
print("Puente activo. Inicia ambos nodos Wokwi. Ctrl+C para detener.", flush=True)
threading.Thread(target=manual.run, daemon=True).start()
client.loop_forever()
