# AquaControl: puente de simulacion MQTT → Firebase RTDB

## Preparacion
- Python 3.11 y dependencias de requirements.txt.
- Asignar AQUACONTROL_SERVICE_ACCOUNT a la ruta local de una cuenta de servicio del proyecto de pruebas. Los lanzadores también detectan el JSON existente en Descargas si no se configuró la variable. No subirlo ni adjuntarlo.
- Los nodos A v0.3 y B v0.4 de Wokwi deben estar ejecutándose en ventanas separadas, idealmente con velocidad cercana al 100 %. Verificar «MQTT A conectado» y «MQTT B conectado» en Serial.
- El broker público comparte tráfico sin cifrado y solo se usa para simulación. No conectar bombas ni componentes reales. Esta implementación no firma su telemetría general; la firma HMAC cubre solamente estado, orden y confirmación del canal de control manual. No se incorporan datos privados al MQTT.

## Telemetría (T)
Ejecutar Iniciar_puente_AquaControl.cmd. Mantener la consola abierta. El puente conserva la distinción entre una muestra observada de A y su validación de vigencia por B. Cada informe válido del nodo B actualiza recibidoEn, aun si no cambia el índice. Los mensajes MQTT retenidos no se tratan como nuevos. Android protege la lectura con una ventana de 6 s.

## Telemetría y control manual (M)
1. Ejecutar solo un puente: detener T primero si estaba abierto.
2. Reiniciar B si tenía otro emparejamiento. Ejecutar Iniciar_puente_AquaControl_Manual.cmd.
3. Pegar una sola vez el contenido del portapapeles en Serial B, presionar Enter y comprobar CONTROL MANUAL EMPAREJADO. No mostrar ese paso en un video. Volver inmediatamente a la consola y presionar Enter; se borrará el portapapeles si aún conserva la clave.
4. En AquaControl esperar lectura vigente y enviar una sola dosis de 0,100 L simulados desde Control. El nodo conserva el control de tanque, bloqueo, vigencia y salida, responde con firma y no vuelve a dosificar ante el mismo ID. La aplicación distingue falta de confirmación de un rechazo.

El puente reiniciado no reenvía la cola anterior: ignora órdenes antiguas y transacciona ENVIADA antes de una sola publicación. Si la sesión o el ACK se pierden, no se reintenta a ciegas: comprobar el estado del LED/simulación antes de emitir una orden nueva. Detener el puente con Ctrl+C.

## Pruebas sin conexión
- python bridge_telemetria.py --self-test
- python test_manual_control.py

Las pruebas offline cubren heartbeat idéntico, ventanas temporales, paquetes inválidos y retenidos, HMAC, confirmaciones y no repetición. No sustituyen una prueba integrada con Wokwi + broker + Firebase + Android.
