# ROADGUARD

Aplicación Android independiente para usar un teléfono como cámara de carretera y otra pantalla Android como receptor.

## Estado de desarrollo
### v0.2 — primera base funcional
- Modo cámara: usa la cámara trasera del teléfono con permiso del usuario.
- El teléfono publica fotogramas JPEG como un stream MJPEG por HTTP en el puerto `8765`.
- URL local anunciada por la aplicación: `http://IP-DEL-MÓVIL:8765/live.mjpg`.
- Modo receptor: introduce esa URL en la pantalla Android del coche para visualizar la señal en la misma red Wi-Fi.
- Endpoint de comprobación: `/health`; captura individual: `/live.jpg`.
- Grabación de clips local en WebM mediante MediaRecorder cuando el navegador WebView lo admite.

## Próximas fases
1. Grabación segmentada MP4 fiable en segundo plano, con bucle y conservación de clips protegidos.
2. Transferencia automática desde el receptor a FTP, FTPS, SFTP y API HTTP personalizada.
3. Salida de vídeo en directo RTMP y SRT.
4. Reconexión, cola de subidas sin conexión, gestión térmica/energética y pruebas en dispositivos reales.
5. Protección de credenciales mediante Android Keystore y publicación de APK.

## Red
Para la primera prueba, conecta ambos Android a la misma red Wi-Fi. Si el coche crea un punto de acceso Wi-Fi, conecta también el móvil a ese punto. Algunas redes aíslan los dispositivos entre sí; en ese caso el stream no podrá establecerse.

El stream MJPEG es una primera versión de baja complejidad y consume más ancho de banda que H.264. La calidad y fluidez dependen del móvil, la Wi-Fi y el WebView.

## Limitaciones importantes
- Esta versión no envía todavía los clips a servidores FTP/SFTP.
- Los campos RTMP/SRT están preparados en la interfaz, pero no hay todavía salida de esos protocolos.
- La grabación local actual es una función preliminar de navegador; todavía no es una dashcam de producción ni garantiza grabación continua con la pantalla apagada.
- La transmisión y la instalación deben probarse en los dos dispositivos Android reales antes de utilizarla en carretera.

## Seguridad
Monta el móvil de forma segura, configura la aplicación antes de conducir y no interactúes con ella durante la marcha.