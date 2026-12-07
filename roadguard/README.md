# ROADGUARD

Aplicación Android independiente para usar un teléfono como cámara de carretera y otra pantalla Android como receptor.

## Estado de desarrollo
### v0.3 — cola nativa de subida
- Modo cámara: usa la cámara trasera del teléfono con permiso del usuario.
- El teléfono publica fotogramas JPEG como un stream MJPEG por HTTP en el puerto `8765`.
- URL local anunciada por la aplicación: `http://IP-DEL-MÓVIL:8765/live.mjpg`.
- Modo receptor: introduce esa URL en la pantalla Android del coche para visualizar la señal en la misma red Wi-Fi.
- Endpoint de comprobación: `/health`; captura individual: `/live.jpg`.
- Grabación de clips WebM mediante MediaRecorder en WebView.
- Los clips nuevos se copian por fragmentos a una cola privada de la aplicación Android.
- Cola de subida con WorkManager: requiere red, persiste tras cerrar la app y reintenta automáticamente con espera exponencial.
- Subida FTP, FTPS explícito y SFTP.
- Credenciales y parámetros del servidor se cifran con AES-GCM y una clave guardada en Android Keystore.
- SFTP exige una huella SHA-256 fijada para verificar la identidad del servidor.

## Próximas fases
1. Grabación segmentada MP4 fiable en segundo plano, con bucle y conservación de clips protegidos.
2. Transferencia automática desde el receptor a FTP, FTPS, SFTP y API HTTP personalizada (la cola FTP/FTPS/SFTP del emisor ya está implementada).
3. Salida de vídeo en directo RTMP y SRT.
4. Reconexión del stream entre móvil y pantalla, cola de subidas sin conexión, gestión térmica/energética y pruebas en dispositivos reales.
5. Pruebas de conexión, control de integridad y publicación de APK.

## Red
Para la primera prueba, conecta ambos Android a la misma red Wi-Fi. Si el coche crea un punto de acceso Wi-Fi, conecta también el móvil a ese punto. Algunas redes aíslan los dispositivos entre sí; en ese caso el stream no podrá establecerse.

El stream MJPEG es una primera versión de baja complejidad y consume más ancho de banda que H.264. La calidad y fluidez dependen del móvil, la Wi-Fi y el WebView.

## Limitaciones importantes
- La subida automática de clips WebM está integrada en la APK Android; la interfaz abierta en un navegador normal no puede ejecutar el servicio nativo de subida.
- Los clips se suben al terminar la grabación. La grabación continua segmentada MP4 y la grabación fiable con la pantalla apagada todavía no están implementadas.
- FTP/FTPS/SFTP se reintentan cuando no hay red. SFTP requiere introducir la huella SHA-256 del servidor.
- RTMP/SRT y el reenvío de los clips desde la pantalla receptora todavía no están implementados.
- La transmisión y la instalación deben probarse en los dos dispositivos Android reales antes de utilizarla en carretera.

## Seguridad
Monta el móvil de forma segura, configura la aplicación antes de conducir y no interactúes con ella durante la marcha.
