# AquaControl

Prototipo académico de riego IoT. La humedad, el caudal y la salida de riego se simulan. No se diseñó ni validó para accionar una bomba real.

## Demostración

1. Abre [Cultivo A (v0.3)](https://wokwi.com/projects/481774206468150273) y [Riego B (v0.4)](https://wokwi.com/projects/481774607976396801) en dos ventanas visibles e inicia ambas simulaciones. Espera el mensaje MQTT conectado en cada monitor serie. Si el navegador reduce una simulación a segundo plano, vuelve a hacer visibles las dos ventanas.
2. Configura el puente según [bridge/README.md](bridge/README.md) y abre el lanzador de telemetría. El puente necesita una cuenta de servicio con autorización para este proyecto, que no se distribuye en el repositorio.
3. Abre este proyecto en Android Studio, elige un emulador con Google Play o un teléfono registrado para pruebas y ejecuta `:app`. Usa una cuenta de prueba autorizada. Para ejecutar las pruebas locales: `gradlew.bat :app:testDebugUnitTest`.
4. Mueve el potenciómetro en A; verifica la nueva muestra vigente en B y en Inicio. Si se pierde la señal, la lectura anterior se distingue de un dato vigente y no debe habilitar una orden nueva. No amplíes la protección de seis segundos para compensar simulaciones lentas.

El broker de demostración es compartido. No envíes datos reales o credenciales por MQTT. Para reutilizar el proyecto, configura Firebase con tus propias reglas y, para Google Sign-In, registra el certificado SHA de compilación autorizado. El archivo de configuración de Android es del SDK cliente, no es una cuenta de servicio. Revisa [las recomendaciones de Firebase](https://firebase.google.com/support/guides/security-checklist).

El puente manual firma solicitudes simuladas y tiene pruebas locales; las instrucciones y sus límites están en la carpeta del puente. No publiques claves de servicio, contraseñas, claves de emparejamiento ni registros de ensayo.
