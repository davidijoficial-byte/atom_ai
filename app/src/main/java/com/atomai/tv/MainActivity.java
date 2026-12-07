package com.atomai.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final int PICK_PLAYLIST = 4102;
    private static final String DEFAULT_PLAYLIST_URL = "http://192.168.0.172:8090/playlist.m3u";
    private final ArrayList<Channel> channels = new ArrayList<>();
    private final Set<String> favorites = new HashSet<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout channelList, rootLayout;
    private TextView status;
    private PlayerView playerView;
    private FrameLayout playerFrame;
    private View headerView, actionsView, listTitleView, channelScroll;
    private Button fullscreenButton, favoritesButton;
    private EditText searchInput;
    private boolean favoritesOnly = false;
    private boolean fullscreenMode = false;
    private ExoPlayer player;
    private Channel playing;
    private int fallbackAttempts = 0;
    private boolean switching = false;

    private static class Channel {
        String name, url, group, logo;
        Channel(String n, String u, String g, String l) { name=n; url=u; group=g; logo=l; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.rgb(8,12,24));
        getWindow().setNavigationBarColor(Color.rgb(8,12,24));
        buildInterface();
        loadSavedChannels();
        refreshChannels();
        importPlaylist(DEFAULT_PLAYLIST_URL,"Servidor local");
    }

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL); return t;
    }
    private Button button(String value) {
        Button b = new Button(this); b.setText(value); b.setTextColor(Color.WHITE);
        b.setAllCaps(false); b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(29,83,170)));
        return b;
    }

    private void buildInterface() {
        LinearLayout root = new LinearLayout(this); rootLayout = root; root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14),dp(10),dp(14),dp(8)); root.setBackgroundColor(Color.rgb(8,12,24));
        LinearLayout header = new LinearLayout(this); headerView = header; header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("MATCH",22,Color.WHITE); brand.setTypeface(null,1);
        TextView live = text("LIVE",22,Color.rgb(65,155,255)); live.setTypeface(null,1);
        header.addView(brand); header.addView(live);
        TextView subtitle = text("IPTV PLAYER · HASTA 4K SEGÚN FUENTE Y DISPOSITIVO",9,Color.LTGRAY);
        subtitle.setPadding(dp(10),0,0,0); header.addView(subtitle);
        root.addView(header,new LinearLayout.LayoutParams(-1,dp(42)));

        LinearLayout actions = new LinearLayout(this); actionsView = actions; actions.setOrientation(LinearLayout.HORIZONTAL);
        Button url = button("URL M3U"); url.setOnClickListener(v -> showUrlDialog());
        Button file = button("Archivo M3U"); file.setOnClickListener(v -> openPlaylistPicker());
        Button server = button("Xtream"); server.setOnClickListener(v -> showServerDialog());
        Button ftp = button("FTP"); ftp.setOnClickListener(v -> showFtpDialog());
        actions.addView(url,new LinearLayout.LayoutParams(0,dp(48),1));
        actions.addView(file,new LinearLayout.LayoutParams(0,dp(48),1));
        actions.addView(server,new LinearLayout.LayoutParams(0,dp(48),1));
        actions.addView(ftp,new LinearLayout.LayoutParams(0,dp(48),1));
        root.addView(actions);

        status = text("Añade una lista IPTV para comenzar",12,Color.LTGRAY);
        root.addView(status,new LinearLayout.LayoutParams(-1,dp(32)));

        playerView = new PlayerView(this);
        playerView.setUseController(true);
        playerView.setBackgroundColor(Color.BLACK);
        playerFrame = new FrameLayout(this);
        playerFrame.setBackgroundColor(Color.BLACK);
        playerFrame.addView(playerView,new FrameLayout.LayoutParams(-1,-1));
        fullscreenButton = button("⛶ Pantalla completa");
        FrameLayout.LayoutParams fullParams = new FrameLayout.LayoutParams(-2,dp(44),Gravity.TOP|Gravity.RIGHT);
        fullParams.setMargins(0,dp(8),dp(8),0);
        playerFrame.addView(fullscreenButton,fullParams);
        fullscreenButton.setOnClickListener(v -> toggleFullscreen());
        root.addView(playerFrame,new LinearLayout.LayoutParams(-1,0,0.9f));

        TextView listTitle = text("CANALES DISPONIBLES",14,Color.WHITE); listTitleView = listTitle; listTitle.setTypeface(null,1);
        listTitle.setPadding(0,dp(8),0,dp(5)); root.addView(listTitle);

        LinearLayout filters = new LinearLayout(this);
        searchInput = new EditText(this);
        searchInput.setSingleLine(true); searchInput.setTextColor(Color.WHITE);
        searchInput.setHintTextColor(Color.GRAY); searchInput.setHint("Buscar canal o categoría…");
        searchInput.setTextSize(14); searchInput.setPadding(dp(10),0,dp(10),0);
        searchInput.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(55,85,125)));
        filters.addView(searchInput,new LinearLayout.LayoutParams(0,dp(46),1));        favoritesButton = button("☆ Favoritos");
        favoritesButton.setOnClickListener(v -> {
            favoritesOnly=!favoritesOnly;
            favoritesButton.setText(favoritesOnly?"★ Ver todos":"☆ Favoritos");
            refreshChannels();
        });
        filters.addView(favoritesButton,new LinearLayout.LayoutParams(-2,dp(46)));
        root.addView(filters);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int st,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int st,int before,int count) { refreshChannels(); }
            @Override public void afterTextChanged(Editable e) {}
        });

        ScrollView scroll = new ScrollView(this); channelScroll = scroll;
        channelList = new LinearLayout(this); channelList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(channelList);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1.1f));
        setContentView(root);
        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override public void onPlayerError(PlaybackException error) { tryFallback(); }
        });
    }

    private void toggleFullscreen() {
        if (!fullscreenMode) {
            fullscreenMode = true;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            headerView.setVisibility(View.GONE); actionsView.setVisibility(View.GONE);
            status.setVisibility(View.GONE); listTitleView.setVisibility(View.GONE);
            searchInput.setVisibility(View.GONE); favoritesButton.setVisibility(View.GONE); channelScroll.setVisibility(View.GONE);
            rootLayout.setPadding(0,0,0,0);
            playerFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,-1));
            fullscreenButton.setText("✕ Salir de pantalla completa");
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } else {
            fullscreenMode = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            headerView.setVisibility(View.VISIBLE); actionsView.setVisibility(View.VISIBLE);
            status.setVisibility(View.VISIBLE); listTitleView.setVisibility(View.VISIBLE);
            searchInput.setVisibility(View.VISIBLE); favoritesButton.setVisibility(View.VISIBLE); channelScroll.setVisibility(View.VISIBLE);
            rootLayout.setPadding(dp(14),dp(10),dp(14),dp(8));
            playerFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,0,0.9f));
            fullscreenButton.setText("⛶ Pantalla completa");
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            getWindow().setStatusBarColor(Color.rgb(8,12,24));
            getWindow().setNavigationBarColor(Color.rgb(8,12,24));
        }
    }

    private void showUrlDialog() {
        EditText input = new EditText(this); input.setSingleLine(true); input.setHint("https://servidor/lista.m3u");
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this).setTitle("Importar lista M3U / M3U8").setView(input)
            .setNegativeButton("Cancelar",null).setPositiveButton("Importar",(d,w)->{
                String value=input.getText().toString().trim();
                if(!value.isEmpty()) importPlaylist(value,"Lista M3U");
            }).show();
    }

    private void openPlaylistPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"audio/x-mpegurl","application/vnd.apple.mpegurl","application/octet-stream","text/plain"});
        startActivityForResult(intent,PICK_PLAYLIST);
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==PICK_PLAYLIST && resultCode==RESULT_OK && data!=null && data.getData()!=null) {
            Uri uri=data.getData();
            try { getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch(Exception ignored) {}
            setStatus("Leyendo archivo M3U…");
            io.execute(() -> {
                try {
                    InputStream stream=getContentResolver().openInputStream(uri);
                    if(stream==null) throw new Exception("No se pudo abrir el archivo.");
                    BufferedReader reader=new BufferedReader(new InputStreamReader(stream,"UTF-8"));
                    ArrayList<Channel> found=parseM3u(reader); reader.close();
                    main.post(() -> addChannels(found,"Archivo local"));
                } catch(Exception e) { main.post(() -> setStatus("No se pudo leer el archivo: "+e.getMessage())); }
            });
        }
    }

    private void showServerDialog() {
        LinearLayout form = new LinearLayout(this); form.setPadding(dp(18),dp(8),dp(18),0); form.setOrientation(LinearLayout.VERTICAL);
        EditText host = field("Servidor o dominio (http:// o https://)");
        EditText port = field("Puerto (opcional)");
        EditText user = field("Usuario");
        EditText pass = field("Contraseña"); pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(host); form.addView(port); form.addView(user); form.addView(pass);
        new AlertDialog.Builder(this).setTitle("Conectar servidor IPTV").setView(form)
            .setNegativeButton("Cancelar",null).setPositiveButton("Conectar",(d,w)->{
                String h=host.getText().toString().trim(), p=port.getText().toString().trim();
                String u=user.getText().toString().trim(), pw=pass.getText().toString();
                if(h.isEmpty()||u.isEmpty()||pw.isEmpty()) { setStatus("Completa servidor, usuario y contraseña."); return; }
                String base = h.matches("^https?://.*") ? h : "http://"+h;
                if(!p.isEmpty() && !base.matches("^https?://[^/]+:[0-9]+.*")) base=base.replaceAll("/+$","")+":"+p;
                String playlist=base.replaceAll("/+$","")+"/get.php?username="+enc(u)+"&password="+enc(pw)+"&type=m3u_plus&output=ts";
                importPlaylist(playlist,"Servidor IPTV");
            }).show();
    }

    private void showFtpDialog() {
        android.content.SharedPreferences prefs=getSharedPreferences("matchlive_ftp",MODE_PRIVATE);
        LinearLayout form = new LinearLayout(this);
        form.setPadding(dp(18),dp(8),dp(18),0);
        form.setOrientation(LinearLayout.VERTICAL);
        EditText host = field("IP o dominio FTP (sin ftp://)");
        host.setText(prefs.getString("host",""));
        EditText port = field("Puerto (21 por defecto)");
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        port.setText(prefs.getString("port","21"));
        EditText user = field("Usuario FTP");
        user.setText(prefs.getString("user",""));
        EditText pass = field("Contraseña FTP");
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText path = field("Carpeta remota (por ejemplo / o /listas)");
        path.setText(prefs.getString("path","/"));
        form.addView(host); form.addView(port); form.addView(user); form.addView(pass); form.addView(path);
        new AlertDialog.Builder(this).setTitle("Conectar a servidor FTP").setView(form)
            .setNegativeButton("Cancelar",null).setPositiveButton("Buscar listas",(d,w)->{
                String h=host.getText().toString().trim().replaceFirst("(?i)^ftp://","");
                String p=port.getText().toString().trim();
                String u=user.getText().toString().trim();
                String pw=pass.getText().toString();
                String dir=path.getText().toString().trim();
                if(h.isEmpty()||u.isEmpty()||pw.isEmpty()) { setStatus("Completa IP/dominio, usuario y contraseña FTP."); return; }
                if(dir.isEmpty()) dir="/";
                int ftpPort=21;
                try { if(!p.isEmpty()) ftpPort=Integer.parseInt(p); } catch(Exception ignored) {}
                if(ftpPort<1||ftpPort>65535) { setStatus("El puerto debe estar entre 1 y 65535."); return; }
                final int selectedPort=ftpPort;
                final String selectedDir=dir;
                prefs.edit().putString("host",h).putString("port",String.valueOf(ftpPort))
                    .putString("user",u).putString("path",dir).apply();                setStatus("Conectando a "+h+":"+selectedPort+"…");
                io.execute(() -> {
                    FTPClient ftpClient=new FTPClient();
                    try {
                        ftpClient.setConnectTimeout(12000);
                        ftpClient.setDataTimeout(20000);
                        ftpClient.connect(h,selectedPort);
                        if(!ftpClient.login(u,pw)) throw new Exception("Usuario o contraseña FTP incorrectos.");
                        ftpClient.enterLocalPassiveMode();
                        ftpClient.setFileType(FTP.BINARY_FILE_TYPE);
                        FTPFile[] files=ftpClient.listFiles(selectedDir);
                        ArrayList<String> names=new ArrayList<>();
                        ArrayList<String> paths=new ArrayList<>();
                        for(FTPFile f:files) {
                            String lower=f.getName().toLowerCase(Locale.ROOT);
                            if(f.isFile() && (lower.endsWith(".m3u") || lower.endsWith(".m3u8"))) {
                                names.add(f.getName());
                                String base=selectedDir.endsWith("/")?selectedDir:selectedDir+"/";
                                paths.add(base+f.getName());
                            }
                        }
                        if(names.isEmpty()) throw new Exception("No se encontraron archivos .m3u o .m3u8 en esa carpeta.");
                        main.post(() -> new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Selecciona una playlist FTP")
                            .setItems(names.toArray(new String[0]),(dialog,which)->{
                                final String remotePath=paths.get(which);
                                setStatus("Descargando "+names.get(which)+" desde FTP…");
                                io.execute(() -> {
                                    try {
                                        InputStream stream=ftpClient.retrieveFileStream(remotePath);
                                        if(stream==null) throw new Exception("No se pudo descargar el archivo FTP.");
                                        BufferedReader reader=new BufferedReader(new InputStreamReader(stream,"UTF-8"));
                                        ArrayList<Channel> found=parseM3u(reader);
                                        reader.close();
                                        if(!ftpClient.completePendingCommand()) throw new Exception("La descarga FTP no terminó correctamente.");
                                        main.post(() -> addChannels(found,"FTP · "+names.get(which)));
                                    } catch(Exception ex) {
                                        main.post(() -> setStatus("Error al leer playlist FTP: "+ex.getMessage()));
                                    } finally {
                                        try { if(ftpClient.isConnected()) { ftpClient.logout(); ftpClient.disconnect(); } } catch(Exception ignored) {}
                                    }
                                });
                            }).setNegativeButton("Cancelar",(dialog,which)->{
                                io.execute(() -> { try { if(ftpClient.isConnected()) { ftpClient.logout(); ftpClient.disconnect(); } } catch(Exception ignored) {} });
                            }).show());
                    } catch(Exception ex) {
                        try { if(ftpClient.isConnected()) { ftpClient.logout(); ftpClient.disconnect(); } } catch(Exception ignored) {}
                        main.post(() -> setStatus("No se pudo conectar por FTP: "+ex.getMessage()));
                    }
                });
            }).show();
    }

    private EditText field(String hint) { EditText e=new EditText(this); e.setTextColor(Color.WHITE); e.setHintTextColor(Color.GRAY); e.setHint(hint); e.setSingleLine(true); return e; }
    private String enc(String s) { try { return URLEncoder.encode(s,"UTF-8"); } catch(Exception e) { return s; } }

    private void importPlaylist(String address,String label) {
        setStatus("Conectando y leyendo lista…");
        io.execute(() -> {
            HttpURLConnection c=null;
            try {
                c=(HttpURLConnection)new URL(address).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent","MATCHLIVE/1.1");
                int code=c.getResponseCode(); if(code<200||code>=300) throw new Exception("El servidor respondió "+code);
                BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"));
                ArrayList<Channel> found=parseM3u(r); r.close();
                main.post(() -> {
                    if ("Servidor local".equals(label)) channels.clear();
                    addChannels(found,label);
                });
            } catch(Exception e) { main.post(() -> setStatus("No se pudo importar: "+e.getMessage())); }
            finally { if(c!=null)c.disconnect(); }
        });
    }

    private void addChannels(ArrayList<Channel> found,String label) {
        if(found.isEmpty()) { setStatus("No se encontraron canales en la lista."); return; }
        channels.addAll(found); saveChannels(); refreshChannels();
        setStatus(found.size()+" canales añadidos · "+label);
    }

    private ArrayList<Channel> parseM3u(BufferedReader reader) throws Exception {
        ArrayList<Channel> result=new ArrayList<>(); String line,name=null,group="",logo="";
        while((line=reader.readLine())!=null) {
            line=line.trim().replace("\uFEFF","");
            if(line.startsWith("#EXTINF")) {
                int comma=line.lastIndexOf(',');
                name=comma>=0?line.substring(comma+1).trim():"Canal";
                group=attribute(line,"group-title");
                logo=attribute(line,"tvg-logo");
                String tvgName=attribute(line,"tvg-name");
                if((name==null||name.isEmpty())&&!tvgName.isEmpty()) name=tvgName;
            } else if(line.startsWith("#EXTGRP:")) {
                group=line.substring(8).trim();
            } else if(!line.isEmpty()&&!line.startsWith("#")&&name!=null) {
                if(line.startsWith("http://")||line.startsWith("https://")) result.add(new Channel(name,line,group,logo));
                name=null; group=""; logo="";
            }
        }
        return result;
    }

    private String attribute(String line,String key) {
        Matcher m=Pattern.compile("(?:^|\\s)"+Pattern.quote(key)+"=\"([^\"]*)\"",Pattern.CASE_INSENSITIVE).matcher(line);
        return m.find()?m.group(1):"";
    }

    private void saveChannels() {
        try {
            JSONArray a=new JSONArray();
            for(Channel c:channels) { JSONObject o=new JSONObject(); o.put("n",c.name);o.put("u",c.url);o.put("g",c.group);o.put("l",c.logo);a.put(o); }
            getSharedPreferences("matchlive",MODE_PRIVATE).edit().putString("channels",a.toString()).putStringSet("favorites",new HashSet<>(favorites)).apply();
        } catch(Exception ignored) {}
    }
    private void loadSavedChannels() {
        try {
            JSONArray a=new JSONArray(getSharedPreferences("matchlive",MODE_PRIVATE).getString("channels","[]"));
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);channels.add(new Channel(o.optString("n"),o.optString("u"),o.optString("g"),o.optString("l")));}
            favorites.addAll(getSharedPreferences("matchlive",MODE_PRIVATE).getStringSet("favorites",new HashSet<>()));
        } catch(Exception ignored) {}
    }

    private void refreshChannels() {
        if(channelList==null)return;
        channelList.removeAllViews();
        String query=searchInput==null?"":searchInput.getText().toString().trim().toLowerCase(Locale.ROOT);
        int shown=0;
        for(Channel c:channels) {
            boolean favorite=favorites.contains(c.url);
            if(favoritesOnly&&!favorite) continue;
            if(!query.isEmpty()&&!((c.name+" "+c.group).toLowerCase(Locale.ROOT).contains(query))) continue;
            LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
            TextView item=text("▶  "+c.name+(c.group.isEmpty()?"":"  ·  "+c.group),14,Color.WHITE);
            item.setPadding(dp(10),dp(7),dp(5),dp(7)); item.setBackgroundColor(Color.rgb(16,24,43));
            row.addView(item,new LinearLayout.LayoutParams(0,dp(46),1));
            Button star=button(favorite?"★":"☆"); star.setTextColor(favorite?Color.rgb(255,205,80):Color.WHITE);
            star.setOnClickListener(v->{if(favorites.contains(c.url))favorites.remove(c.url);else favorites.add(c.url);saveChannels();refreshChannels();});
            row.addView(star,new LinearLayout.LayoutParams(dp(54),dp(46)));
            item.setFocusable(true); item.setFocusableInTouchMode(true);
            item.setOnClickListener(v->play(c));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(48)); lp.bottomMargin=dp(3);
            channelList.addView(row,lp); shown++;
        }
        if(shown==0) {            TextView empty=text(channels.isEmpty()?"Importa una lista M3U para ver canales.":"No hay canales que coincidan con el filtro.",13,Color.LTGRAY);
            empty.setPadding(dp(8),dp(12),dp(8),dp(12)); channelList.addView(empty);
        }
    }

    private void play(Channel c) {
        playing=c; fallbackAttempts=0; switching=false;
        setStatus("Abriendo: "+c.name+" · reproducción adaptativa según la fuente");
        player.setMediaItem(MediaItem.fromUri(c.url)); player.prepare(); player.play();
    }
    private String key(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9áéíóúñ]","").replace("hd","").replace("fhd","");
    }
    private void tryFallback() {
        if(playing==null||switching) return;
        String target=key(playing.name); int current=channels.indexOf(playing);
        for(int step=1;step<channels.size();step++) {
            Channel candidate=channels.get((current+step)%channels.size());
            if(key(candidate.name).equals(target)&&!candidate.url.equals(playing.url)) {
                if(fallbackAttempts>=channels.size()) break;
                fallbackAttempts++; switching=true; playing=candidate;
                setStatus("Probando fuente alternativa…");
                player.setMediaItem(MediaItem.fromUri(candidate.url)); player.prepare(); player.play();
                switching=false; return;
            }
        }
        setStatus("La emisión ha fallado. Comprueba el enlace o la compatibilidad del formato.");
    }
    private void setStatus(String s) { if(status!=null) status.setText(s); }
    @Override public void onBackPressed() {
        if (fullscreenMode) { toggleFullscreen(); return; }
        if(player!=null&&player.isPlaying()) { player.pause(); }
        else super.onBackPressed();
    }
    @Override protected void onDestroy() {
        if(player!=null) { player.release(); player=null; }
        io.shutdownNow(); super.onDestroy();
    }
}