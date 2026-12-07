package com.roadguard.app;

import android.content.Context;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPSClient;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;

public class ClipUploadWorker extends Worker {
    public ClipUploadWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull @Override public Result doWork() {
        String path = getInputData().getString("file_path");
        if (path == null) return Result.failure();
        File file = new File(path);
        if (!file.isFile()) return Result.success();
        try {
            JSONObject cfg = SecureConfig.load(getApplicationContext());
            String type = cfg.optString("type", "").toLowerCase();
            String host = cfg.optString("host", "").trim();
            int port = cfg.optInt("port", type.equals("sftp") ? 22 : 21);
            String user = cfg.optString("user", "");
            String password = cfg.optString("password", "");
            String remoteDir = cfg.optString("path", "/").trim();
            if (host.isEmpty() || port < 1 || port > 65535) throw new IOException("Destino incompleto");
            if ("ftp".equals(type) || "ftps".equals(type)) {
                uploadFtp(file, host, port, user, password, remoteDir, "ftps".equals(type));
            } else if ("sftp".equals(type)) {
                uploadSftp(file, host, port, user, password, remoteDir, cfg.optString("fingerprint", ""));
            } else {
                throw new IOException("Protocolo aún no disponible para subida de clips: " + type);
            }
            if (!file.delete() && file.exists()) throw new IOException("El archivo se envió, pero no se pudo retirar de la cola local");
            return Result.success();
        } catch (Exception error) {
            // Keep the clip in the private queue and retry until the destination is reachable.
            // WorkManager persists this work across app restarts and applies exponential backoff.
            return Result.retry();
        }
    }

    private void uploadFtp(File file, String host, int port, String user, String password,
                           String remoteDir, boolean secure) throws Exception {
        FTPClient client = secure ? new FTPSClient("TLS", false) : new FTPClient();
        client.setConnectTimeout(15000);
        client.setDefaultTimeout(15000);
        client.setDataTimeout(30000);
        try {
            client.connect(host, port);
            if (!client.login(user, password)) throw new IOException("Autenticación FTP rechazada");
            if (secure) {
                FTPSClient tls = (FTPSClient) client;
                tls.execPBSZ(0);
                tls.execPROT("P");
            }
            client.enterLocalPassiveMode();
            client.setFileType(FTP.BINARY_FILE_TYPE);
            if (!remoteDir.isEmpty() && !"/".equals(remoteDir) && !client.changeWorkingDirectory(remoteDir))
                throw new IOException("No existe la carpeta remota: " + remoteDir);
            try (FileInputStream input = new FileInputStream(file)) {
                if (!client.storeFile(file.getName(), input)) throw new IOException("El servidor FTP no aceptó el archivo: " + client.getReplyString());
            }
            if (!client.logout()) { /* transfer already completed */ }
        } finally {
            if (client.isConnected()) try { client.disconnect(); } catch (IOException ignored) {}
        }
    }

    private void uploadSftp(File file, String host, int port, String user, String password,
                            String remoteDir, String fingerprint) throws Exception {
        if (fingerprint == null || fingerprint.trim().isEmpty())
            throw new IOException("SFTP requiere la huella SHA-256 del servidor para verificar su identidad");
        final String expected = fingerprint.trim().replace(" ", "");
        JSch jsch = new JSch();
        Session session = jsch.getSession(user, host, port);
        session.setPassword(password);
        session.setHostKeyRepository(new PinnedHostKeyRepository(expected));
        session.setConfig("StrictHostKeyChecking", "yes");
        session.connect(15000);
        ChannelSftp channel = null;
        try {
            channel = (ChannelSftp) session.openChannel("sftp");
            channel.connect(15000);
            if (remoteDir != null && !remoteDir.trim().isEmpty() && !"/".equals(remoteDir.trim()))
                channel.cd(remoteDir.trim());
            channel.put(file.getAbsolutePath(), file.getName(), ChannelSftp.OVERWRITE);
        } finally {
            if (channel != null) channel.disconnect();
            session.disconnect();
        }
    }

    private static final class PinnedHostKeyRepository implements HostKeyRepository {
        private final String expected;
        PinnedHostKeyRepository(String expected) { this.expected = expected.startsWith("SHA256:") ? expected.substring(7) : expected; }
        @Override public int check(String host, byte[] key) {
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
                String actual = Base64.encodeToString(digest, Base64.NO_WRAP | Base64.NO_PADDING);
                return actual.equals(expected) ? OK : CHANGED;
            } catch (Exception e) { return CHANGED; }
        }
        @Override public void add(HostKey hostkey, com.jcraft.jsch.UserInfo ui) {}
        @Override public void remove(String host, String type) {}
        @Override public void remove(String host, String type, byte[] key) {}
        @Override public String getKnownHostsRepositoryID() { return "ROADGUARD pinned SHA-256"; }
        @Override public HostKey[] getHostKey() { return new HostKey[0]; }
        @Override public HostKey[] getHostKey(String host, String type) { return new HostKey[0]; }
    }
}
