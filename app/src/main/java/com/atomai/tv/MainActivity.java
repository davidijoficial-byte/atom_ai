package com.atomai.tv;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.RecognitionListener;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.Color;
import android.graphics.Typeface;
import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private TextView status, transcript;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private Button micButton;
    private boolean ttsReady = false;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(48, 28, 48, 28);
        root.setBackgroundColor(Color.rgb(7, 9, 22));

        TextView title = new TextView(this);
        title.setText("ATOM AI");
        title.setTextColor(Color.WHITE);
        title.setTextSize(34);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);

        TextView orb = new TextView(this);
        orb.setText("◉");
        orb.setTextColor(Color.rgb(116, 128, 255));
        orb.setTextSize(112);
        orb.setGravity(Gravity.CENTER);

        status = new TextView(this);
        status.setText("Hola, estoy aquí. ¿En qué puedo ayudarte?");
        status.setTextColor(Color.WHITE);
        status.setTextSize(23);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 8, 0, 18);

        transcript = new TextView(this);
        transcript.setText("Pulsa el botón y habla conmigo.");
        transcript.setTextColor(Color.rgb(174, 183, 210));
        transcript.setTextSize(17);
        transcript.setGravity(Gravity.CENTER);
        transcript.setPadding(0, 0, 0, 22);

        micButton = new Button(this);
        micButton.setText("🎙  HABLAR");
        micButton.setTextSize(19);
        micButton.setFocusable(true);
        micButton.setOnClickListener(v -> listen());

        root.addView(title);
        root.addView(orb);
        root.addView(status);
        root.addView(transcript);
        root.addView(micButton);
        setContentView(root);

        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("es", "ES"));
                tts.setSpeechRate(0.88f);
                ttsReady = true;
            }
        });
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { status.setText("Te escucho…"); }
                public void onBeginningOfSpeech() { }
                public void onRmsChanged(float rms) { }
                public void onBufferReceived(byte[] b) { }
                public void onEndOfSpeech() { status.setText("Estoy pensando…"); }
                public void onError(int error) { status.setText("No he podido escucharte. Inténtalo otra vez."); }
                public void onResults(Bundle b) {
                    ArrayList<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (results != null && !results.isEmpty()) {
                        String said = results.get(0);
                        transcript.setText("Tú: " + said);
                        String answer = "Te he escuchado. La conexión con mi inteligencia artificial estará disponible en la siguiente fase.";
                        status.setText(answer);
                        if (ttsReady) tts.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "atom-reply");
                    }
                }
                public void onPartialResults(Bundle b) { }
                public void onEvent(int type, Bundle p) { }
            });
        }
    }

    private void listen() {
        if (recognizer == null) {
            status.setText("El reconocimiento de voz no está disponible en este dispositivo.");
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        recognizer.startListening(intent);
    }

    @Override protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
}
