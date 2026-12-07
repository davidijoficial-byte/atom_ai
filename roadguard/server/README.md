# ROADGUARD Relay (0.1.0)

Servidor Node.js para señalización WebRTC y recepción de clips. El vídeo WebRTC viaja cifrado directamente entre los dispositivos cuando la red lo permite; este servicio coordina la conexión, no almacena ni retransmite el vídeo en directo. Para redes que bloqueen conexiones P2P será necesario añadir un servidor TURN.

## Despliegue

Despliega esta carpeta como servicio Docker (Render, Railway, Fly.io o VPS con Docker). Asigna un dominio HTTPS/WSS y configura estas variables en el panel del proveedor:

| Variable | Obligatoria | Descripción |
|---|---:|---|
| `ROADGUARD_API_TOKEN` | Sí | Secreto largo y aleatorio compartido por los dispositivos |
| `ALLOWED_ORIGINS` | Recomendado | Orígenes web permitidos separados por comas |
| `UPLOAD_PROTOCOL` | Sí para subir clips | `sftp` o `ftps` |
| `UPLOAD_HOST` | Sí para subir clips | Host del servidor destino |
| `UPLOAD_PORT` | No | SFTP 22 / FTPS 21 por defecto |
| `UPLOAD_USER` | Sí para subir clips | Usuario del destino |
| `UPLOAD_PASSWORD` | Sí para subir clips | Contraseña del destino |
| `UPLOAD_PATH` | No | Carpeta remota; por defecto `/roadguard` |
| `SFTP_HOST_KEY_SHA256` | SFTP | Huella SHA-256 del host SFTP, formato `SHA256:...` |
| `MAX_UPLOAD_MB` | No | Límite por clip; por defecto 250 MB |
| `PORT` | No | Puerto HTTP; la plataforma suele asignarlo |

No configures FTP sin cifrar. El servidor lo bloquea salvo que se establezca expresamente `ALLOW_INSECURE_FTP=true` (no recomendado). Mantén los secretos en las variables privadas del proveedor, nunca en GitHub ni en el JavaScript de la web.

## API

- `GET /health`: estado del servicio.
- `POST /api/clips`: cuerpo binario del clip; requiere `Authorization: Bearer <ROADGUARD_API_TOKEN>` y cabecera opcional `X-Clip-Name`. El servidor lo reenvía al destino SFTP/FTPS configurado.
- `WS /signal`: al conectar, el primer mensaje debe ser `{"type":"auth","token":"...","room":"coche-1","role":"camera"}` o rol `receiver`. Después reenvía mensajes `offer`, `answer`, `ice` y `hangup` al otro dispositivo de la misma sala. Máximo dos clientes por sala.

## Estado y límites actuales

Este servicio implementa señalización y reenvío de clips. Todavía no incorpora TURN ni un servidor multimedia (SFU/RTMP/SRT), y la app Android aún debe integrar el protocolo de señalización para completar la conexión con iPhone. La PWA tampoco está conectada todavía a estos endpoints. Usa HTTPS/WSS en producción.
