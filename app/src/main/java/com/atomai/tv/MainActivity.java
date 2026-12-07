package com.atomai.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.content.pm.ActivityInfo;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import android.text.InputType;
import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final ArrayList<Channel> channels = new ArrayList<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout channelList, rootLayout;
    private TextView status;
    private PlayerView playerView;
    private FrameLayout playerFrame;
    private View headerView, actionsView, listTitleView, channelScroll;
    private Button fullscreenButton;
    private boolean fullscreenMode = false;
    private ExoPlayer player;
    private Channel playing;
    private int fallbackAttempts = 0;
    private boolean switching = false;

    private static class Channel {
        String name, url, group;
        Channel(String n, String u, String g) { name=n; url=u; group=g; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.rgb(8,12,24));
        getWindow().setNavigationBarColor(Color.rgb(8,12,24));
        buildInterface();
        loadSavedChannels();
        refreshChannels();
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
        TextView subtitle = text("REPRODUCTOR IPTV UNIVERSAL",10,Color.LTGRAY);
        subtitle.setPadding(dp(12),0,0,0); header.addView(subtitle);
        root.addView(header,new LinearLayout.LayoutParams(-1,dp(42)));

        LinearLayout actions = new LinearLayout(this); actionsView = actions; actions.setOrientation(LinearLayout.HORIZONTAL);
        Button url = button("Importar URL M3U"); url.setOnClickListener(v -> showUrlDialog());
        Button server = button("Servidor IP / Puerto"); server.setOnClickListener(v -> showServerDialog());
        actions.addView(url,new LinearLayout.LayoutParams(0,dp(48),1));
        actions.addView(server,new LinearLayout.LayoutParams(0,dp(48),1));
        root.addView(actions);

        status = text("Añade una lista IPTV para comenzar",13,Color.LTGRAY);
        root.addView(status,new LinearLayout.LayoutParams(-1,dp(34)));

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
            status.setVisibility(View.GONE); listTitleView.setVisibility(View.GONE); channelScroll.setVisibility(View.GONE);
            rootLayout.setPadding(0,0,0,0);
            playerFrame.setLayoutParams(new LinearLayout.LayoutParams(-1,-1));
            fullscreenButton.setText("✕ Salir de pantalla completa");
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } else {
            fullscreenMode = false;
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            headerView.setVisibility(View.VISIBLE); actionsView.setVisibility(View.VISIBLE);
            status.setVisibility(View.VISIBLE); listTitleView.setVisibility(View.VISIBLE); channelScroll.setVisibility(View.VISIBLE);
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

    private void showServerDialog() {
        LinearLayout form = new LinearLayout(this); form.setPadding(dp(18),dp(8),dp(18),0); form.setOrientation(LinearLayout.VERTICAL);
        EditText host = field("IP o dominio del servidor");
        EditText port = field("Puerto (ej. 8080)");
        EditText user = field("Usuario");
        EditText pass = field("Contraseña"); pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(host); form.addView(port); form.addView(user); form.addView(pass);
        new AlertDialog.Builder(this).setTitle("Conectar servidor IPTV").setView(form)
            .setNegativeButton("Cancelar",null).setPositiveButton("Conectar",(d,w)->{
                String h=host.getText().toString().trim(), p=port.getText().toString().trim();
                String u=user.getText().toString().trim(), pw=pass.getText().toString();
                if(h.isEmpty()||p.isEmpty()||u.isEmpty()) { setStatus("Completa IP, puerto y usuario."); return; }
                String base = h.matches("^https?://.*") ? h : "http://"+h;
                if(!base.matches("^https?://[^/]+:[0-9]+.*")) base=base.replaceAll("/+$","")+":"+p;
                String playlist=base.replaceAll("/+$","")+"/get.php?username="+enc(u)+"&password="+enc(pw)+"&type=m3u_plus&output=ts";
                importPlaylist(playlist,"Servidor "+h+":"+p);
            }).show();
    }
    private EditText field(String hint) { EditText e=new EditText(this); e.setTextColor(Color.WHITE); e.setHintTextColor(Color.GRAY); e.setHint(hint); e.setSingleLine(true); return e; }
    private String enc(String s) { try { return URLEncoder.encode(s,"UTF-8"); } catch(Exception e) { return s; } }

    private void importPlaylist(String address,String label) {
        setStatus("Conectando y leyendo lista…");
        io.execute(() -> {
            HttpURLConnection c=null;
            try {
                c=(HttpURLConnection)new URL(address).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(25000);
                c.setRequestProperty("User-Agent","MATCHLIVE/1.0");
                int code=c.getResponseCode(); if(code<200||code>=300) throw new Exception("El servidor respondió "+code);
                BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"));
                ArrayList<Channel> found=parseM3u(r); r.close();
                main.post(() -> {
                    if(found.isEmpty()) { setStatus("No se encontraron canales en esa lista."); return; }
                    channels.addAll(found); saveChannels(); refreshChannels();
                    setStatus(found.size()+" canales importados · "+label);
                });
            } catch(Exception e) { main.post(() -> setStatus("No se pudo importar: "+e.getMessage())); }
            finally { if(c!=null)c.disconnect(); }
        });
    }

    private ArrayList<Channel> parseM3u(BufferedReader reader) throws Exception {
        ArrayList<Channel> result=new ArrayList<>(); String line, name=null, group="";
        while((line=reader.readLine())!=null) {
            line=line.trim();
            if(line.startsWith("#EXTINF")) {
                int comma=line.lastIndexOf(','); name=comma>=0?line.substring(comma+1).trim():"Canal";
                int g=line.indexOf("group-title=\"");
                if(g>=0) { int start=g+13, end=line.indexOf('"',start); if(end>start) group=line.substring(start,end); }
            } else if(!line.isEmpty()&&!line.startsWith("#")&&name!=null) {
                if(line.startsWith("http://")||line.startsWith("https://")) result.add(new Channel(name,line,group));
                name=null; group="";
            }
        }
        return result;
    }

    private void saveChannels() {
        try {
            JSONArray a=new JSONArray();
            for(Channel c:channels) { JSONObject o=new JSONObject(); o.put("n",c.name);o.put("u",c.url);o.put("g",c.group);a.put(o); }
            getSharedPreferences("matchlive",MODE_PRIVATE).edit().putString("channels",a.toString()).apply();
        } catch(Exception ignored) {}
    }
    private void loadSavedChannels() {
        try {
            JSONArray a=new JSONArray(getSharedPreferences("matchlive",MODE_PRIVATE).getString("channels","[]"));
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);channels.add(new Channel(o.optString("n"),o.optString("u"),o.optString("g")));}
        } catch(Exception ignored) {}
    }
    private void refreshChannels() {
        channelList.removeAllViews();
        for(Channel c:channels) {
            TextView item=text("▶   "+c.name+(c.group.isEmpty()?"":"   ·   "+c.group),14,Color.WHITE);
            item.setPadding(dp(10),dp(7),dp(10),dp(7));
            item.setBackgroundColor(Color.rgb(16,24,43));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(44)); lp.bottomMargin=dp(3);
            item.setOnClickListener(v->play(c)); channelList.addView(item,lp);
        }
        if(channels.isEmpty()) setStatus("Añade una lista IPTV para comenzar");
    }
    private void play(Channel c) {
        playing=c; fallbackAttempts=0; switching=false;
        setStatus("Reproduciendo: "+c.name);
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
                setStatus("SmartStream: probando fuente alternativa…");
                player.setMediaItem(MediaItem.fromUri(candidate.url)); player.prepare(); player.play();
                switching=false; return;
            }
        }
        setStatus("La emisión ha fallado y no hay otra fuente coincidente en tus listas.");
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