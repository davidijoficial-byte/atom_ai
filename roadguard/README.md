# ROADGUARD

ROADGUARD is a separate Android dashcam project.

## Planned architecture
- **Camera device:** Android phone mounted securely in the vehicle, captures and records road video.
- **Car receiver:** Android head unit receives the live feed, displays it and forwards recorded segments to the configured destination.
- **Destinations:** FTP, FTPS, SFTP and custom HTTP upload for file transfer; RTMP and SRT for live streaming.

## Current prototype (v0.1)
The `web/index.html` file is a responsive interface prototype. It provides:
- Camera preview through browser media permissions.
- Local WebM clip recording and download where MediaRecorder is supported.
- Receiver URL field and HTML video playback for compatible stream URLs.
- Persistent server configuration fields for FTP/FTPS/SFTP/RTMP/SRT/HTTP.
- Mobile-first dark dashboard.

**Important:** this prototype does not yet bridge two Android devices, implement FTP/SFTP transfers, or publish RTMP/SRT. Those require the native Android networking/camera modules and a relay/signaling service. The UI explicitly identifies these limitations; do not treat it as a production dashcam.

## Development stages
1. Responsive interface and camera/receiver interaction prototype.
2. Native Android camera service with segmented MP4 recording and LAN streaming.
3. Receiver mode with reconnection, clip retrieval, and local buffering.
4. Native FTP/FTPS/SFTP and HTTP upload module with credentials protected by Android Keystore.
5. RTMP/SRT live output, diagnostics and background operation.
6. APK build and on-device testing.

## Safety
Mount the phone securely, configure it before driving, and never interact with the app while the vehicle is moving. Local recording should continue if internet access is unavailable.
