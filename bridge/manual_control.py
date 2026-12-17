"""Optional v0.4 paired controller; simulation only, no external or real actuator."""
import hashlib
import hmac
import re
import secrets
import subprocess
import threading
import time

PHASES = {"EJECUTADA", "TERMINADA", "RECHAZADA"}
ID = re.compile(r"[0-9A-Za-z_-]{20}\Z")
REASON = re.compile(r"[A-Z0-9_]{1,35}\Z")
WINDOW = 6000
FINISH_TIMEOUT = 20_000

def wall():
    return int(time.time() * 1000)

def valid_num(s):
    return len(s) <= 10 and s.isascii() and s.isdigit() and 0 < int(s) <= 0xffffffff

def mac(key, body):
    return hmac.new(key, body.encode("ascii"), hashlib.sha256).hexdigest()

def authenticated(key, raw):
    try:
        data = raw.decode("ascii")
        body, delim, tag = data.rpartition("|")
        return body.split("|") if delim and len(tag) == 64 and hmac.compare_digest(mac(key, body), tag) else None
    except UnicodeError:
        return None

def valid_order(data, now, started):
    if not isinstance(data, dict) or data.get("op") != "R" or data.get("estado") is not None:
        return False
    intent, created = data.get("intentAt"), data.get("creadaEn")
    return (type(intent) is int and type(created) is int and
            0 <= now - created <= WINDOW and 0 <= now - intent <= WINDOW and created >= started)

def init_pairing():
    key = secrets.token_bytes(16)
    marker = "#" + key.hex()
    cp = ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command"]
    subprocess.run(cp + ["Set-Clipboard -Value ([Console]::In.ReadToEnd())"],
                   input=marker, text=True, check=True)
    print("MODO MANUAL SOLO SIMULACION. Clave efimera copiada. Pegala solo en el monitor serial del Nodo B y pulsa Enter.", flush=True)
    try:
        input("Cuando B diga CONTROL MANUAL EMPAREJADO, vuelve aqui y pulsa Enter: ")
    finally:
        subprocess.run(cp + ["$v=[Console]::In.ReadToEnd(); if ((Get-Clipboard -Raw) -ceq $v) { Set-Clipboard -Value ' ' }"],
                       input=marker, text=True, check=False)
    return key

class ManualBridge:
    def __init__(self, key, client, db, base):
        self.key, self.client, self.db, self.base = key, client, db, base
        self.registry = db.reference("aquacontrol/ordenes")
        self.manual_ref = db.reference("aquacontrol/actual/manual")
        self.lock = threading.RLock()
        self.started = wall()
        self.ready, self.pending, self.used = None, None, None
        self.curr_session, self.old_sessions, self.highest_ticket = None, set(), 0

    @property
    def status_topic(self):
        return self.base + "/manual/v1/estado"

    def disconnected(self):
        with self.lock:
            self.ready = None

    def handle(self, msg):
        if msg.retain:
            return
        parts = authenticated(self.key, msg.payload)
        if not parts:
            return
        with self.lock:
            if len(parts) == 4 and parts[0] == "P" and valid_num(parts[1]) and valid_num(parts[2]) and parts[3] in ("0", "1"):
                self.readiness(int(parts[1]), int(parts[2]), parts[3] == "1")
            elif len(parts) == 5 and parts[0] == "K" and valid_num(parts[1]) and ID.fullmatch(parts[2]) and parts[3] in PHASES and REASON.fullmatch(parts[4]):
                self.ack(int(parts[1]), parts[2], parts[3], parts[4])

    def readiness(self, session, ticket, ready):
        if session in self.old_sessions:
            return
        if session != self.curr_session:
            if self.curr_session is not None:
                self.old_sessions.add(self.curr_session)
            self.curr_session, self.highest_ticket = session, 0
        if ticket <= self.highest_ticket:
            return
        self.highest_ticket = ticket
        now = wall()
        self.ready = (session, ticket, now) if ready else None
        self.manual_ref.set({"ready": ready and self.pending is None, "recibidoEn": now})

    def ack(self, session, oid, phase, reason):
        p = self.pending
        if not p or p["id"] != oid or p["session"] != session:
            return
        if p["phase"] == "EJECUTADA" and phase == "RECHAZADA":
            return
        self.registry.child(oid).update({"estado": phase, "motivo": reason, "confirmadaEn": wall()})
        p["phase"] = phase
        print("Orden simulada:", phase, reason, flush=True)
        if phase in ("TERMINADA", "RECHAZADA"):
            self.pending = None

    def scan(self, raw_orders):
        with self.lock:
            now = wall()
            if self.pending:
                if now - self.pending["at"] > FINISH_TIMEOUT:
                    self.registry.child(self.pending["id"]).update({"estado": "SIN_CONFIRMACION", "motivo": "RESULTADO_DESCONOCIDO"})
                    self.pending = None
                return
            if not self.ready or not self.client.is_connected() or not isinstance(raw_orders, dict):
                return
            session, ticket, ready_at = self.ready
            if not 0 <= now - ready_at <= WINDOW or self.used == (session, ticket):
                return
            candidates = sorted(((oid, o) for oid, o in raw_orders.items() if ID.fullmatch(oid) and
                                 valid_order(o, now, self.started)), key=lambda x: (x[1]["creadaEn"], x[0]))
            if not candidates:
                return
            oid, _ = candidates[0]
            ref = self.registry.child(oid)
            claimed = False
            def claim(old):
                nonlocal claimed
                claimed = valid_order(old, wall(), self.started)
                if not claimed:
                    return old
                return {**old, "estado": "ENVIADA", "enviadaEn": wall(), "sesion": session}
            ref.transaction(claim)
            if not claimed:
                return
            self.used = (session, ticket)
            self.ready = None
            now = wall()
            if not 0 <= now - ready_at <= WINDOW or not self.client.is_connected():
                ref.update({"estado": "RECHAZADA", "motivo": "DATOS_VENCIDOS"})
                return
            self.pending = {"id": oid, "session": session, "at": now, "phase": "ENVIADA"}
            body = f"R|{session}|{ticket}|{oid}"
            result = self.client.publish(self.base + "/manual/v1", body + "|" + mac(self.key, body), qos=1, retain=False)
            if result.rc != 0:
                ref.update({"estado": "SIN_CONFIRMACION", "motivo": "RESULTADO_DESCONOCIDO"})
                self.pending = None

    def run(self):
        while True:
            try:
                self.scan(self.registry.order_by_key().limit_to_last(20).get())
            except Exception as exc:
                print("Comprobacion manual no disponible:", type(exc).__name__, flush=True)
            time.sleep(0.5)
