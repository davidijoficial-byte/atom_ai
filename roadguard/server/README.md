# ROADGUARD Relay (0.2.0)

Servidor Node.js para señalización WebSocket y recepción persistente de clips con reenvío SFTP/FTPS.

## Qué hace esta versión
- Autentica las subidas mediante token Bearer.
- Recibe cada clip en disco antes de confirmar la recepción.
- Responde HTTP 202 cuando el clip está guardado en la cola.
- Reintenta el reenvío SFTP/FTPS cada 15 segundos si el destino no está disponible.
- Conserva la cola tras reiniciar el proceso, siempre que el proveedor mantenga montado el volumen persistente en /data.
- Procesa un archivo cada vez para no saturar el destino.
- Señalización WebSocket autenticada para salas de dos dispositivos.

**Importante:** este servicio no retransmite vídeo WebRTC, RTMP ni SRT. La señalización WebSocket solo intercambia mensajes de negociación. Para vídeo IP en directo a través de internet todavía hace falta integrar un cliente WebRTC y, para redes restrictivas, desplegar TURN/SFU. El stream MJPEG local de Android funciona dentro de la misma Wi-Fi.

## Despliegue
Despliega esta carpeta como servicio Docker (Render, Railway, Fly.io o VPS con Docker). Configura un volumen persistente montado en /data; es necesario para conservar la cola si el contenedor se reinicia.

Variables:
| Variable | Obligatoria | Descripción |
|---|---:|---|
| ROADGUARD_API_TOKEN | Sí | Secreto largo y aleatorio compartido por los dispositivos |
| ALLOWED_ORIGINS | Recomendado | Orígenes web permitidos separados por comas |
| UPLOAD_PROTOCOL | Sí para reenvío | sftp o ftps |
| UPLOAD_HOST | Sí para reenvío | Host del servidor destino |
| UPLOAD_PORT | No | SFTP 22 / FTPS 21 por defecto |
| UPLOAD_USER | Sí para reenvío | Usuario del destino |
| UPLOAD_PASSWORD | Sí para reenvío | Contraseña del destino |
| UPLOAD_PATH | No | Carpeta remota; por defecto /roadguard |
| SFTP_HOST_KEY_SHA256 | SFTP | Huella SHA-256 del host SFTP, formato SHA256:... |
| MAX_UPLOAD_MB | No | Límite por clip; por defecto 250 MB |
| ROADGUARD_QUEUE_DIR | No | Cola local; por defecto /data/roadguard-queue |
| PORT | No | Puerto HTTP asignado por la plataforma |

No configures FTP sin cifrar. El servidor lo bloquea salvo que establezcas expresamente ALLOW_INSECURE_FTP=true (no recomendado). Mantén todos los secretos en variables privadas del proveedor, nunca en GitHub ni en el JavaScript de la web.

## API
- GET /health: estado del servicio y número de clips pendientes.
- POST /api/clips: cuerpo binario; requiere Authorization: Bearer <ROADGUARD_API_TOKEN> y X-Clip-Name opcional. Responde 202 al guardar en cola; el servidor reenvía después a SFTP/FTPS.
- WS /signal: primer mensaje {"type":"auth","token":"...","room":"coche-1","role":"camera"} o rol receiver. Después reenvía offer, answer, ice y hangup. Máximo dos clientes por sala.

## Comprobación
1. Despliega el contenedor con volumen persistente en /data.
2. Configura las variables privadas y un dominio HTTPS/WSS.
3. Abre https://TU-DOMINIO/health; debe responder service: ROADGUARD relay.
4. Configura la URL y el token en la aplicación.
5. Envía un clip de prueba y revisa que queuedClips vuelva a cero cuando el destino SFTP/FTPS lo acepte.

## Límites pendientes
- No incorpora TURN ni servidor multimedia SFU/RTMP/SRT.
- El cliente Android aún no negocia WebRTC con este servicio.
- La grabación segmentada MP4 continua en segundo plano y la recuperación de segmentos tras reinicio deben completarse en Android.
- Requiere pruebas con teléfonos, pantalla del coche y servidor SFTP/FTPS reales antes de uso en carretera.
