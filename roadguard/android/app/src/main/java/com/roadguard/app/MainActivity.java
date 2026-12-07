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
import fi.iki.elonen.NanoHTTPD;

import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.InetAddress;
import java.util.Enumeration;

public class MainActivity extends Activity {
    private WebView webView;
    private PermissionRequest pendingRequest;
    private CameraServer cameraServer;
    private static volatile byte[] latestFrame;
    private static final int REQUEST_MEDIA = 71;
    private static final int STREAM_PORT = 8765;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        webView.addJavascriptInterface(new CameraBridge(), "RoadguardNative");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    if (hasMediaPermissions()) request.grant(request.getResources());
                    else {
                        pendingRequest = request;
                        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQUEST_MEDIA);
                    }
                });
            }
        });
        setContentView(webView);
        try { cameraServer = new CameraServer(); cameraServer.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false); }
        catch (IOException e) { e.printStackTrace(); }
        if (!hasMediaPermissions()) requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQUEST_MEDIA);
        webView.loadUrl("file:///android_asset/index.html");
    }

    private boolean hasMediaPermissions() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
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

    private class CameraBridge {
        @JavascriptInterface public String getStreamUrl() {
            return "http://" + localAddress() + ":" + STREAM_PORT + "/live.mjpg";
        }
        @JavascriptInterface public void publishFrame(String encoded) {
            try {
                if (encoded == null || encoded.length() > 350000) return;
                byte[] frame = Base64.decode(encoded, Base64.DEFAULT);
                if (frame.length > 240000) return;
                latestFrame = frame;
            } catch (Exception ignored) {}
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
                    PipedInputStream input = new PipedInputStream(65536);
                    PipedOutputStream output = new PipedOutputStream(input);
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
                    return newChunkedResponse(Response.Status.OK, "multipart/x-mixed-replace; boundary=frame", input);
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
            if (hasMediaPermissions()) pendingRequest.grant(pendingRequest.getResources());
            else pendingRequest.deny();
            pendingRequest = null;
        }
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (cameraServer != null) cameraServer.stop();
        latestFrame = null;
        if (webView != null) { webView.loadUrl("about:blank"); webView.destroy(); }
        super.onDestroy();
    }
}