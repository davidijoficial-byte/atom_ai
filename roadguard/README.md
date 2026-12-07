# ROADGUARD

Aplicación Android independiente para usar un teléfono como dashcam y otra pantalla Android como receptor de vídeo local.

## Arquitectura actual (sin servidor intermedio)

- **Móvil dashcam:** abre cámara y micrófono, aloja señalización WebSocket local y envía audio/vídeo mediante WebRTC por Wi-Fi.
- **Pantalla Android del coche o Android TV:** se conecta directamente al móvil por WebRTC en la misma red Wi-Fi; no requiere servidor en Internet.
- **Subida de grabaciones:** el propio móvil dashcam guarda los clips y los envía directamente al servidor FTP, FTPS o SFTP configurado.
- **No hace falta Railway, Render, VPS ni el servidor relay de esta carpeta para enviar grabaciones.**
- Las credenciales de destino se guardan cifradas con Android Keystore.
- SFTP requiere la huella SHA-256 del servidor para verificar su identidad.
- WorkManager conserva los trabajos y reintenta las subidas cuando vuelve la conexión.
- Los clips pendientes se guardan en el almacenamiento privado de la aplicación y se vuelven a poner en cola al abrir la app o guardar la configuración.

## Cómo configurarlo

1. Instala la APK ROADGUARD en el móvil Android que hará de dashcam.
2. En ese móvil, abre **Destino directo del móvil dashcam**.
3. Selecciona SFTP (recomendado), FTPS o FTP.
4. Introduce host, puerto, usuario, contraseña, carpeta remota y, para SFTP, huella SHA-256.
5. Activa **Subida automática** y guarda la configuración.
6. Inicia la cámara y graba un clip. Al detenerlo, se guarda localmente y se añade a la cola de subida.
7. Si no hay conexión, el móvil conserva el clip y WorkManager reintenta cuando vuelve la red.
8. En la pantalla receptora, selecciona **Modo receptor**. En el móvil emisor, activa cámara y micrófono y copia la dirección `ws://IP_DEL_MOVIL:8766` que aparece en el estado.
9. Introduce esa dirección en **Dirección Wi-Fi del móvil emisor** en la TV, deja la sala `coche` en ambos dispositivos y pulsa **Conectar stream**. La conexión transporta vídeo y audio directamente dentro de la red local.

**Importante:** configura las credenciales en el móvil dashcam, no en la pantalla del coche. La pantalla solo recibe el vídeo local.

## Estado de las funciones

- WebRTC de vídeo y audio con señalización WebSocket alojada en el móvil: primera implementación local, requiere prueba real en ambos dispositivos y en la misma Wi-Fi.
- MJPEG local permanece disponible como endpoint de diagnóstico.
- Grabación de clips WebM: disponible desde la interfaz mientras la aplicación está abierta.
- Envío directo FTP/FTPS/SFTP desde el móvil dashcam: implementado en la APK; requiere credenciales correctas y prueba real con el servidor.
- Reintentos de subida y cola persistente: implementados mediante WorkManager.
- Reanudación de subidas parciales: no implementada; un intento fallido vuelve a enviar el archivo completo.
- Grabación continua segmentada MP4 en segundo plano: pendiente.
- RTMP/SRT: pendiente.
- WebRTC remoto por Internet: pendiente; esta señalización directa está pensada para la misma Wi-Fi.

## Seguridad y limitaciones

- Se recomienda SFTP o FTPS. FTP transmite credenciales y datos sin cifrado.
- La carpeta remota debe existir y permitir escritura.
- Para SFTP, la huella SHA-256 debe corresponder al host real.
- Android puede limitar cámara y micrófono en segundo plano. Esta versión no garantiza grabación continua si se cierra la aplicación o el sistema la detiene.
- Antes de usarla en carretera, prueba estabilidad, temperatura, consumo y calidad en los dispositivos reales. Configura todo antes de iniciar la marcha y no manipules el teléfono conduciendo.

## Servidor relay opcional

La carpeta [server/](./server) contiene un backend experimental de señalización y recepción de clips. **No es necesario para la arquitectura directa descrita arriba** y no debe desplegarse para las subidas FTP/SFTP desde el móvil.
