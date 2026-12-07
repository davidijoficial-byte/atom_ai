# ROADGUARD

Aplicación Android independiente para usar un teléfono como cámara de carretera y otra pantalla Android como receptor y centro de envío.

## Estado de desarrollo
### v0.3 — recepción y cola nativa de subida
- Modo cámara: usa la cámara trasera del teléfono con permiso del usuario.
- El teléfono publica fotogramas JPEG como un stream MJPEG por HTTP en el puerto `8765`.
- URL local anunciada por la aplicación: `http://IP-DEL-MÓVIL:8765/live.mjpg`.
- Modo receptor: la pantalla Android del coche recibe y muestra la señal MJPEG en la misma red Wi-Fi.
- El receptor puede grabar la señal recibida como clip WebM y enviarla automáticamente a su destino configurado.
- El emisor también puede grabar clips locales y enviarlos.
- Endpoint de comprobación: `/health`; captura individual: `/live.jpg`.
- Los clips se copian por fragmentos a una cola privada de la aplicación Android.
- Cola de subida con WorkManager: requiere red, persiste tras cerrar la app y reintenta automáticamente con espera exponencial.
- Subida FTP, FTPS explícito y SFTP.
- Credenciales y parámetros del servidor se cifran con AES-GCM y una clave guardada en Android Keystore.
- SFTP exige una huella SHA-256 fijada para verificar la identidad del servidor.

## Próximas fases
1. Grabación segmentada MP4 fiable en segundo plano, con bucle y conservación de clips protegidos.
2. Envío automático continuo desde el receptor, incluyendo segmentación y recuperación de grabaciones tras reinicio.
3. Salida de vídeo en directo RTMP y SRT.
4. Reconexión automática del stream móvil-pantalla, gestión térmica/energética y pruebas en dispositivos reales.
5. Pruebas de integridad, estado de cola y publicación de APK.

## Red
Para la primera prueba, conecta ambos Android a la misma red Wi-Fi. Si el coche crea un punto de acceso Wi-Fi, conecta también el móvil a ese punto. Algunas redes aíslan los dispositivos entre sí; en ese caso el stream no podrá establecerse.

El stream MJPEG es una primera versión de baja complejidad y consume más ancho de banda que H.264. La calidad y fluidez dependen del móvil, la Wi-Fi y el WebView.

## Limitaciones importantes
- La grabación en el receptor se inicia y detiene desde la interfaz; todavía no es una grabación continua segmentada MP4 en segundo plano.
- Los clips WebM se envían automáticamente al detener la grabación si la subida automática está activada.
- FTP/FTPS/SFTP se reintentan cuando no hay red. SFTP requiere introducir la huella SHA-256 del servidor.
- RTMP/SRT todavía no están implementados.
- La transmisión y la instalación deben probarse en los dos dispositivos Android reales antes de utilizarla en carretera.

## Seguridad
Monta el móvil de forma segura, configura la aplicación antes de conducir y no interactúes con ella durante la marcha.


## Servidor de conexión ROADGUARD

Se ha añadido un servicio Node.js en [`server/`](./server) para señalización WebRTC y recepción de clips con reenvío SFTP/FTPS. Consulta [las instrucciones de despliegue](./server/README.md).

**Estado:** backend preparado en código; aún requiere despliegue con variables privadas y la integración del cliente Android para completar el vídeo iPhone → pantalla del coche. El servidor de señalización no retransmite por sí solo el vídeo en directo; para redes incompatibles con P2P hará falta TURN.
