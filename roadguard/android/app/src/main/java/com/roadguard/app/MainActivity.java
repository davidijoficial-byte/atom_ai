package com.roadguard.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.net.Uri;

import androidx.webkit.WebViewAssetLoader;

import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.Data;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.BackoffPolicy;

import fi.iki.elonen.NanoHTTPD;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Enumeration;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private WebView webView;
    private WebViewAssetLoader assetLoader;
    private PermissionRequest pendingRequest;
    private CameraServer cameraServer;
    private DirectSignalServer directSignalServer;
    private static final int SIGNAL_PORT = 8766;
    private static volatile byte[] latestFrame;
    private static final int REQUEST_MEDIA = 71;
    private static final int STREAM_PORT = 8765;
    private File queueDir;
    private File activeClip;
    private FileOutputStream activeClipOutput;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        queueDir = new File(getFilesDir(), "roadguard-queue");
        if (!queueDir.exists()) queueDir.mkdirs();
        enqueuePendingUploads();
        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        webView.addJavascriptInterface(new CameraBridge(), "RoadguardNative");
        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        webView.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }
        });
        setContentView(webView);
        try { cameraServer = new CameraServer(); cameraServer.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false); }
        catch (IOException e) { e.printStackTrace(); }
        try { directSignalServer = new DirectSignalServer(SIGNAL_PORT); directSignalServer.start(); }
        catch (Exception e) { e.printStackTrace(); }
        // Los permisos se solicitan justo cuando la página intenta abrir la cámara.
        // Así evitamos lanzar un diálogo duplicado antes de que WebView lo necesite.
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    private void handleWebPermissionRequest(PermissionRequest request) {
        if (isFinishing() || isDestroyed()) { request.deny(); return; }
        pendingRequest = request;
        java.util.ArrayList<String> missing = new java.util.ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.CAMERA);
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.RECORD_AUDIO);
            }
        }
        if (missing.isEmpty()) {
            request.grant(request.getResources());
            pendingRequest = null;
        } else {
            requestPermissions(missing.toArray(new String[0]), REQUEST_MEDIA);
        }
    }

    private boolean isAndroidPermissionGranted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private String localAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress() && address instanceof Inet4Address && address.isSiteLocalAddress())
                        return address.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "IP_NO_DISPONIBLE";
    }

    private String tailscaleAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress()) continue;
                    byte[] bytes = address.getAddress();
                    int first = bytes[0] & 0xff;
                    int second = bytes[1] & 0xff;
                    if (first == 100 && second >= 64 && second <= 127)
                        return address.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private synchronized boolean beginClip(String name) {
        try {
            if (activeClipOutput != null) activeClipOutput.close();
            String safe = name == null ? "ROADGUARD_clip.webm" : name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (!safe.toLowerCase().endsWith(".webm")) safe += ".webm";
            activeClip = new File(queueDir, System.currentTimeMillis() + "_" + safe);
            activeClipOutput = new FileOutputStream(activeClip, false);
            return true;
        } catch (Exception e) { activeClip = null; activeClipOutput = null; return false; }
    }

    private synchronized boolean appendClipChunk(String encoded) {
        try {
            if (activeClipOutput == null || encoded == null || encoded.length() > 90000) return false;
            byte[] data = Base64.decode(encoded, Base64.DEFAULT);
            activeClipOutput.write(data);
            return true;
        } catch (Exception e) { return false; }
    }

    private synchronized boolean finishClip() {
        try {
            if (activeClipOutput == null || activeClip == null) return false;
            activeClipOutput.flush();
            activeClipOutput.getFD().sync();
            activeClipOutput.close();
            File ready = activeClip;
            activeClipOutput = null;
            activeClip = null;
            if (ready.length() == 0) { ready.delete(); return false; }
            if (isAutoUploadEnabled()) enqueueUpload(ready);
            return true;
        } catch (Exception e) {
            try { if (activeClipOutput != null) activeClipOutput.close(); } catch (Exception ignored) {}
            activeClipOutput = null;
            if (activeClip != null) activeClip.delete();
            activeClip = null;
            return false;
        }
    }

    private boolean isAutoUploadEnabled() {
        try {
            JSONObject cfg = SecureConfig.load(getApplicationContext());
            return cfg.optBoolean("autoUpload", false)
                    && !cfg.optString("host", "").trim().isEmpty();
        } catch (Exception ignored) { return false; }
    }

    private void enqueuePendingUploads() {
        if (!isAutoUploadEnabled()) return;
        File[] pending = queueDir.listFiles();
        if (pending == null) return;
        for (File file : pending) {
            if (file.isFile() && !file.getName().endsWith(".part") && file.length() > 0)
                enqueueUpload(file);
        }
    }

    private void enqueueUpload(File file) {
        Constraints constraints = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        Data input = new Data.Builder().putString("file_path", file.getAbsolutePath()).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(ClipUploadWorker.class)
                .setInputData(input).setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build();
        WorkManager.getInstance(getApplicationContext()).enqueueUniqueWork(
                "roadguard-upload-" + file.getName(), ExistingWorkPolicy.KEEP, request);
    }

    private class CameraBridge {
        @JavascriptInterface public String getStreamUrl() {
            return "http://" + localAddress() + ":" + STREAM_PORT + "/live.mjpg";
        }
        @JavascriptInterface public String getSignalUrl() {
            return "ws://" + localAddress() + ":" + SIGNAL_PORT;
        }
        @JavascriptInterface public String getTailscaleSignalUrl() {
            String address = tailscaleAddress();
            return address.isEmpty() ? "" : "ws://" + address + ":" + SIGNAL_PORT;
        }
        @JavascriptInterface public void publishFrame(String encoded) {
            try {
                if (encoded == null || encoded.length() > 350000) return;
                byte[] frame = Base64.decode(encoded, Base64.DEFAULT);
                if (frame.length > 240000) return;
                latestFrame = frame;
            } catch (Exception ignored) {}
        }
        @JavascriptInterface public String getServerSettings() {
            try { return SecureConfig.load(getApplicationContext()).toString(); }
            catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public boolean saveServerSettings(String type, String host, String port,
                String user, String password, String path, String fingerprint, boolean autoUpload) {
            try {
                JSONObject cfg = new JSONObject();
                cfg.put("type", type == null ? "" : type);
                cfg.put("host", host == null ? "" : host.trim());
                cfg.put("port", port == null ? 0 : Integer.parseInt(port.trim()));
                cfg.put("user", user == null ? "" : user);
                cfg.put("password", password == null ? "" : password);
                cfg.put("path", path == null ? "/" : path);
                cfg.put("fingerprint", fingerprint == null ? "" : fingerprint.trim());
                cfg.put("autoUpload", autoUpload);
                SecureConfig.save(MainActivity.this, cfg);
                enqueuePendingUploads();
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean beginClip(String name) { return MainActivity.this.beginClip(name); }
        @JavascriptInterface public boolean appendClipChunk(String encoded) { return MainActivity.this.appendClipChunk(encoded); }
        @JavascriptInterface public boolean finishClip() { return MainActivity.this.finishClip(); }
        @JavascriptInterface public void cancelClip() {
            synchronized (MainActivity.this) {
                try { if (activeClipOutput != null) activeClipOutput.close(); } catch (Exception ignored) {}
                if (activeClip != null) activeClip.delete();
                activeClipOutput = null; activeClip = null;
            }
        }
    }

    private class CameraServer extends NanoHTTPD {
        CameraServer() { super(STREAM_PORT); }
        @Override public Response serve(IHTTPSession session) {
            String uri = session.getUri();
            if ("/health".equals(uri)) return newFixedLengthResponse("ROADGUARD_OK");
            byte[] frame = latestFrame;
            if ("/live.jpg".equals(uri)) {
                if (frame == null) return newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "Camera not publishing");
                return newFixedLengthResponse(Response.Status.OK, "image/jpeg", new java.io.ByteArrayInputStream(frame), frame.length);
            }
            if ("/live.mjpg".equals(uri)) {
                try {
                    java.io.PipedInputStream input = new java.io.PipedInputStream(65536);
                    java.io.PipedOutputStream output = new java.io.PipedOutputStream(input);
                    Thread producer = new Thread(() -> {
                        try {
                            while (!Thread.currentThread().isInterrupted()) {
                                byte[] current = latestFrame;
                                if (current != null) {
                                    output.write(("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: " + current.length + "\r\n\r\n").getBytes("UTF-8"));
                                    output.write(current);
                                    output.write("\r\n".getBytes("UTF-8"));
                                    output.flush();
                                }
                                Thread.sleep(250);
                            }
                        } catch (Exception ignored) { }
                        finally { try { output.close(); } catch (IOException ignored) {} }
                    }, "Roadguard-MJPEG");
                    producer.setDaemon(true);
                    producer.start();
                    Response response = newChunkedResponse(Response.Status.OK, "multipart/x-mixed-replace; boundary=frame", input);
                    response.addHeader("Access-Control-Allow-Origin", "*");
                    return response;
                } catch (IOException e) {
                    return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", "Stream error");
                }
            }
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_MEDIA && pendingRequest != null) {
            java.util.ArrayList<String> granted = new java.util.ArrayList<>();
            for (String resource : pendingRequest.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                        && isAndroidPermissionGranted(Manifest.permission.CAMERA)) {
                    granted.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE);
                } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                        && isAndroidPermissionGranted(Manifest.permission.RECORD_AUDIO)) {
                    granted.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE);
                }
            }
            PermissionRequest request = pendingRequest;
            pendingRequest = null;
            if (granted.isEmpty()) request.deny();
            else request.grant(granted.toArray(new String[0]));
        }
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (cameraServer != null) cameraServer.stop();
        if (directSignalServer != null) { try { directSignalServer.stop(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); } }
        latestFrame = null;
        if (webView != null) { webView.loadUrl("about:blank"); webView.destroy(); }
        super.onDestroy();
    }
}
