import types
from manual_control import ManualBridge, authenticated, mac, valid_order, wall

oid = "-ABCDEFGHIJKLMNOPQRS"
key = b"not-a-production"
live = wall()
order = {"op": "R", "creadaEn": live, "intentAt": live}
assert valid_order(order, live, live-1)
assert not valid_order(order, live+6001, live-1)
assert not valid_order(order, live, live+1)
assert not valid_order({**order, "estado":"ENVIADA"}, live, live-1)
assert not valid_order({**order, "intentAt":live+1}, live, live-1)

data = {}
class MockDB:
    class Ref:
        def __init__(self, path): self.path = path
        def child(self,id): return MockDB.Ref(self.path + "/" + id)
        def set(self,obj): data[self.path] = obj
        def transaction(self,f): self.set(f(data.get(self.path)))
        def update(self,obj): self.set({**data[self.path],**obj})
    def reference(self, path): return self.Ref(path)
class MockClient:
    def __init__(self): self.sent = []
    def is_connected(self): return True
    def publish(self, topic, payload, qos, retain):
        self.sent.append((topic,payload,qos,retain))
        return types.SimpleNamespace(rc=0)

client=MockClient()
bridge=ManualBridge(key, client, MockDB(), "demo")
bridge.started=live
order_path="aquacontrol/ordenes/"+oid
data[order_path]=order
orders={oid:order}
def message(body, *, retain=False, wrong=False):
    tag=mac(key if not wrong else b"incorrect",body)
    bridge.handle(types.SimpleNamespace(retain=retain, payload=(body+"|"+tag).encode()))
message("P|100|200|1",wrong=True)
bridge.scan(orders)
assert not client.sent
message("P|100|200|1",retain=True)
bridge.scan(orders)
assert not client.sent
message("P|100|200|1")
message("P|100|199|0")
bridge.scan(orders)
assert len(client.sent)==1
topic,payload,qos,retain=client.sent[0]
assert topic=="demo/manual/v1" and qos==1 and not retain
assert authenticated(key,payload.encode())==["R","100","200",oid]
assert data[order_path]["estado"]=="ENVIADA"
bridge.scan(orders)
assert len(client.sent)==1
message(f"K|101|{oid}|EJECUTADA|REGANDO_SIMULADO")
assert data[order_path]["estado"]=="ENVIADA"
message(f"K|100|{oid}|EJECUTADA|REGANDO_SIMULADO")
assert data[order_path]["estado"]=="EJECUTADA"
message(f"K|100|{oid}|TERMINADA|DOSIS_COMPLETA")
assert data[order_path]["estado"]=="TERMINADA"
message("P|100|201|1")
bridge.scan(orders)
assert len(client.sent)==1
message("P|101|1|1")
message("P|100|202|1")
assert bridge.ready[0]==101
bridge.disconnected()
assert bridge.ready is None
print("Control manual: autenticacion, antiguedad, replay, envio unico, transicion y desconexion OK (dobles, sin red)")
