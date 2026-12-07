package com.roadguard.app;

import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** WebRTC signaling hosted on the dashcam phone and reachable over its Tailscale interface. */
public class DirectSignalServer extends WebSocketServer {
    private final Map<WebSocket, String> rooms = new ConcurrentHashMap<>();
    private final Map<WebSocket, String> roles = new ConcurrentHashMap<>();
    private final Map<String, java.util.Set<WebSocket>> peers = new ConcurrentHashMap<>();

    public DirectSignalServer(int port) {
        super(new InetSocketAddress("0.0.0.0", port));
        setReuseAddr(true);
        setConnectionLostTimeout(30);
    }

    @Override public void onOpen(WebSocket conn, ClientHandshake handshake) { }

    @Override public void onMessage(WebSocket conn, String raw) {
        try {
            JSONObject message = new JSONObject(raw);
            String type = message.optString("type", "");
            if (!rooms.containsKey(conn)) {
                if (!"hello".equals(type)) { conn.close(1008, "Identificacion requerida"); return; }
                String room = message.optString("room", "coche").replaceAll("[^A-Za-z0-9_-]", "");
                String role = message.optString("role", "");
                if (room.isEmpty() || !("camera".equals(role) || "receiver".equals(role))) {
                    conn.close(1008, "Sala o rol no valido"); return;
                }
                java.util.Set<WebSocket> group = peers.computeIfAbsent(room, key -> ConcurrentHashMap.newKeySet());
                if (group.size() >= 2) { conn.close(1013, "La sala ya esta ocupada"); return; }
                rooms.put(conn, room);
                roles.put(conn, role);
                group.add(conn);
                sendJson(conn, new JSONObject().put("type", "ready").put("room", room).put("role", role));
                if (group.size() > 1) {
                    for (WebSocket peer : group) {
                        if (peer != conn && peer.isOpen()) sendJson(peer,
                                new JSONObject().put("type", "peer-joined").put("role", role));
                    }
                    sendJson(conn, new JSONObject().put("type", "peer-joined").put("role", role));
                }
                return;
            }
            if (!("offer".equals(type) || "answer".equals(type) || "ice".equals(type)
                    || "hangup".equals(type) || "ping".equals(type))) return;
            String room = rooms.get(conn);
            java.util.Set<WebSocket> group = peers.get(room);
            if (group == null) return;
            for (WebSocket peer : group) {
                if (peer != conn && peer.isOpen()) {
                    JSONObject forwarded = new JSONObject().put("type", type)
                            .put("data", message.opt("data")).put("from", roles.get(conn));
                    sendJson(peer, forwarded);
                }
            }
        } catch (Exception error) {
            if (conn.isOpen()) conn.send("{\"type\":\"error\",\"message\":\"Mensaje de senalizacion no valido\"}");
        }
    }

    private void sendJson(WebSocket socket, JSONObject value) {
        if (socket != null && socket.isOpen()) socket.send(value.toString());
    }

    @Override public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        String room = rooms.remove(conn);
        String role = roles.remove(conn);
        if (room == null) return;
        java.util.Set<WebSocket> group = peers.get(room);
        if (group == null) return;
        group.remove(conn);
        try {
            for (WebSocket peer : group) {
                if (peer.isOpen()) sendJson(peer, new JSONObject()
                        .put("type", "peer-left").put("role", role == null ? "" : role));
            }
        } catch (Exception ignored) { }
        if (group.isEmpty()) peers.remove(room);
    }

    @Override public void onError(WebSocket conn, Exception error) {
        if (error != null) error.printStackTrace();
    }

    @Override public void onStart() {
        System.out.println("ROADGUARD local signaling ready on port 8766");
    }
}
