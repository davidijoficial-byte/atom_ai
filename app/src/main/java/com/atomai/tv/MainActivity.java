package com.atomai.tv;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.RecognitionListener;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaRecorder;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    private static final int REQUEST_AUDIO = 410;
    private static final String KEY_ALIAS = "atom_ai_brave_key_v1";
    private static final String PREFS = "atom_ai_secure_settings";
    

    private TextView status, transcript;
    private AnimatedOrb orb;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private EditText apiKeyInput;
    private Button micButton, sendButton;
    private EditText messageInput;
    private boolean ttsReady = false;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final JSONArray conversation = new JSONArray();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean waitingForSpeechResult = false;
    private MediaRecorder mediaRecorder;
    private File audioFile;
    private boolean recordingAudio = false;
    private boolean requestInProgress = false;
    private final Runnable speechTimeout = () -> {
        if (waitingForSpeechResult) {
            waitingForSpeechResult = false;
            if (recognizer != null) recognizer.cancel();
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                status.setText("El reconocimiento de voz no ha respondido. Vuelve a intentarlo o escribe tu pregunta."); orb.setMode(4);
            } else {
                status.setText("Necesito permiso para usar el micrófono.");
                transcript.setText("Concede el permiso de micrófono e inténtalo otra vez.");
                orb.setMode(4);
            }
        }
    };

    private static class AnimatedOrb extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long started = System.currentTimeMillis();
        private volatile int mode = 0; // 0 reposo, 1 escucha, 2 piensa, 3 habla, 4 error
        AnimatedOrb(Context context) { super(context); }
        void setMode(int value) { mode = value; postInvalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float elapsed = System.currentTimeMillis() - started;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float speed = mode == 1 ? 250f : mode == 2 ? 520f : mode == 3 ? 155f : 420f;
            float amplitude = mode == 1 ? .13f : mode == 2 ? .075f : mode == 3 ? .16f : .045f;
            float pulse = 1f + amplitude * (float)Math.sin(elapsed / speed);
            float radius = Math.min(getWidth(), getHeight()) * 0.34f * pulse;
            int c1 = mode == 1 ? Color.rgb(90,235,255) : mode == 2 ? Color.rgb(211,125,255) : mode == 3 ? Color.rgb(154,190,255) : mode == 4 ? Color.rgb(255,105,130) : Color.rgb(112,132,255);
            int c2 = mode == 1 ? Color.rgb(45,150,255) : mode == 2 ? Color.rgb(128,70,220) : mode == 3 ? Color.rgb(180,90,255) : mode == 4 ? Color.rgb(180,45,75) : Color.rgb(92,62,204);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(mode == 1 ? 2.8f : 1.6f);
            paint.setColor(Color.argb(mode == 1 ? 150 : 75, Color.red(c1), Color.green(c1), Color.blue(c1)));
            canvas.drawCircle(cx, cy, radius * 1.48f, paint);
            paint.setStrokeWidth(1f);
            paint.setColor(Color.argb(65, Color.red(c2), Color.green(c2), Color.blue(c2)));
            canvas.drawCircle(cx, cy, radius * 1.68f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx-radius*.24f, cy-radius*.30f, radius*1.35f,
                new int[]{Color.rgb(238,240,255), c1, c2, Color.argb(0,20,20,70)},
                new float[]{0f,.25f,.68f,1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(mode == 3 ? 4f : 2.4f);
            paint.setColor(Color.argb(155, Color.red(c1), Color.green(c1), Color.blue(c1)));
            canvas.drawArc(cx-radius*1.22f, cy-radius*1.22f, cx+radius*1.22f, cy+radius*1.22f,
                elapsed/(mode == 2 ? 9f : 18f) % 360f, mode == 1 ? 145f : 105f, false, paint);
            paint.setStyle(Paint.Style.FILL);
            postInvalidateDelayed(80);
        }
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(42, 18, 42, 18);
        root.setBackgroundColor(Color.rgb(7, 9, 22));

        root.setPadding(64, 24, 64, 24);

        TextView eyebrow = new TextView(this);
        eyebrow.setText("TU ASISTENTE INTELIGENTE");
        eyebrow.setTextColor(Color.rgb(132, 145, 255));
        eyebrow.setTextSize(13);
        eyebrow.setLetterSpacing(0.22f);
        eyebrow.setGravity(Gravity.CENTER);

        TextView title = new TextView(this);
        title.setText("ATOM AI");
        title.setTextColor(Color.WHITE);
        title.setTextSize(38);
        title.setLetterSpacing(0.12f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);

        TextView tagline = new TextView(this);
        tagline.setText("PREGUNTA. IMAGINA. DESCUBRE.");
        tagline.setTextColor(Color.rgb(128, 139, 173));
        tagline.setTextSize(12);
        tagline.setLetterSpacing(0.16f);
        tagline.setGravity(Gravity.CENTER);
        tagline.setPadding(0, 0, 0, 4);

        orb = new AnimatedOrb(this);
        orb.setLayoutParams(new LinearLayout.LayoutParams(260, 210));

        status = new TextView(this);
        status.setText("Hola, estoy aquí. ¿En qué puedo ayudarte?");
        status.setTextColor(Color.WHITE);
        status.setTextSize(22);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 4, 0, 12);

        transcript = new TextView(this);
        transcript.setText("Primero configura tu clave de Brave Search.");
        transcript.setTextColor(Color.rgb(174, 183, 210));
        transcript.setTextSize(17);
        transcript.setGravity(Gravity.CENTER);
        transcript.setPadding(0, 0, 0, 12);
        transcript.setMinHeight(44);

        apiKeyInput = new EditText(this);
        apiKeyInput.setSingleLine(true);
        apiKeyInput.setTextSize(16);
        apiKeyInput.setHint("Pega aquí tu clave API de Brave");
        apiKeyInput.setHintTextColor(Color.rgb(130, 140, 170));
        apiKeyInput.setTextColor(Color.WHITE);
        apiKeyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiKeyInput.setSelectAllOnFocus(true);
        apiKeyInput.setFocusable(true);
        apiKeyInput.setFocusableInTouchMode(true);

        Button saveButton = new Button(this);
        saveButton.setText("GUARDAR CLAVE  ✓");
        saveButton.setFocusable(true);
        saveButton.setAllCaps(false);
        saveButton.setOnClickListener(v -> saveApiKey());

        micButton = new Button(this);
        micButton.setText("◉   HABLAR CON ATOM");
        micButton.setTextSize(19);
        micButton.setAllCaps(false);
        micButton.setFocusable(true);
        micButton.setOnClickListener(v -> listen());

        root.addView(eyebrow);
        root.addView(title);
        root.addView(tagline);
        root.addView(orb);
        root.addView(status);
        root.addView(transcript);

        messageInput = new EditText(this);
        messageInput.setSingleLine(true);
        messageInput.setTextSize(17);
        messageInput.setHint("Escribe tu pregunta a ATOM…");
        messageInput.setHintTextColor(Color.rgb(130, 140, 170));
        messageInput.setTextColor(Color.WHITE);
        messageInput.setPadding(18, 10, 18, 10);
        messageInput.setFocusable(true);
        messageInput.setFocusableInTouchMode(true);
        messageInput.setOnEditorActionListener((v, actionId, event) -> {
            sendTypedMessage();
            return true;
        });

        sendButton = new Button(this);
        sendButton.setText("ENVIAR");
        sendButton.setAllCaps(false);
        sendButton.setFocusable(true);
        sendButton.setOnClickListener(v -> sendTypedMessage());

        LinearLayout messageRow = new LinearLayout(this);
        messageRow.setOrientation(LinearLayout.HORIZONTAL);
        messageRow.setGravity(Gravity.CENTER);
        messageRow.addView(messageInput, new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        messageRow.addView(sendButton);

        TextView settingsLabel = new TextView(this);
        settingsLabel.setText("CONFIGURACIÓN DE BÚSQUEDA WEB");
        settingsLabel.setTextColor(Color.rgb(132, 145, 255));
        settingsLabel.setTextSize(12);
        settingsLabel.setLetterSpacing(0.12f);
        settingsLabel.setPadding(0, 8, 0, 0);

        root.addView(messageRow);
        root.addView(settingsLabel);
        root.addView(apiKeyInput, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(saveButton);
        root.addView(micButton);
        ScrollView screen = new ScrollView(this);
        screen.setFillViewport(true);
        screen.setBackgroundColor(Color.rgb(7, 9, 22));
        screen.addView(root);
        setContentView(screen);

        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("es", "ES"));
                tts.setSpeechRate(0.90f);
                ttsReady = true;
                tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) { runOnUiThread(() -> orb.setMode(3)); }
                    @Override public void onDone(String utteranceId) { runOnUiThread(() -> orb.setMode(0)); }
                    @Override public void onError(String utteranceId) { runOnUiThread(() -> orb.setMode(0)); }
                });
            }
        });

        if (hasSavedApiKey()) {
            apiKeyInput.setHint("Clave de Brave guardada de forma cifrada");
            transcript.setText("Brave configurado. Pulsa HABLAR para conversar.");
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { status.setText("Te escucho…"); orb.setMode(1); }
                public void onBeginningOfSpeech() { }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] b) { }
                public void onEndOfSpeech() {
                    status.setText("Procesando tu voz…"); orb.setMode(2);
                    mainHandler.removeCallbacks(speechTimeout);
                    mainHandler.postDelayed(speechTimeout, 12000);
                }
                public void onError(int error) {
                    waitingForSpeechResult = false;
                    mainHandler.removeCallbacks(speechTimeout);
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        status.setText("El reconocimiento de voz no está disponible. Prueba el dictado del teclado o escribe tu pregunta."); orb.setMode(4);
                    } else {
                        status.setText("Necesito permiso para usar el micrófono."); orb.setMode(4);
                    }
                }
                public void onResults(Bundle b) {
                    waitingForSpeechResult = false;
                    mainHandler.removeCallbacks(speechTimeout);
                    ArrayList<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (results != null && !results.isEmpty()) {
                        String said = results.get(0);
                        transcript.setText("Tú: " + said);
                        askBrave(said);
                    } else {
                        status.setText("No he podido interpretar lo que has dicho. Inténtalo otra vez.");
                    }
                }
                public void onPartialResults(Bundle b) { }
                public void onEvent(int type, Bundle p) { }
            });
        }
    }

    private boolean hasSavedApiKey() {
        return getPreferences(MODE_PRIVATE).contains("brave_key");
    }

    private SecretKey getOrCreateEncryptionKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build());
        return generator.generateKey();
    }

    private void saveApiKey() {
        String key = apiKeyInput.getText().toString().trim();
        if (key.isEmpty()) {
            status.setText("Introduce primero tu clave API.");
            return;
        }
        try {
            SecretKey secret = getOrCreateEncryptionKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secret);
            byte[] encrypted = cipher.doFinal(key.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            getPreferences(MODE_PRIVATE).edit()
                .putString("gemini_key", Base64.encodeToString(combined, Base64.NO_WRAP))
                .apply();
            apiKeyInput.setText("");
            apiKeyInput.setHint("Clave guardada de forma cifrada");
            status.setText("Clave de Brave guardada de forma segura.");
            transcript.setText("Ya puedes pulsar HABLAR para buscar en Internet con ATOM AI.");
            micButton.requestFocus();
        } catch (Exception e) {
            status.setText("No se pudo guardar la clave. Inténtalo de nuevo.");
        }
    }

    private String readApiKey() throws Exception {
        String stored = getPreferences(MODE_PRIVATE).getString("gemini_key", null);
        if (stored == null) return null;
        byte[] combined = Base64.decode(stored, Base64.NO_WRAP);
        byte[] iv = new byte[12];
        byte[] encrypted = new byte[combined.length - iv.length];
        System.arraycopy(combined, 0, iv, 0, iv.length);
        System.arraycopy(combined, iv.length, encrypted, 0, encrypted.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateEncryptionKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }

    private void sendTypedMessage() {
        String question = messageInput.getText().toString().trim();
        if (question.isEmpty()) return;
        messageInput.setText("");
        transcript.setText("Tú: " + question);
        askBrave(question);
    }

    private void listen() {
        if (recordingAudio) {
            stopAudioRecording();
            return;
        }
        if (getPreferences(MODE_PRIVATE).getString("gemini_key", null) == null) {
            status.setText("Primero introduce y guarda tu clave API de Brave Search.");
            apiKeyInput.requestFocus();
            return;
        }
        if (recognizer == null) {
            status.setText("Este dispositivo no incluye reconocimiento de voz. Prueba el dictado del teclado o escribe tu pregunta."); orb.setMode(4);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        waitingForSpeechResult = true;
        mainHandler.removeCallbacks(speechTimeout);
        mainHandler.postDelayed(speechTimeout, 20000);
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            waitingForSpeechResult = false;
            mainHandler.removeCallbacks(speechTimeout);
            status.setText("No se pudo iniciar el reconocimiento de voz. Vuelve a intentarlo."); orb.setMode(4);
        }
    }

    private void startAudioRecording(String message) {
        if (recordingAudio || requestInProgress) return;
        try {
            if (recognizer != null) recognizer.cancel();
            audioFile = File.createTempFile("atom_voice_", ".aac", getCacheDir());
            mediaRecorder = new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mediaRecorder.setAudioSamplingRate(16000);
            mediaRecorder.setAudioEncodingBitRate(64000);
            mediaRecorder.setOutputFile(audioFile.getAbsolutePath());
            mediaRecorder.prepare();
            mediaRecorder.start();
            recordingAudio = true;
            micButton.setText("■  DETENER");
            status.setText("Te estoy escuchando…");
            transcript.setText(message + " Habla y pulsa DETENER cuando termines.");
            orb.setMode(1);
            mainHandler.postDelayed(() -> {
                if (recordingAudio) stopAudioRecording();
            }, 30000);
        } catch (Exception e) {
            recordingAudio = false;
            if (mediaRecorder != null) {
                try { mediaRecorder.release(); } catch (Exception ignored) { }
                mediaRecorder = null;
            }
            micButton.setText("◉   HABLAR CON ATOM");
            status.setText("No se pudo activar el micrófono. Comprueba el permiso y la conexión del micrófono.");
            orb.setMode(4);
            if (audioFile != null) audioFile.delete();
        }
    }

    private void stopAudioRecording() {
        if (!recordingAudio) return;
        recordingAudio = false;
        boolean valid = false;
        try {
            mediaRecorder.stop();
            valid = audioFile != null && audioFile.exists() && audioFile.length() > 1000;
        } catch (Exception ignored) {
            status.setText("No se ha grabado audio suficiente. Inténtalo otra vez.");
            orb.setMode(4);
        } finally {
            if (mediaRecorder != null) {
                try { mediaRecorder.reset(); } catch (Exception ignored) { }
                try { mediaRecorder.release(); } catch (Exception ignored) { }
                mediaRecorder = null;
            }
            micButton.setText("◉   HABLAR CON ATOM");
        }
        if (valid) status.setText("El reconocimiento de voz no está disponible en este dispositivo. Prueba el dictado del teclado o escribe tu pregunta."); orb.setMode(4);
        else if (audioFile != null) audioFile.delete();
    }

    private void askGeminiAudio(File file) {
        if (requestInProgress) return;
        requestInProgress = true;
        micButton.setEnabled(false);
        sendButton.setEnabled(false);
        status.setText("Procesando tu voz con Gemini…");
        transcript.setText("Estoy convirtiendo tu mensaje de voz en una respuesta.");
        orb.setMode(2);
        network.execute(() -> {
            try {
                String apiKey = readApiKey();
                if (apiKey == null || apiKey.isEmpty()) throw new Exception("MISSING_KEY");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (FileInputStream input = new FileInputStream(file)) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
                }
                String encoded = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
                JSONObject audioPart = new JSONObject()
                    .put("inlineData", new JSONObject().put("mimeType", "audio/aac").put("data", encoded));
                JSONArray parts = new JSONArray()
                    .put(new JSONObject().put("text", "Escucha este audio en español. Transcribe mentalmente lo que pide el usuario y responde directamente. Si no se entiende, pide que lo repita."))
                    .put(audioPart);
                JSONObject userMessage = new JSONObject().put("role", "user").put("parts", parts);
                JSONArray contents = new JSONArray();
                synchronized (conversation) {
                    for (int i = 0; i < conversation.length(); i++) contents.put(conversation.getJSONObject(i));
                }
                contents.put(userMessage);
                JSONObject body = new JSONObject().put("contents", contents)
                    .put("generationConfig", new JSONObject().put("maxOutputTokens", 700));
                JSONObject response = generateGemini(body, apiKey);
                JSONArray candidates = response.optJSONArray("candidates");
                if (candidates == null || candidates.length() == 0) throw new Exception("NO_CANDIDATE");
                JSONArray responseParts = candidates.getJSONObject(0).getJSONObject("content").getJSONArray("parts");
                StringBuilder answerBuilder = new StringBuilder();
                for (int i = 0; i < responseParts.length(); i++) answerBuilder.append(responseParts.getJSONObject(i).optString("text", ""));
                String answer = answerBuilder.toString().trim();
                if (answer.isEmpty()) throw new Exception("EMPTY_RESPONSE");
                synchronized (conversation) {
                    conversation.put(new JSONObject().put("role", "user").put("parts", new JSONArray().put(new JSONObject().put("text", "[Mensaje de voz]"))));
                    conversation.put(new JSONObject().put("role", "model").put("parts", new JSONArray().put(new JSONObject().put("text", answer))));
                    while (conversation.length() > 12) conversation.remove(0);
                }
                runOnUiThread(() -> {
                    transcript.setText("Mensaje de voz recibido");
                    status.setText(answer);
                    orb.setMode(3);
                    if (ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "atom-ai-reply");
                    else orb.setMode(0);
                });
            } catch (Exception e) {
                String detail = friendlyError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                runOnUiThread(() -> { status.setText(detail); transcript.setText("No se ha podido procesar tu mensaje de voz. Puedes intentarlo de nuevo o escribirlo."); orb.setMode(4); });
            } finally {
                if (file != null) file.delete();
                requestInProgress = false;
                runOnUiThread(() -> { micButton.setEnabled(true); sendButton.setEnabled(true); });
            }
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_AUDIO && grantResults.length > 0 &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            listen();
        } else if (requestCode == REQUEST_AUDIO) {
            status.setText("Necesito permiso para usar el micrófono.");
        }
    }

    private void askBrave(String question) {
        if (requestInProgress) return;
        requestInProgress = true;
        micButton.setEnabled(false);
        sendButton.setEnabled(false);
        status.setText("Buscando en Internet con Brave…");
        transcript.setText("Consultando fuentes actuales y preparando la respuesta.");
        orb.setMode(2);
        network.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String apiKey = readApiKey();
                if (apiKey == null || apiKey.isEmpty()) throw new Exception("MISSING_KEY");

                JSONArray messages = new JSONArray();
                messages.put(new JSONObject()
                    .put("role", "system")
                    .put("content", "Eres ATOM AI, un asistente en español. Responde de forma clara, útil y natural. Utiliza la búsqueda web integrada para verificar información actual. Distingue hechos de opiniones, no inventes datos y proporciona fuentes o enlaces cuando estén disponibles."));
                synchronized (conversation) {
                    for (int i = 0; i < conversation.length(); i++) {
                        messages.put(conversation.getJSONObject(i));
                    }
                }
                messages.put(new JSONObject().put("role", "user").put("content", question));

                JSONObject body = new JSONObject()
                    .put("model", "brave")
                    .put("stream", false)
                    .put("messages", messages);

                URL url = new URL("https://api.search.brave.com/res/v1/chat/completions");
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(60000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("X-Subscription-Token", apiKey);
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
                String responseText = readStream(stream);
                if (code < 200 || code >= 300) throw new Exception("BRAVE_HTTP " + code + ": " + responseText);

                JSONObject response = new JSONObject(responseText);
                JSONArray choices = response.optJSONArray("choices");
                if (choices == null || choices.length() == 0) throw new Exception("EMPTY_RESPONSE");
                String answer = choices.getJSONObject(0).optJSONObject("message").optString("content", "").trim();
                if (answer.isEmpty()) throw new Exception("EMPTY_RESPONSE");

                synchronized (conversation) {
                    conversation.put(new JSONObject().put("role", "user").put("content", question));
                    conversation.put(new JSONObject().put("role", "assistant").put("content", answer));
                    while (conversation.length() > 12) conversation.remove(0);
                }

                runOnUiThread(() -> {
                    transcript.setText("Respuesta de Brave Search");
                    status.setText(answer);
                    orb.setMode(3);
                    if (ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "atom-ai-reply");
                    else orb.setMode(0);
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                String detail = friendlyError(message);
                runOnUiThread(() -> {
                    status.setText(detail);
                    orb.setMode(4);
                    transcript.setText("No se ha podido completar la búsqueda. Comprueba la clave de Brave y la conexión a Internet.");
                });
            } finally {
                if (connection != null) connection.disconnect();
                requestInProgress = false;
                runOnUiThread(() -> { micButton.setEnabled(true); sendButton.setEnabled(true); });
            }
        });
    }

    private JSONObject generateGemini(JSONObject body, String apiKey) throws Exception {
        String[] models = new String[]{MODEL, "gemini-3.8-flash"};
        String lastError = "No se pudo conectar con Gemini.";
        for (String model : models) {
            for (int attempt = 0; attempt < 3; attempt++) {
                HttpURLConnection connection = null;
                try {
                    URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent");
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(25000);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    connection.setRequestProperty("x-goog-api-key", apiKey);
                    byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                    try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
                    int code = connection.getResponseCode();
                    InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
                    String responseText = readStream(stream);
                    if (code >= 200 && code < 300) return new JSONObject(responseText);
                    lastError = "HTTP " + code + ": " + responseText;
                    if (code == 404) break;
                    if (code == 429 || code == 503) {
                        if (attempt < 2) {
                            try { Thread.sleep(700L * (attempt + 1)); } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                throw new Exception("La solicitud fue cancelada.");
                            }
                            continue;
                        }
                    }
                    throw new Exception(lastError);
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        }
        throw new Exception(lastError);
    }

    private String friendlyError(String message) {
        if ("MISSING_KEY".equals(message)) return "Configura primero tu clave API de Brave Search.";
        if (message.startsWith("BRAVE_HTTP ")) {\n            int separator = message.indexOf(": ");\n            String code = separator > 0 ? message.substring(11, separator) : message.substring(11);\n            String raw = separator > 0 ? message.substring(separator + 2) : "";\n            if ("401".equals(code) || "403".equals(code)) return "Brave no acepta la clave API (HTTP " + code + "). Comprueba que sea correcta.";\n            if ("429".equals(code)) return "Se ha alcanzado el límite gratuito de Brave. No se realizará ningún cargo automático; espera a que se renueven los créditos.";\n            return "Error de Brave Search (HTTP " + code + "). " + raw;\n        }\n        if (message.startsWith("HTTP ")) {
            int separator = message.indexOf(": ");
            String code = separator > 0 ? message.substring(5, separator) : message.substring(5);
            String raw = separator > 0 ? message.substring(separator + 2) : "";
            String detail = "";
            try {
                JSONObject errorJson = new JSONObject(raw);
                JSONObject error = errorJson.optJSONObject("error");
                if (error != null) detail = error.optString("message", "");
            } catch (Exception ignored) { }
            if (detail.isEmpty()) detail = raw;
            if (detail.length() > 220) detail = detail.substring(0, 220) + "…";
            if ("400".equals(code) || "401".equals(code) || "403".equals(code)) {
                return "Gemini rechaza la solicitud (HTTP " + code + "). " +
                    (detail.isEmpty() ? "Comprueba que la clave API sea válida y tenga Gemini API habilitada." : detail);
            }
            if ("404".equals(code)) return "No se encuentra el modelo de Gemini (HTTP 404). " + detail;
            if ("429".equals(code)) return "Límite de uso de Gemini alcanzado (HTTP 429). Espera y vuelve a intentarlo. " + detail;
            return "Error de Gemini (HTTP " + code + "). " + detail;
        }
        if (message.contains("timed out") || message.contains("timeout")) {
            return "La búsqueda en Internet ha agotado el tiempo de espera. Comprueba la conexión y vuelve a intentarlo.";
        }
        if (message.contains("Unable to resolve host") || message.contains("UnknownHost")) {
            return "El televisor no puede acceder a Internet o resolver el servidor de búsqueda. Comprueba la conexión Wi-Fi.";
        }
        if (message.contains("CLEARTEXT")) return "La conexión segura con Gemini ha sido bloqueada por Android.";
        if (message.contains("Keystore") || message.contains("keystore") || message.contains("AEADBadTag")) {
            return "No se puede descifrar la clave guardada. Vuelve a introducir tu clave de Brave y pulsa GUARDAR CLAVE.";
        }
        return "Error de conexión: " + message;
    }

    private void conversationSafeRemoveLastUser() {
        synchronized (conversation) {
            if (conversation.length() > 0) conversation.remove(conversation.length() - 1);
        }
    }

    private String readStream(InputStream stream) throws Exception {
        if (stream == null) return "";
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) text.append(line);
        }
        return text.toString();
    }

    @Override protected void onDestroy() {
        recordingAudio = false;
        if (mediaRecorder != null) {
            try { mediaRecorder.stop(); } catch (Exception ignored) { }
            try { mediaRecorder.release(); } catch (Exception ignored) { }
            mediaRecorder = null;
        }
        if (audioFile != null) audioFile.delete();
        if (recognizer != null) recognizer.destroy();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        network.shutdownNow();
        super.onDestroy();
    }
}
