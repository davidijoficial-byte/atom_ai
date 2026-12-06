package com.atomai.tv;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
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
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.Typeface;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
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
    private static final String KEY_ALIAS = "atom_ai_api_key_v1";
    private static final String PREFS = "atom_ai_secure_settings";
    private static final String MODEL = "gemini-3.8-flash";

    private TextView status, transcript;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private EditText apiKeyInput;
    private Button micButton;
    private boolean ttsReady = false;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final JSONArray conversation = new JSONArray();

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

        TextView title = new TextView(this);
        title.setText("ATOM AI");
        title.setTextColor(Color.WHITE);
        title.setTextSize(32);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);

        TextView orb = new TextView(this);
        orb.setText("◉");
        orb.setTextColor(Color.rgb(116, 128, 255));
        orb.setTextSize(88);
        orb.setGravity(Gravity.CENTER);

        status = new TextView(this);
        status.setText("Hola, estoy aquí. ¿En qué puedo ayudarte?");
        status.setTextColor(Color.WHITE);
        status.setTextSize(21);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 4, 0, 12);

        transcript = new TextView(this);
        transcript.setText("Primero configura tu clave de Gemini.");
        transcript.setTextColor(Color.rgb(174, 183, 210));
        transcript.setTextSize(16);
        transcript.setGravity(Gravity.CENTER);
        transcript.setPadding(0, 0, 0, 12);

        apiKeyInput = new EditText(this);
        apiKeyInput.setSingleLine(true);
        apiKeyInput.setTextSize(16);
        apiKeyInput.setHint("Pega aquí tu clave API de Gemini");
        apiKeyInput.setHintTextColor(Color.rgb(130, 140, 170));
        apiKeyInput.setTextColor(Color.WHITE);
        apiKeyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiKeyInput.setSelectAllOnFocus(true);
        apiKeyInput.setFocusable(true);
        apiKeyInput.setFocusableInTouchMode(true);

        Button saveButton = new Button(this);
        saveButton.setText("GUARDAR CLAVE");
        saveButton.setFocusable(true);
        saveButton.setOnClickListener(v -> saveApiKey());

        micButton = new Button(this);
        micButton.setText("🎙  HABLAR");
        micButton.setTextSize(18);
        micButton.setFocusable(true);
        micButton.setOnClickListener(v -> listen());

        root.addView(title);
        root.addView(orb);
        root.addView(status);
        root.addView(transcript);
        root.addView(apiKeyInput, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(saveButton);
        root.addView(micButton);
        setContentView(root);

        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("es", "ES"));
                tts.setSpeechRate(0.90f);
                ttsReady = true;
            }
        });

        if (hasSavedApiKey()) {
            apiKeyInput.setHint("Clave guardada de forma cifrada");
            transcript.setText("Clave configurada. Pulsa HABLAR para conversar.");
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { status.setText("Te escucho…"); }
                public void onBeginningOfSpeech() { }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] b) { }
                public void onEndOfSpeech() { status.setText("Estoy pensando…"); }
                public void onError(int error) {
                    status.setText("No he podido escucharte. Comprueba el permiso del micrófono e inténtalo otra vez.");
                }
                public void onResults(Bundle b) {
                    ArrayList<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (results != null && !results.isEmpty()) {
                        String said = results.get(0);
                        transcript.setText("Tú: " + said);
                        askGemini(said);
                    }
                }
                public void onPartialResults(Bundle b) { }
                public void onEvent(int type, Bundle p) { }
            });
        }
    }

    private boolean hasSavedApiKey() {
        return getPreferences(MODE_PRIVATE).contains("gemini_key");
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
            status.setText("Clave guardada de forma segura.");
            transcript.setText("Ya puedes pulsar HABLAR para conversar con ATOM AI.");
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

    private void listen() {
        if (getPreferences(MODE_PRIVATE).getString("gemini_key", null) == null) {
            status.setText("Primero introduce y guarda tu clave API de Gemini.");
            apiKeyInput.requestFocus();
            return;
        }
        if (recognizer == null) {
            status.setText("El reconocimiento de voz no está disponible en este dispositivo.");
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
        recognizer.startListening(intent);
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

    private void askGemini(String question) {
        status.setText("ATOM está pensando…");
        network.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String apiKey = readApiKey();
                if (apiKey == null || apiKey.isEmpty()) throw new Exception("MISSING_KEY");

                JSONObject userMessage = new JSONObject();
                userMessage.put("role", "user");
                JSONArray userParts = new JSONArray();
                userParts.put(new JSONObject().put("text", question));
                userMessage.put("parts", userParts);
                conversation.put(userMessage);

                JSONObject body = new JSONObject();
                body.put("contents", conversation);
                body.put("generationConfig", new JSONObject()
                    .put("temperature", 0.7)
                    .put("maxOutputTokens", 700));

                URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + MODEL + ":generateContent");
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(45000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                connection.setRequestProperty("x-goog-api-key", apiKey);

                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = connection.getOutputStream()) { out.write(payload); }

                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
                String responseText = readStream(stream);
                if (code < 200 || code >= 300) {
                    throw new Exception("HTTP " + code + ": " + responseText);
                }

                JSONObject response = new JSONObject(responseText);
                JSONArray candidates = response.optJSONArray("candidates");
                if (candidates == null || candidates.length() == 0) throw new Exception("NO_CANDIDATE");
                JSONObject candidate = candidates.getJSONObject(0);
                JSONObject responseContent = candidate.getJSONObject("content");
                JSONArray parts = responseContent.getJSONArray("parts");
                StringBuilder answerBuilder = new StringBuilder();
                for (int i = 0; i < parts.length(); i++) {
                    String partText = parts.getJSONObject(i).optString("text", "");
                    if (!partText.isEmpty()) answerBuilder.append(partText);
                }
                String answer = answerBuilder.toString().trim();
                if (answer.isEmpty()) throw new Exception("EMPTY_RESPONSE");

                JSONObject modelMessage = new JSONObject();
                modelMessage.put("role", "model");
                modelMessage.put("parts", new JSONArray().put(new JSONObject().put("text", answer)));
                conversation.put(modelMessage);
                while (conversation.length() > 12) conversation.remove(0);

                runOnUiThread(() -> {
                    status.setText(answer);
                    if (ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "atom-ai-reply");
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "" : e.getMessage();
                runOnUiThread(() -> {
                    if ("MISSING_KEY".equals(message)) {
                        status.setText("Configura primero tu clave API.");
                    } else if (message.startsWith("HTTP 400") || message.startsWith("HTTP 401") || message.startsWith("HTTP 403")) {
                        status.setText("Gemini ha rechazado la clave o la solicitud. Revisa la clave y el acceso al modelo.");
                    } else if (message.startsWith("HTTP 429")) {
                        status.setText("Has alcanzado el límite temporal gratuito de Gemini. Espera un poco y vuelve a intentarlo.");
                    } else {
                        status.setText("No he podido conectar con Gemini. Comprueba Internet e inténtalo otra vez.");
                    }
                });
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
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
        if (recognizer != null) recognizer.destroy();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        network.shutdownNow();
        super.onDestroy();
    }
}
