package com.alma.mvp;

import android.Manifest;
import android.content.Intent;
import android.content.ContentValues;
import android.net.Uri;
import android.provider.MediaStore;
import android.graphics.BitmapFactory;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.util.Base64;
import android.widget.*;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.alma.mvp.tv.TvDirectBridge;
import com.alma.mvp.alarm.AlmaAlarmCommand;
import com.alma.mvp.alarm.AlmaAlarmScheduler;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {
    private final AlmaApiClient api = new AlmaApiClient();
    private final String userId = "android_prueba_alarmas_0810";
    private String sessionId;

    private volatile boolean writtenChatMode = false;
    private TextView chatText;
    private EditText messageInput;
    private Button sendButton;
    private Button voiceButton;
    private Button cameraButton;
    private Button fileButton;
    private Button shareButton;
    private Button meetingModeButton;
    private Button permissionsButton;
    private String lastAlmaReply = "";
    private Button liveVisionButton;
    private androidx.camera.view.PreviewView liveVisionPreview;
    private androidx.camera.core.ImageCapture liveVisionCapture;
    private androidx.camera.lifecycle.ProcessCameraProvider liveVisionProvider;
    private boolean liveVisionActive = false;
    private static final int VISION_PERMISSION_REQUEST_CODE = 2003;
    private Button routeRecordingButton;
    private Button routeRecallButton;
    private TextView routeStatus;
    private boolean routeRecording = false;
    private boolean routeCaptureBusy = false;
    private int routeAttempts = 0;
    private int routeGeneration = 0;
    private static final int ROUTE_MAX_FRAMES = 8;
    private static final long ROUTE_INTERVAL_MS = 30000L;
    private final Handler routeHandler = new Handler(Looper.getMainLooper());
    private final Runnable routeTicker = new Runnable() {
        @Override public void run() {
            if (!routeRecording) return;
            if (!routeCaptureBusy && routeAttempts < ROUTE_MAX_FRAMES) captureRouteLandmark();
            if (routeRecording && routeAttempts < ROUTE_MAX_FRAMES)
                routeHandler.postDelayed(this, ROUTE_INTERVAL_MS);
        }
    };
    private TextToSpeech tts;
    private SecureTokenStore tokenStore;

    private SpeechRecognizer speechRecognizer;
    private Intent speechRecognizerIntent;
    private MediaPlayer currentPlayer;
    private Uri cameraImageUri;

    private boolean handsFreeMode = false;
    private boolean conversationActive = false;
    private boolean audioPlaying = false;
    private boolean waitingForResponse = false;
    private boolean manualVoiceActive = false;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private static final int VOICE_REQUEST_CODE = 1001;
    private static final int FILE_REQUEST_CODE = 3002;
    private static final int AUDIO_PERMISSION_REQUEST_CODE = 2001;
    private static final int PERMISSIONS_REQUEST_CODE = 4001;
    private static final long CONVERSATION_SILENCE_MS = 15000L;

    private final Runnable conversationTimeoutRunnable = () -> {
        conversationActive = false;
        startWakeWordListening();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tokenStore = new SecureTokenStore(this);

        sessionId = getSharedPreferences("alma_chat", MODE_PRIVATE)
                .getString("session_id", "");

        if (sessionId.isEmpty()) {
            sessionId = UUID.randomUUID().toString();
            getSharedPreferences("alma_chat", MODE_PRIVATE)
                    .edit()
                    .putString("session_id", sessionId)
                    .apply();
        }

        chatText = findViewById(R.id.chatText);
        String historialGuardado = ChatHistoryStore.load(this);
        if (historialGuardado != null && !historialGuardado.isEmpty()) {
            chatText.setText(historialGuardado);
        }
        findViewById(R.id.historyButton).setOnClickListener(v -> {
            String saved = ChatHistoryStore.load(this);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Historial de ALMA")
                    .setNegativeButton("Verificar respaldo", (d, w) -> PortableHistoryImport.start(this))
                    .setNeutralButton("Respaldar memoria", (d, w) -> PortableHistoryExport.start(this))
                    .setMessage(saved.isEmpty() ? "No hay conversaciones guardadas." : saved)
                    .setPositiveButton("Cerrar", null)
                    .show();
        });


        String savedChat = ChatHistoryStore.load(this);

        if (!savedChat.isEmpty()) {
            chatText.setText(savedChat);
        }

        messageInput = findViewById(R.id.messageInput);
        sendButton = findViewById(R.id.sendButton);
        voiceButton = findViewById(R.id.voiceButton);
cameraButton = findViewById(R.id.cameraButton);
        fileButton = findViewById(R.id.fileButton);
        shareButton = findViewById(R.id.shareButton);
        meetingModeButton = findViewById(R.id.meetingModeButton);
        permissionsButton = findViewById(R.id.permissionsButton);
        liveVisionButton = findViewById(R.id.liveVisionButton);
        liveVisionPreview = findViewById(R.id.liveVisionPreview);
        routeRecordingButton = findViewById(R.id.routeRecordingButton);
        routeRecallButton = findViewById(R.id.routeRecallButton);
        routeStatus = findViewById(R.id.routeStatus);
        routeRecordingButton.setOnClickListener(v -> toggleRouteRecording());
        routeRecallButton.setOnClickListener(v -> showRouteSummary());
        voiceButton.setOnClickListener(v -> startVoiceRecognition());
cameraButton.setOnClickListener(v -> openCamera());
        fileButton.setOnClickListener(v -> openFilePicker());
        shareButton.setOnClickListener(v -> shareLastAlmaReply());
        meetingModeButton.setOnClickListener(v -> toggleMeetingMode());
        permissionsButton.setOnClickListener(v -> requestAlmaPermissions());
        refreshMeetingModeButton();
        liveVisionButton.setOnClickListener(v -> toggleLiveVision());
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("es", "AR"));
                tts.setSpeechRate(0.88f);
                tts.setPitch(1.00f);
            }
        });

        setupWrittenChatMode();

        sendButton.setOnClickListener(v -> {
            if (tokenStore.load() == null) {
                requestAccessKey();
            } else {
                sendMessage();
            }
        });
    }

    private void requestAlmaPermissions() {
        ArrayList<String> missing = new ArrayList<>();

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO);
        }

        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.CAMERA);
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }

        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.READ_CONTACTS);
        }

        if (checkSelfPermission(Manifest.permission.CALL_PHONE)
                != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.CALL_PHONE);
        }

        if (!missing.isEmpty()) {
            requestPermissions(
                    missing.toArray(new String[0]),
                    PERMISSIONS_REQUEST_CODE
            );
            return;
        }

        requestExactAlarmPermissionIfNeeded();
    }

    private void requestExactAlarmPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            android.app.AlarmManager alarmManager =
                    (android.app.AlarmManager)
                            getSystemService(ALARM_SERVICE);

            if (alarmManager != null
                    && !alarmManager.canScheduleExactAlarms()) {

                try {
                    Intent intent = new Intent(
                            android.provider.Settings
                                    .ACTION_REQUEST_SCHEDULE_EXACT_ALARM
                    );

                    intent.setData(
                            Uri.parse(
                                    "package:" + getPackageName()
                            )
                    );

                    startActivity(intent);
                    append(
                            "ALMA: Falta habilitar alarmas exactas. Android abrió la autorización."
                    );
                    return;

                } catch (Exception ignored) {
                }
            }
        }

        requestNotificationAccessIfNeeded();
    }

    private void requestNotificationAccessIfNeeded() {
        if (!AlmaNotificationListener.hasAccess(this)) {
            try {
                Intent intent = new Intent(
                        android.provider.Settings
                                .ACTION_NOTIFICATION_LISTENER_SETTINGS
                );

                startActivity(intent);

                append(
                        "ALMA: Falta habilitar Acceso a notificaciones para ALMA. Android abrió esa configuración."
                );

                return;

            } catch (Exception ignored) {
            }
        }

        append(
                "ALMA: Los permisos principales están habilitados."
        );
    }

    private boolean isMeetingMode() {
        return getSharedPreferences(
                "alma_runtime",
                MODE_PRIVATE
        ).getBoolean("meeting_mode", false);
    }

    private void refreshMeetingModeButton() {
        if (meetingModeButton == null) return;

        meetingModeButton.setText(
                isMeetingMode()
                        ? "SALIR DE REUNIÓN"
                        : "MODO REUNIÓN"
        );
    }

    private void toggleMeetingMode() {
        boolean enabled = !isMeetingMode();

        getSharedPreferences(
                "alma_runtime",
                MODE_PRIVATE
        ).edit()
         .putBoolean("meeting_mode", enabled)
         .apply();

        if (enabled) {
            stopService(
                    new Intent(this, WakeWordService.class)
            );
            append("ALMA: Modo reunión activado. No voy a responder a la palabra ALMA.");
        } else {
            append("ALMA: Modo reunión desactivado.");
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                startHandsFreeService();
            }
        }

        refreshMeetingModeButton();
    }

    private void toggleLiveVision() {
        if (liveVisionActive) {
            stopLiveVision();
            return;
        }

        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.CAMERA},
                    VISION_PERMISSION_REQUEST_CODE
            );
            return;
        }

        startLiveVision();
    }

    private void startLiveVision() {
        com.google.common.util.concurrent.ListenableFuture<
                androidx.camera.lifecycle.ProcessCameraProvider> future =
                androidx.camera.lifecycle.ProcessCameraProvider.getInstance(this);

        future.addListener(() -> {
            try {
                liveVisionProvider = future.get();

                androidx.camera.core.Preview preview =
                        new androidx.camera.core.Preview.Builder().build();

                liveVisionCapture =
                        new androidx.camera.core.ImageCapture.Builder()
                                .setCaptureMode(
                                        androidx.camera.core.ImageCapture
                                                .CAPTURE_MODE_MINIMIZE_LATENCY
                                )
                                .build();

                preview.setSurfaceProvider(
                        liveVisionPreview.getSurfaceProvider()
                );

                liveVisionProvider.unbindAll();
                liveVisionProvider.bindToLifecycle(
                        this,
                        androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        liveVisionCapture
                );

                liveVisionActive = true;
                findViewById(R.id.almaImage)
                        .setVisibility(android.view.View.GONE);
                liveVisionPreview.setVisibility(android.view.View.VISIBLE);
                liveVisionButton.setText("DEJAR DE MIRAR");
                append("ALMA: Ya estoy mirando. Preguntame qué estoy viendo.");

            } catch (Exception e) {
                liveVisionActive = false;
                append("ALMA: No pude iniciar la mirada en vivo.");
            }
        }, androidx.core.content.ContextCompat.getMainExecutor(this));
    }

    private void stopLiveVision() {
        if (routeRecording) stopRouteRecording(false);
        if (liveVisionProvider != null) {
            liveVisionProvider.unbindAll();
        }

        liveVisionCapture = null;
        liveVisionActive = false;
        liveVisionPreview.setVisibility(android.view.View.GONE);
        findViewById(R.id.almaImage)
                .setVisibility(android.view.View.VISIBLE);
        liveVisionButton.setText("MIRAR");
    }

    // Registro experimental del recorrido: máximo ocho fotogramas, solo con consentimiento.
    private void toggleRouteRecording() {
        if (routeRecording) {
            stopRouteRecording(true);
            return;
        }
        if (!liveVisionActive || liveVisionCapture == null) {
            append("ALMA: Primero tocá MIRAR para encender la cámara.");
            return;
        }
        if (tokenStore.load() == null) {
            append("ALMA: Necesito la clave de acceso para analizar las imágenes.");
            requestAccessKey();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Recorrido visual de prueba")
                .setMessage("ALMA enviará hasta 8 imágenes al servidor, con una separación mínima "
                        + "de 30 segundos. Su análisis utiliza la API y puede generar costos. "
                        + "Las fotos temporales se borran; solo las descripciones quedan guardadas "
                        + "en este teléfono. Mantené ALMA abierta y la pantalla encendida. "
                        + "¿Querés iniciar la prueba?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Iniciar", (dialog, which) -> startRouteRecording())
                .show();
    }

    private void startRouteRecording() {
        if (routeRecording || !liveVisionActive || liveVisionCapture == null) return;
        AlmaVisualRouteStore.start(this);
        routeRecording = true;
        routeCaptureBusy = false;
        routeAttempts = 0;
        routeGeneration++;
        routeRecordingButton.setText("DETENER RECORRIDO");
        routeStatus.setText("Recorrido activo: 0 de 8 imágenes. Mantené la pantalla encendida.");
        append("ALMA: Empiezo a registrar referencias visibles. No voy a decidir giros ni ubicaciones sin confirmación.");
        routeHandler.removeCallbacks(routeTicker);
        routeHandler.post(routeTicker);
    }

    private void stopRouteRecording(boolean showSummary) {
        routeRecording = false;
        routeGeneration++;
        routeHandler.removeCallbacks(routeTicker);
        if (routeRecordingButton != null) routeRecordingButton.setText("INICIAR RECORRIDO");
        if (routeStatus != null) routeStatus.setText("Recorrido detenido. Referencias guardadas: "
                + AlmaVisualRouteStore.count(this));
        if (showSummary) showRouteSummary();
    }

    private void showRouteSummary() {
        String summary = AlmaVisualRouteStore.summary(this);
        new AlertDialog.Builder(this)
                .setTitle("Memoria del último recorrido")
                .setMessage(summary)
                .setPositiveButton("Cerrar", null)
                .show();
    }

    private boolean handleRouteMemoryQuestion(String message, String token) {
        String norm = java.text.Normalizer.normalize(message.toLowerCase(Locale.ROOT),
                java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        boolean route = norm.contains("recorrido") || norm.contains("caminata")
                || norm.contains("camino que vimos") || norm.contains("lugares que vimos");
        boolean recall = norm.contains("record") || norm.contains("resum")
                || norm.contains("contame") || norm.contains("mostrar")
                || norm.contains("mostra") || norm.contains("repasa")
                || norm.contains("que viste") || norm.contains("que vimos");
        if (!route || !recall) return false;
        append("Vos: " + message);
        messageInput.setText("");
        waitingForResponse = true;
        setChatSendEnabled(false);
        finishTvCommand(AlmaVisualRouteStore.summary(this), token);
        return true;
    }

    private void captureRouteLandmark() {
        if (!routeRecording || !liveVisionActive || liveVisionCapture == null
                || routeCaptureBusy || routeAttempts >= ROUTE_MAX_FRAMES) return;
        final String token = tokenStore.load();
        if (token == null) {
            stopRouteRecording(false);
            append("ALMA: Detuve el recorrido porque falta la clave de acceso.");
            return;
        }
        routeCaptureBusy = true;
        routeAttempts++;
        final int attempt = routeAttempts;
        final int generation = routeGeneration;
        routeStatus.setText("Recorrido: analizando imagen " + attempt + " de 8…");
        final File photo = new File(getCacheDir(),
                "alma_route_" + System.currentTimeMillis() + ".jpg");
        androidx.camera.core.ImageCapture.OutputFileOptions options =
                new androidx.camera.core.ImageCapture.OutputFileOptions.Builder(photo).build();
        try {
            liveVisionCapture.takePicture(options,
                    androidx.core.content.ContextCompat.getMainExecutor(this),
                    new androidx.camera.core.ImageCapture.OnImageSavedCallback() {
                        @Override
                        public void onImageSaved(
                                androidx.camera.core.ImageCapture.OutputFileResults result) {
                            new Thread(() -> {
                                try {
                                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                                    try (InputStream in = new java.io.FileInputStream(photo)) {
                                        byte[] buf = new byte[8192];
                                        int n;
                                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                                    }
                                    String encoded = Base64.encodeToString(out.toByteArray(),
                                            Base64.NO_WRAP);
                                    String prompt = "Registro visual experimental de una caminata: "
                                            + "describí en español argentino hasta DOS referencias "
                                            + "físicas estables y distintivas que realmente veas "
                                            + "(fachadas, comercios, esquinas, carteles legibles). "
                                            + "No identifiques personas ni inventes nombres de calles, "
                                            + "ubicaciones, giros o distancias. Si no hay nada distintivo, "
                                            + "decí 'sin referencias claras'. Máximo 30 palabras.";
                                    String reference = api.chatWithImage(userId,
                                            sessionId, prompt, encoded, "image/jpeg", token);
                                    runOnUiThread(() -> {
                                        if (generation == routeGeneration && routeRecording) {
                                            AlmaVisualRouteStore.add(MainActivity.this, reference);
                                            append("ALMA [referencia " + attempt + "]: " + reference);
                                            routeStatus.setText("Recorrido: "
                                                    + AlmaVisualRouteStore.count(MainActivity.this)
                                                    + " referencias, " + attempt + " de 8 imágenes.");
                                        }
                                        routeCaptureBusy = false;
                                        if (generation == routeGeneration && routeRecording
                                                && routeAttempts >= ROUTE_MAX_FRAMES)
                                            stopRouteRecording(false);
                                    });
                                } catch (Exception e) {
                                    runOnUiThread(() -> {
                                        routeCaptureBusy = false;
                                        if (generation == routeGeneration && routeRecording) {
                                            append("ALMA: No pude analizar la imagen " + attempt
                                                    + ". Continuamos si sigue disponible la cámara.");
                                            if (routeAttempts >= ROUTE_MAX_FRAMES)
                                                stopRouteRecording(false);
                                        }
                                    });
                                } finally {
                                    photo.delete();
                                }
                            }, "ALMA-Route-Vision").start();
                        }
                        @Override
                        public void onError(
                                androidx.camera.core.ImageCaptureException exception) {
                            photo.delete();
                            routeCaptureBusy = false;
                            if (generation == routeGeneration && routeRecording) {
                                append("ALMA: No pude capturar la imagen " + attempt + ".");
                                if (routeAttempts >= ROUTE_MAX_FRAMES)
                                    stopRouteRecording(false);
                            }
                        }
                    });
        } catch (Exception e) {
            photo.delete();
            routeCaptureBusy = false;
            stopRouteRecording(false);
            append("ALMA: Se interrumpió la cámara del recorrido.");
        }
    }

    private void shareLastAlmaReply() {
        if (lastAlmaReply == null || lastAlmaReply.trim().isEmpty()) {
            append("ALMA: Todavía no hay contenido para compartir.");
            return;
        }

        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, lastAlmaReply);

        startActivity(
                Intent.createChooser(
                        share,
                        "Compartir contenido de ALMA"
                )
        );
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(
                Intent.EXTRA_MIME_TYPES,
                new String[]{
                        "application/pdf",
                        "text/plain",
                        "application/msword",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                }
        );
        startActivityForResult(intent, FILE_REQUEST_CODE);
    }

    private void sendFileForAnalysis(Uri uri) {
        String token = tokenStore.load();

        if (token == null) {
            requestAccessKey();
            return;
        }

        waitingForResponse = true;
        setChatSendEnabled(false);
        append("Vos: [Archivo]");

        new Thread(() -> {
            try {
                String fileName = "archivo";
                String mimeType = getContentResolver().getType(uri);

                if (mimeType == null || mimeType.trim().isEmpty()) {
                    mimeType = "application/octet-stream";
                }

                try (android.database.Cursor cursor =
                             getContentResolver().query(
                                     uri,
                                     null,
                                     null,
                                     null,
                                     null
                             )) {

                    if (cursor != null && cursor.moveToFirst()) {
                        int index = cursor.getColumnIndex(
                                android.provider.OpenableColumns.DISPLAY_NAME
                        );

                        if (index >= 0) {
                            String found = cursor.getString(index);
                            if (found != null && !found.trim().isEmpty()) {
                                fileName = found;
                            }
                        }
                    }
                }

                ByteArrayOutputStream out = new ByteArrayOutputStream();

                try (InputStream in =
                             getContentResolver().openInputStream(uri)) {

                    if (in == null) {
                        throw new java.io.IOException("No pude abrir el archivo");
                    }

                    byte[] buffer = new byte[8192];
                    int read;
                    int total = 0;
                    final int MAX_FILE_BYTES = 15 * 1024 * 1024;

                    while ((read = in.read(buffer)) != -1) {
                        total += read;

                        if (total > MAX_FILE_BYTES) {
                            throw new java.io.IOException(
                                    "El archivo supera 15 MB"
                            );
                        }

                        out.write(buffer, 0, read);
                    }
                }

                String encoded =
                        "data:" + mimeType + ";base64,"
                                + Base64.encodeToString(
                                        out.toByteArray(),
                                        Base64.NO_WRAP
                                );

                String reply = api.chatWithFile(
                        userId,
                        sessionId,
                        "Analizá este archivo y explicame de forma clara los puntos más importantes.",
                        encoded,
                        fileName,
                        mimeType,
                        token
                );

                byte[] audio = replyAudio(reply, token);

                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: " + reply);
                    playAudio(audio);
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append(
                            "ALMA: No pude analizar ese archivo: "
                                    + String.valueOf(e.getMessage())
                    );
                    resumeHandsFreeAfterResponse();
                });
            }
        }, "ALMA-File").start();
    }

 private void openCamera() {
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
        requestPermissions(new String[]{Manifest.permission.CAMERA}, 2002);
        return;
    }

    Intent cameraIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
    ContentValues values = new ContentValues();
    values.put(MediaStore.Images.Media.DISPLAY_NAME, "ALMA_" + System.currentTimeMillis() + ".jpg");
    values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
    cameraImageUri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
    if (cameraImageUri != null) {
        cameraIntent.putExtra(MediaStore.EXTRA_OUTPUT, cameraImageUri);
        cameraIntent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    if (cameraIntent.resolveActivity(getPackageManager()) != null) {
        startActivityForResult(cameraIntent, 3001);
    } else {
        append("ALMA: No encontré una aplicación de cámara disponible.");
    }
 }
    @Override
protected void onResume() {
    super.onResume();
    if (chatText != null) renderChatHistory(ChatHistoryStore.load(this));
    android.content.SharedPreferences p=getSharedPreferences("alma_alarm_log",MODE_PRIVATE); if(p.getBoolean("spoken_history_unread",false)){String s=p.getString("spoken_history",""); if(s!=null&&!s.trim().isEmpty()) append("ALMA [alarmas]: "+s); p.edit().putString("spoken_history","").putBoolean("spoken_history_unread",false).apply();}

    refreshMeetingModeButton();

    if (!isMeetingMode()
            && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
        startHandsFreeService();
    } else if (isMeetingMode()) {
        stopService(new Intent(this, WakeWordService.class));
    }
}
    private void startHandsFreeService() {
    Intent serviceIntent = new Intent(this, WakeWordService.class);

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        startForegroundService(serviceIntent);
    } else {
        startService(serviceIntent);
    }
 
 }   private void setupHandsFreeRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            append("ALMA: El reconocimiento de voz no está disponible.");
            return;
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);

        speechRecognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        speechRecognizerIntent.putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        );
        speechRecognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR");
        speechRecognizerIntent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        speechRecognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);

        configureHandsFreeListener();

        handsFreeMode = true;
        startWakeWordListening();
    }

    private void configureHandsFreeListener() {
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
            }

            @Override
            public void onBeginningOfSpeech() {
                handler.removeCallbacks(conversationTimeoutRunnable);
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
            }

            @Override
            public void onError(int error) {
                if (!handsFreeMode || audioPlaying || waitingForResponse || manualVoiceActive) {
                    return;
                }

                handler.postDelayed(
                        () -> startWakeWordListening(),
                        2000
                );
            }

            @Override
            public void onResults(Bundle results) {
                ArrayList<String> matches =
                        results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);

                if (matches != null && !matches.isEmpty()) {
                    handleHandsFreeText(matches.get(0));
                } else {
                    startWakeWordListening();
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });
    }

    private void startWakeWordListening() {
        if (!handsFreeMode
                || audioPlaying
                || waitingForResponse
                || manualVoiceActive
                || speechRecognizer == null
                || speechRecognizerIntent == null) {
            return;
        }

        try {
            speechRecognizer.startListening(speechRecognizerIntent);
        } catch (Exception e) {
            handler.postDelayed(
                    () -> startWakeWordListening(),
                    1000
            );
        }
    }

    private void handleHandsFreeText(String text) {
        if (text == null) {
            startWakeWordListening();
            return;
        }

        String heard = text.trim();
        String normalized = heard.toLowerCase(Locale.ROOT);

        if (!conversationActive) {
            if (!normalized.matches("^alma\\b.*")) {
                startWakeWordListening();
                return;
            }

            conversationActive = true;
            handler.removeCallbacks(conversationTimeoutRunnable);

            heard = heard.replaceFirst("(?i)\\balma\\b", "").trim();

            if (heard.isEmpty()) {
                acknowledgeWakeWord();
                return;
            }
        } else {
            handler.removeCallbacks(conversationTimeoutRunnable);
        }

        messageInput.setText(heard);
        sendMessage();
    }

    private void acknowledgeWakeWord() {
        append("ALMA: Te escucho.");

        String token = tokenStore.load();
        if (token == null) {
            handler.postDelayed(
                    conversationTimeoutRunnable,
                    CONVERSATION_SILENCE_MS
            );
            startWakeWordListening();
            return;
        }

        waitingForResponse = true;

        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {
            }
        }

        new Thread(() -> {
            try {
                byte[] audio = api.tts("Te escucho.", token);

                runOnUiThread(() -> {
                    waitingForResponse = false;
                    playAudio(audio);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    waitingForResponse = false;
                    handler.removeCallbacks(conversationTimeoutRunnable);
                    handler.postDelayed(
                            conversationTimeoutRunnable,
                            CONVERSATION_SILENCE_MS
                    );
                    startWakeWordListening();
                });
            }
        }).start();
    }

    private void startVoiceRecognition() {
        manualVoiceActive = true;

        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {
            }
        }

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        );
        intent.putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                new Locale("es", "AR").toLanguageTag()
        );
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Hablale a ALMA");
        startActivityForResult(intent, VOICE_REQUEST_CODE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PortableHistoryImport.REQUEST) {
            if (resultCode == RESULT_OK &&
                data != null && data.getData() != null) {

                PortableHistoryImport.password(
                    this, data.getData());
            }
            return;
        }


        if (requestCode == PortableHistoryExport.REQUEST) {
            if (resultCode == RESULT_OK &&
                data != null && data.getData() != null) {

                PortableHistoryExport.password(
                    this, data.getData());
            }
            return;
        }


        if (requestCode == FILE_REQUEST_CODE
                && resultCode == RESULT_OK
                && data != null
                && data.getData() != null) {
            sendFileForAnalysis(data.getData());
            return;
        }

        if (requestCode == VOICE_REQUEST_CODE) {
            manualVoiceActive = false;

            if (resultCode == RESULT_OK && data != null) {
                ArrayList<String> results =
                        data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);

                if (results != null && !results.isEmpty()) {
                    messageInput.setText(results.get(0));
                    sendMessage();
                    return;
                }
            }

            startWakeWordListening();
        }
    if (requestCode == 3001 && resultCode == RESULT_OK) {
            try (InputStream in = getContentResolver().openInputStream(cameraImageUri)) {

                if (in != null) {
                        BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = 4; android.graphics.Bitmap photo = BitmapFactory.decodeStream(in, null, options);

                                                ByteArrayOutputStream out = new ByteArrayOutputStream(); photo.compress(android.graphics.Bitmap.CompressFormat.JPEG,85,out); sendImage(out.toByteArray());
                                                    }
                                                    }
            catch (Exception e) { append("ALMA: No pude procesar la foto."); }
    }
    

    }
    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == PERMISSIONS_REQUEST_CODE) {
            int granted = 0;

            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    granted++;
                }
            }

            if (grantResults.length > 0
                    && granted == grantResults.length) {
                append(
                        "ALMA: Permisos principales habilitados."
                );
            } else {
                append(
                        "ALMA: Algunos permisos quedaron sin habilitar. Podés volver a tocar PERMISOS cuando quieras."
                );
            }

            requestExactAlarmPermissionIfNeeded();
            return;
        }

        if (requestCode == AUDIO_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startHandsFreeService();
            } else {
                append("ALMA: Necesito permiso de micrófono para el modo manos libres.");
            }
        }

        if (requestCode == VISION_PERMISSION_REQUEST_CODE) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startLiveVision();
            } else {
                append("ALMA: Necesito permiso de cámara para mirar.");
            }
        }
    }

    private void requestAccessKey() {
        final EditText input = new EditText(this);
        input.setHint("Clave de acceso ALMA");
        input.setInputType(
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        new AlertDialog.Builder(this)
                .setTitle("Activar ALMA")
                .setMessage("Ingresá la clave privada de acceso. Se guardará cifrada en este dispositivo.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String token = input.getText().toString().trim();

                    if (token.isEmpty()) {
                        append("ALMA: La clave no puede estar vacía.");
                        return;
                    }

                    try {
                        tokenStore.save(token);
                        append("ALMA: Acceso configurado.");
                    } catch (Exception e) {
                        append("ALMA: No pude guardar la clave de forma segura.");
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private String localTvAction(String message) {
        String n = java.text.Normalizer.normalize(
                message.toLowerCase(Locale.ROOT),
                java.text.Normalizer.Form.NFD
        ).replaceAll("\\p{M}", "");

        if (!(n.contains("televisor") || n.contains("tele") || n.contains("tv"))) {
            return null;
        }

        if (n.contains("vincula") || n.contains("empareja") ||
                n.contains("conecta")) {
            return "pair";
        }

        if (n.contains("apaga") || n.contains("apagar")) {
            return "power_off";
        }

        if (n.contains("enciende") || n.contains("encende") ||
                n.contains("encender") || n.contains("prende") ||
                n.contains("prender")) {
            return "power_on";
        }

        if (n.contains("volumen") &&
                (n.contains("subi") || n.contains("sube") || n.contains("aumenta"))) {
            return "volume_up";
        }

        if (n.contains("volumen") &&
                (n.contains("baja") || n.contains("baje") || n.contains("disminui"))) {
            return "volume_down";
        }

        if (n.contains("silencio") || n.contains("silencia") || n.contains("mute")) {
            return "mute";
        }

        if (n.contains("inicio") || n.contains("home") || n.contains("pantalla principal")) {
            return "home";
        }

        if (n.contains("atras") || n.contains("volver") || n.contains("volve")) {
            return "back";
        }

        return null;
    }

    private boolean handleLocalTvCommand(String message, String token) {
        String action = localTvAction(message);
        if (action == null) {
            return false;
        }

        handler.removeCallbacks(conversationTimeoutRunnable);
        waitingForResponse = true;

        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {
            }
        }

        append("Vos: " + message);
        messageInput.setText("");
        setChatSendEnabled(false);

        TvDirectBridge.Callback callback = (ok, reply) ->
                runOnUiThread(() -> finishTvCommand(reply, token));

        if ("pair".equals(action)) {
            TvDirectBridge.pair(this, callback);
        } else {
            TvDirectBridge.send(this, action, callback);
        }

        return true;
    }

    private void finishTvCommand(String reply, String token) {
        new Thread(() -> {
            try {
                byte[] audio = replyAudio(reply, token);

                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: " + reply);
                    playAudio(audio);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: " + reply);
                    resumeHandsFreeAfterResponse();
                });
            }
        }).start();
    }


    private boolean handleLocalAlarmCommand(String message, String token) {
        AlmaAlarmCommand.Parsed parsed = AlmaAlarmCommand.parse(message);

        if (parsed == null) {
            return false;
        }

        com.alma.mvp.alarm.AlmaWakeOptions wakeOptions =
                com.alma.mvp.alarm.AlmaWakeOptions.parse(message);
        boolean exact = AlmaAlarmScheduler.schedule(
                this,
                parsed.triggerAtMillis,
                parsed.reminderText,
                wakeOptions.weather,
                wakeOptions.radio,
                com.alma.mvp.alarm.AlmaAlarmSpeechTasks.extract(message),
                AlmaLocalInfoCommand.weatherPlaces(message),
                parsed.reminderText.isEmpty() ? message : ""
        );

        String reply;

        if (!parsed.reminderText.isEmpty()) {
            reply = String.format(
                    Locale.ROOT,
                    "Listo. Recordatorio programado para las %02d:%02d.",
                    parsed.hour,
                    parsed.minute
            );
        } else {
            reply = String.format(
                    Locale.ROOT,
                    "Listo. Te despierto a las %02d:%02d.",
                    parsed.hour,
                    parsed.minute
            );
        }

        if (!exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            reply += " Android todavía no me dio permiso para alarmas exactas.";
        }

        append("Vos: " + message);
        messageInput.setText("");
        setChatSendEnabled(false);
        waitingForResponse = true;

        String finalReply = reply;

        new Thread(() -> {
            try {
                byte[] audio = replyAudio(finalReply, token);

                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: " + finalReply);
                    playAudio(audio);
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: " + finalReply);
                    resumeHandsFreeAfterResponse();
                });
            }
        }).start();

        return true;
    }

    private boolean handleLocalYoutubeCommand(String message, String token) {
        String n = java.text.Normalizer.normalize(
                message.toLowerCase(Locale.ROOT),
                java.text.Normalizer.Form.NFD
        ).replaceAll("\\p{M}", "");

        boolean wantsYoutube =
                n.contains("youtube")
                || n.contains("video")
                || ((n.startsWith("pone ")
                        || n.startsWith("poneme ")
                        || n.startsWith("reproduci ")
                        || n.startsWith("reproduce "))
                    && n.contains("altavoz"));

        if (!wantsYoutube) return false;

        String query = n
                .replaceFirst("^(busca|buscame|mostra|mostrame|pone|poneme|reproduci|reproduce)\\s+", "")
                .replaceFirst("^un\\s+", "")
                .replaceFirst("^video\\s+(de|del)?\\s*", "")
                .replaceAll("\\b(en\\s+)?youtube\\b", "")
                .replaceAll("\\b(en\\s+el\\s+|por\\s+el\\s+)?altavoz\\b", "")
                .replaceAll("\\s+", " ")
                .trim();

        if (query.isEmpty()) return false;

        waitingForResponse = true;
        append("Vos: " + message);
        messageInput.setText("");
        setChatSendEnabled(false);

        new Thread(() -> {
            try {
                org.json.JSONObject result = api.searchYouTube(query, token);
                String videoId = result.getString("video_id");
                String title = result.optString("title", query);

                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: Reproduciendo en YouTube: " + title);

                    Intent i = new Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://www.youtube.com/watch?v=" + videoId)
                    );
                    i.setPackage("com.google.android.youtube");

                    try {
                        startActivity(i);
                    } catch (Exception e) {
                        i.setPackage(null);
                        startActivity(i);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    waitingForResponse = false;
                    setChatSendEnabled(true);
                    append("ALMA: No pude encontrar ese video en YouTube.");
                    resumeHandsFreeAfterResponse();
                });
            }
        }, "ALMA-YouTube").start();

        return true;
    }

    private boolean sendLiveVisionMessage(
            String message,
            String token
    ) {
        if (!liveVisionActive || liveVisionCapture == null) {
            return false;
        }

        waitingForResponse = true;
        handler.removeCallbacks(conversationTimeoutRunnable);

        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {
            }
        }

        append("Vos: " + message);
        messageInput.setText("");
        setChatSendEnabled(false);

        File frame = new File(
                getCacheDir(),
                "alma_live_" + System.currentTimeMillis() + ".jpg"
        );

        androidx.camera.core.ImageCapture.OutputFileOptions options =
                new androidx.camera.core.ImageCapture.OutputFileOptions
                        .Builder(frame)
                        .build();

        liveVisionCapture.takePicture(
                options,
                androidx.core.content.ContextCompat.getMainExecutor(this),
                new androidx.camera.core.ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(
                            androidx.camera.core.ImageCapture.OutputFileResults result
                    ) {
                        new Thread(() -> {
                            try {
                                ByteArrayOutputStream out =
                                        new ByteArrayOutputStream();

                                try (InputStream in =
                                             new java.io.FileInputStream(frame)) {
                                    byte[] buffer = new byte[8192];
                                    int read;

                                    while ((read = in.read(buffer)) != -1) {
                                        out.write(buffer, 0, read);
                                    }
                                }

                                String imageBase64 =
                                        Base64.encodeToString(
                                                out.toByteArray(),
                                                Base64.NO_WRAP
                                        );

                                String reply = api.chatWithImage(
                                        userId,
                                        sessionId,
                                        message,
                                        imageBase64,
                                        "image/jpeg",
                                        token
                                );

                                byte[] audio = replyAudio(reply, token);

                                runOnUiThread(() -> {
                                    waitingForResponse = false;
                                    setChatSendEnabled(true);
                                    append("ALMA: " + reply);
                                    playAudio(audio);
                                });

                            } catch (Exception e) {
                                runOnUiThread(() -> {
                                    waitingForResponse = false;
                                    setChatSendEnabled(true);
                                    append("ALMA: No pude interpretar lo que estoy viendo.");
                                    resumeHandsFreeAfterResponse();
                                });
                            } finally {
                                frame.delete();
                            }
                        }, "ALMA-Live-Vision").start();
                    }

                    @Override
                    public void onError(
                            androidx.camera.core.ImageCaptureException exception
                    ) {
                        frame.delete();
                        waitingForResponse = false;
                        setChatSendEnabled(true);
                        append("ALMA: No pude mirar en este momento.");
                        resumeHandsFreeAfterResponse();
                    }
                }
        );

        return true;
    }

    private boolean handleNotificationCommand(String message) {
        if (!NotificationCommand.matches(message)) {
            return false;
        }

        append("Vos: " + message);
        messageInput.setText("");

        if (!AlmaNotificationListener.hasAccess(this)) {
            append(
                    "ALMA: Necesito acceso a notificaciones. Tocá PERMISOS y habilitá ALMA."
            );
            return true;
        }

        String reply =
                AlmaNotificationListener.readSummary(
                        this,
                        NotificationCommand.requestedLimit(message)
                );

        append("ALMA: " + reply);
        return true;
    }

    private boolean handleContactMessageCommand(String message) {
        ContactMessageCommand.Draft draft =
                ContactMessageCommand.parse(message);

        if (draft == null) return false;

        append("Vos: " + message);
        messageInput.setText("");

        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            append("ALMA: Necesito permiso de contactos. Tocá PERMISOS.");
            requestAlmaPermissions();
            return true;
        }

        ContactCallCommand.Resolution contact =
                ContactCallCommand.resolve(
                        this,
                        draft.requestedName
                );

        if (contact.ambiguous) {
            append(
                    "ALMA: Encontré más de un contacto parecido. Decime el nombre completo."
            );
            return true;
        }

        if (!contact.found()) {
            append("ALMA: No encontré ese contacto.");
            return true;
        }

        if (draft.preferredMethod == null) {
            new AlertDialog.Builder(this)
                    .setTitle("¿Cómo querés enviarlo?")
                    .setMessage(
                            contact.displayName
                                    + "\n\n"
                                    + draft.text
                    )
                    .setItems(
                            new String[]{
                                    "WhatsApp",
                                    "Mensaje de texto"
                            },
                            (dialog, which) ->
                                    confirmContactMessage(
                                            contact,
                                            draft.text,
                                            which == 0
                                                    ? ContactMessageCommand.METHOD_WHATSAPP
                                                    : ContactMessageCommand.METHOD_SMS
                                    )
                    )
                    .setNegativeButton("Cancelar", null)
                    .show();

            return true;
        }

        confirmContactMessage(
                contact,
                draft.text,
                draft.preferredMethod
        );

        return true;
    }

    private void confirmContactMessage(
            ContactCallCommand.Resolution contact,
            String text,
            String method
    ) {
        String label =
                ContactMessageCommand.METHOD_WHATSAPP.equals(method)
                        ? "WhatsApp"
                        : "mensaje de texto";

        new AlertDialog.Builder(this)
                .setTitle("Confirmar mensaje")
                .setMessage(
                        "Para: " + contact.displayName
                                + "\nPor: " + label
                                + "\n\n" + text
                )
                .setPositiveButton(
                        "Sí, preparar",
                        (dialog, which) ->
                                openContactMessage(
                                        contact,
                                        text,
                                        method
                                )
                )
                .setNegativeButton(
                        "Cancelar",
                        (dialog, which) ->
                                append(
                                        "ALMA: Cancelado. No envié nada."
                                )
                )
                .show();
    }

    private void openContactMessage(
            ContactCallCommand.Resolution contact,
            String text,
            String method
    ) {
        Intent intent = new Intent(
                Intent.ACTION_SENDTO,
                Uri.parse(
                        "smsto:" + Uri.encode(
                                contact.phoneNumber
                        )
                )
        );

        intent.putExtra("sms_body", text);

        if (ContactMessageCommand.METHOD_WHATSAPP.equals(method)) {
            intent.setPackage("com.whatsapp");
        }

        try {
            startActivity(intent);

            append(
                    "ALMA: Preparé el mensaje para "
                            + contact.displayName
                            + ". Revisalo antes de enviarlo."
            );

        } catch (Exception first) {
            if (ContactMessageCommand.METHOD_WHATSAPP.equals(method)) {
                intent.setPackage("com.whatsapp.w4b");

                try {
                    startActivity(intent);
                } catch (Exception second) {
                    append(
                            "ALMA: No pude abrir WhatsApp."
                    );
                }
            } else {
                append(
                        "ALMA: No encontré una aplicación de mensajes."
                );
            }
        }
    }

    private boolean handleCallCommand(String message) {
        ContactCallCommand.Draft draft =
                ContactCallCommand.parse(message);

        if (draft == null) return false;

        append("Vos: " + message);
        messageInput.setText("");

        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            append("ALMA: Necesito permiso de contactos. Tocá PERMISOS.");
            requestAlmaPermissions();
            return true;
        }

        ContactCallCommand.Resolution resolution =
                ContactCallCommand.resolve(
                        this,
                        draft.requestedName
                );

        if (resolution.ambiguous) {
            append(
                    "ALMA: Encontré más de un contacto o número parecido. Decime el nombre completo."
            );
            return true;
        }

        if (!resolution.found()) {
            append("ALMA: No encontré ese contacto.");
            return true;
        }

        if (draft.preferredMethod != null) {
            showCallConfirmation(
                    resolution,
                    draft.preferredMethod
            );
            return true;
        }

        new AlertDialog.Builder(this)
                .setTitle("¿Cómo querés llamar?")
                .setMessage(resolution.displayName)
                .setItems(
                        new String[]{"WhatsApp", "Línea telefónica"},
                        (dialog, which) -> {
                            String method =
                                    which == 0
                                            ? ContactCallCommand.METHOD_WHATSAPP
                                            : ContactCallCommand.METHOD_LINE;

                            showCallConfirmation(
                                    resolution,
                                    method
                            );
                        }
                )
                .setNegativeButton("Cancelar", null)
                .show();

        return true;
    }

    private void showCallConfirmation(
            ContactCallCommand.Resolution resolution,
            String method
    ) {
        String label =
                ContactCallCommand.METHOD_WHATSAPP.equals(method)
                        ? "WhatsApp"
                        : "línea";

        new AlertDialog.Builder(this)
                .setTitle("Confirmar llamada")
                .setMessage(
                        "¿Llamar a "
                                + resolution.displayName
                                + " por "
                                + label
                                + "?"
                )
                .setPositiveButton(
                        "Sí, confirmar",
                        (dialog, which) ->
                                performConfirmedCall(
                                        resolution,
                                        method
                                )
                )
                .setNegativeButton(
                        "Cancelar",
                        (dialog, which) ->
                                append(
                                        "ALMA: Cancelado. No hice la llamada."
                                )
                )
                .show();
    }

    private void performConfirmedCall(
            ContactCallCommand.Resolution resolution,
            String method
    ) {
        if (ContactCallCommand.METHOD_WHATSAPP.equals(method)) {
            openWhatsAppContact(resolution);
            return;
        }

        if (checkSelfPermission(Manifest.permission.CALL_PHONE)
                != PackageManager.PERMISSION_GRANTED) {
            append(
                    "ALMA: Falta permiso para llamadas. Tocá PERMISOS."
            );
            requestAlmaPermissions();
            return;
        }

        Intent call = new Intent(
                Intent.ACTION_CALL,
                Uri.parse(
                        "tel:" + Uri.encode(
                                resolution.phoneNumber
                        )
                )
        );

        try {
            stopService(new Intent(this, WakeWordService.class));
            startActivity(call);
        } catch (Exception e) {
            append("ALMA: No pude iniciar la llamada.");
        }
    }

    private void openWhatsAppContact(
            ContactCallCommand.Resolution resolution
    ) {
        Intent intent = new Intent(
                Intent.ACTION_SENDTO,
                Uri.parse(
                        "smsto:" + Uri.encode(
                                resolution.phoneNumber
                        )
                )
        );

        intent.setPackage("com.whatsapp");

        try {
            startActivity(intent);
            append(
                    "ALMA: Abrí WhatsApp en "
                            + resolution.displayName
                            + ". Tocá el ícono de llamada para iniciar."
            );
        } catch (Exception first) {
            intent.setPackage("com.whatsapp.w4b");

            try {
                startActivity(intent);
                append(
                        "ALMA: Abrí WhatsApp en "
                                + resolution.displayName
                                + ". Tocá el ícono de llamada para iniciar."
                );
            } catch (Exception second) {
                append("ALMA: No encontré WhatsApp instalado.");
            }
        }
    }

    private boolean handleCalendarCommand(String message) {
        CalendarCommand.Draft draft =
                CalendarCommand.parse(message);

        if (draft == null) {
            return false;
        }

        append("Vos: " + message);
        messageInput.setText("");

        Intent intent = new Intent(Intent.ACTION_INSERT);
        intent.setData(
                android.provider.CalendarContract.Events.CONTENT_URI
        );
        intent.putExtra(
                android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME,
                draft.startMillis
        );
        intent.putExtra(
                android.provider.CalendarContract.EXTRA_EVENT_END_TIME,
                draft.endMillis
        );
        intent.putExtra(
                android.provider.CalendarContract.Events.TITLE,
                draft.title
        );

        append(
                "ALMA: Preparé el evento "
                        + draft.title
                        + ". Revisalo y guardalo en el calendario."
        );

        stopService(new Intent(this, WakeWordService.class));

        try {
            startActivity(intent);
        } catch (Exception e) {
            append("ALMA: No encontré una aplicación de calendario.");
        }

        return true;
    }

    private boolean handleNavigationCommand(String message) {
        String destination =
                NavigationCommand.parseDestination(message);

        if (destination == null) {
            return false;
        }

        append("Vos: " + message);
        messageInput.setText("");
        append("ALMA: Abriendo navegación a " + destination + ".");

        String encoded =
                android.net.Uri.encode(destination);

        Intent maps = new Intent(
                Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=" + encoded)
        );

        maps.setPackage("com.google.android.apps.maps");

        stopService(
                new Intent(this, WakeWordService.class)
        );

        try {
            startActivity(maps);
        } catch (Exception e) {
            Intent fallback = new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:0,0?q=" + encoded)
            );
            startActivity(fallback);
        }

        return true;
    }

    private boolean handleLocalAppLaunchCommand(String message) {
        AppLaunchCommand.Target target = AppLaunchCommand.parse(message);

        if (target == null) {
            return false;
        }

        for (String packageName : target.packages) {
            Intent launch =
                    getPackageManager().getLaunchIntentForPackage(packageName);

            if (launch != null) {
                append("Vos: " + message);
                messageInput.setText("");
                append("ALMA: Abriendo " + target.label + ".");

                stopService(new Intent(this, WakeWordService.class));
                startActivity(launch);
                return true;
            }
        }

        append("Vos: " + message);
        messageInput.setText("");
        append("ALMA: No encontré " + target.label + " instalado.");
        return true;
    }

    private void sendImage(byte[] imageBytes) {
        sendMessagePayload("__IMAGE__:" + Base64.encodeToString(imageBytes, Base64.NO_WRAP));
    }

    private int chatDp(float value) {
        return Math.round(value *
            getResources().getDisplayMetrics().density);
    }


    private CharSequence formatAlmaText(String text) {

        android.text.SpannableStringBuilder out =
            new android.text.SpannableStringBuilder();

        boolean inCode = false;

        String[] lines = text.split("\\n", -1);

        for (int i = 0; i < lines.length; i++) {

            String line = lines[i];

            if (i > 0) out.append("\n");

            if (line.trim().startsWith("```")) {
                inCode = !inCode;
                out.append(line);
                continue;
            }

            if (inCode) {
                out.append(line);
                continue;
            }

            boolean heading =
                line.matches("^#{1,6}\\s+.*");

            if (heading)
                line = line.replaceFirst(
                    "^#{1,6}\\s+", "");

            line = line.replaceFirst(
                "^([-*])\\s+", "• ");

            int start = out.length();

            java.util.regex.Matcher m =
                java.util.regex.Pattern.compile(
                    "(`[^`\\n]+`)|(\\*\\*([^*]+)\\*\\*)")
                    .matcher(line);

            int position = 0;

            while (m.find()) {

                out.append(line.substring(
                    position, m.start()));

                int begin = out.length();

                if (m.group(1) != null) {
                    out.append(m.group());
                } else {
                    out.append(m.group(3));

                    out.setSpan(
                        new android.text.style.StyleSpan(
                            android.graphics.Typeface.BOLD),
                        begin, out.length(), 33);
                }

                position = m.end();
            }

            out.append(line.substring(position));

            if (heading && out.length() > start) {

                out.setSpan(
                    new android.text.style.StyleSpan(
                        android.graphics.Typeface.BOLD),
                    start, out.length(), 33);

                out.setSpan(
                    new android.text.style.RelativeSizeSpan(
                        1.20f),
                    start, out.length(), 33);
            }
        }

        return out;
    }

    private void renderChatHistory(String history) {

        if (history == null) history = "";

        ScrollView scroll = findViewById(R.id.chatScroll);

        if (!writtenChatMode) {
            if (scroll.getChildAt(0) != chatText) {
                scroll.removeAllViews();
                scroll.addView(chatText,
                    new ScrollView.LayoutParams(-1, -2));
            }

            chatText.setText(history);
            return;
        }

        LinearLayout messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(chatDp(4), chatDp(12),
            chatDp(4), chatDp(12));

        boolean dark =
            (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;

        java.util.regex.Matcher matcher =
            java.util.regex.Pattern.compile(
                "(?:\\A|(?<=\\n\\n))(Vos:|ALMA:|ALMA ERROR:|ALMA \\[alarmas\\]:)")
                .matcher(history);

        java.util.List<Integer> starts =
            new java.util.ArrayList<>();

        starts.add(0);

        while (matcher.find()) {
            if (matcher.start() > 0)
                starts.add(matcher.start());
        }

        starts.add(history.length());

        for (int i = 0; i + 1 < starts.size(); i++) {

            String entry = history.substring(
                starts.get(i), starts.get(i + 1)).trim();

            if (entry.isEmpty()) continue;

            boolean user = entry.startsWith("Vos:");

            android.widget.TextView bubble =
                new android.widget.TextView(this);

            bubble.setTextSize(16);
            bubble.setTextIsSelectable(true);
            bubble.setLineSpacing(chatDp(4), 1f);
            bubble.setTextColor(dark
                ? 0xFFF5F3F8 : 0xFF202024);

            bubble.setPadding(chatDp(15), chatDp(12),
                chatDp(15), chatDp(12));

            android.text.SpannableString display =
                new android.text.SpannableString(
                    user ? entry : formatAlmaText(entry));

            int roleEnd = entry.indexOf(':');

            if (roleEnd >= 0 && roleEnd < 25)
                display.setSpan(
                    new android.text.style.StyleSpan(
                        android.graphics.Typeface.BOLD),
                    0, roleEnd + 1, 33);

            bubble.setText(display);

            if (user) {
                android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();

                bg.setColor(dark
                    ? 0xFF373044 : 0xFFECE6F5);

                bg.setCornerRadius(chatDp(20));
                bubble.setBackground(bg);

                bubble.setMaxWidth((int)
                    (getResources().getDisplayMetrics()
                        .widthPixels * 0.82));
            }

            LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                    user ? -2 : -1, -2);

            lp.gravity = user
                ? android.view.Gravity.END
                : android.view.Gravity.START;

            lp.bottomMargin = chatDp(12);

            messages.addView(bubble, lp);
        }

        scroll.removeAllViews();
        scroll.addView(messages,
            new ScrollView.LayoutParams(-1, -2));
    }

    private void setChatIcon(Button button, int resource) {

        android.graphics.drawable.Drawable icon =
            getDrawable(resource).mutate();

        icon.setTintList(button.getTextColors());

        button.setCompoundDrawablesWithIntrinsicBounds(
            null, icon, null, null);
    }

    private TextView writtenChatStatus;

    private void refreshWrittenChatStatus() {

        if (writtenChatStatus == null) return;

        boolean busy = writtenChatMode
            && !sendButton.isEnabled();

        writtenChatStatus.setVisibility(busy
            ? android.view.View.VISIBLE
            : android.view.View.GONE);
    }

    private void setChatSendEnabled(boolean enabled) {

        if (android.os.Looper.myLooper()
                != android.os.Looper.getMainLooper()) {
            runOnUiThread(() ->
                setChatSendEnabled(enabled));
            return;
        }

        sendButton.setEnabled(enabled);
        refreshWrittenChatStatus();
    }

    private void setupWrittenChatMode() {
        Button toggle = findViewById(R.id.chatModeButton);
        android.view.View normal = findViewById(R.id.standardChatPanel);
        LinearLayout written = findViewById(R.id.writtenChatPanel);
        LinearLayout composer = findViewById(R.id.writtenComposer);
        ScrollView scroll = findViewById(R.id.chatScroll);

        LinearLayout original =
            (LinearLayout) scroll.getParent();

        final CharSequence originalHint = messageInput.getHint();
        final CharSequence originalSend = sendButton.getText();

        final CharSequence originalSendDescription =
            sendButton.getContentDescription();

        final android.graphics.drawable.Drawable[] originalSendIcons =
            sendButton.getCompoundDrawables();
        final boolean originalSelectable = chatText.isTextSelectable();

        final android.graphics.drawable.Drawable originalInputBackground =
            messageInput.getBackground();

        final int[] originalPadding = {
            messageInput.getPaddingLeft(),
            messageInput.getPaddingTop(),
            messageInput.getPaddingRight(),
            messageInput.getPaddingBottom()
        };

        final int originalInputType =
            messageInput.getInputType();

        final int originalMaxLines =
            messageInput.getMaxLines();

        boolean darkComposer =
            (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;

        android.graphics.drawable.GradientDrawable composerBg =
            new android.graphics.drawable.GradientDrawable();

        composerBg.setColor(darkComposer
            ? 0xFF292630 : 0xFFF3F0F7);

        composerBg.setCornerRadius(chatDp(24));

        composerBg.setStroke(chatDp(1),
            darkComposer ? 0xFF49434F : 0xFFD9D2E1);

        composer.setBackground(composerBg);
        composer.setPadding(chatDp(8), chatDp(6),
            chatDp(8), chatDp(6));

        composer.setGravity(
            android.view.Gravity.BOTTOM);


        LinearLayout writtenAvatarHeader =
            new LinearLayout(this);

        writtenAvatarHeader.setOrientation(
            LinearLayout.HORIZONTAL);

        writtenAvatarHeader.setGravity(
            android.view.Gravity.CENTER_VERTICAL);

        writtenAvatarHeader.setPadding(
            chatDp(8), chatDp(8),
            chatDp(8), chatDp(12));

        android.widget.ImageView portrait =
            new android.widget.ImageView(this);

        portrait.setImageResource(
            R.drawable.alma_avatar_rostro);

        portrait.setScaleType(
            android.widget.ImageView.ScaleType.CENTER_CROP);

        android.graphics.drawable.GradientDrawable frame =
            new android.graphics.drawable.GradientDrawable();

        frame.setColor(0xFF30283D);
        frame.setCornerRadius(chatDp(30));

        portrait.setBackground(frame);
        portrait.setClipToOutline(true);
        portrait.setContentDescription("Rostro de ALMA");

        writtenAvatarHeader.addView(portrait,
            new LinearLayout.LayoutParams(
                chatDp(56), chatDp(56)));

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);

        identity.setPadding(
            chatDp(14), 0, 0, 0);

        TextView name = new TextView(this);
        name.setText("ALMA");
        name.setTextSize(22);
        name.setTypeface(null,
            android.graphics.Typeface.BOLD);

        TextView subtitle = new TextView(this);
        subtitle.setText("Tu asistente personal");
        subtitle.setTextSize(12);
        subtitle.setAlpha(0.75f);

        identity.addView(name);
        identity.addView(subtitle);

        writtenAvatarHeader.addView(identity);

        written.addView(writtenAvatarHeader, 0,
            new LinearLayout.LayoutParams(-1, -2));

        int scrollIndex = original.indexOfChild(scroll);
        int inputIndex = original.indexOfChild(messageInput);
        int sendIndex = original.indexOfChild(sendButton);

        android.view.ViewGroup.LayoutParams scrollParams = scroll.getLayoutParams();
        android.view.ViewGroup.LayoutParams inputParams = messageInput.getLayoutParams();
        android.view.ViewGroup.LayoutParams sendParams = sendButton.getLayoutParams();

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        Button attach = new Button(this);
        attach.setText("Archivo");
        setChatIcon(attach, R.drawable.alma_chat_attach);
        attach.setAllCaps(false);
        attach.setContentDescription("Adjuntar archivo");

        Button photo = new Button(this);
        photo.setText("Cámara");
        setChatIcon(photo, R.drawable.alma_chat_camera);
        photo.setAllCaps(false);
        photo.setContentDescription("Abrir camara");

        photo.setOnClickListener(v -> {
            if (!waitingForResponse
                    && !audioPlaying
                    && !manualVoiceActive)
                cameraButton.performClick();
        });

        Button microphone = new Button(this);
        microphone.setText("Voz");
        setChatIcon(microphone, R.drawable.alma_chat_voice);
        microphone.setAllCaps(false);
        microphone.setContentDescription("Conversar por voz");

        actions.addView(attach,
            new LinearLayout.LayoutParams(0, -2, 1f));

        actions.addView(photo,
            new LinearLayout.LayoutParams(0, -2, 1f));

        actions.addView(microphone,
            new LinearLayout.LayoutParams(0, -2, 1f));

        writtenChatStatus = new TextView(this);
        writtenChatStatus.setText(
            "ALMA está procesando...");
        writtenChatStatus.setTextSize(13);
        writtenChatStatus.setAlpha(0.8f);

        writtenChatStatus.setPadding(
            chatDp(12), chatDp(6),
            chatDp(12), chatDp(6));

        writtenChatStatus.setAccessibilityLiveRegion(
            android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);

        writtenChatStatus.setVisibility(
            android.view.View.GONE);

        written.addView(writtenChatStatus,
            written.indexOfChild(composer),
            new LinearLayout.LayoutParams(-1, -2));

        written.addView(actions,
            written.indexOfChild(composer));

        attach.setOnClickListener(v -> {
            if (!waitingForResponse && !audioPlaying)
                fileButton.performClick();
        });

        microphone.setOnClickListener(v -> {
            if (waitingForResponse || audioPlaying || manualVoiceActive)
                return;

            if (writtenChatMode)
                toggle.performClick();

            if (!writtenChatMode)
                voiceButton.performClick();
        });

        toggle.setOnClickListener(v -> {
            if (waitingForResponse || audioPlaying || manualVoiceActive) return;

            if (!writtenChatMode) {
                original.removeView(scroll);
                original.removeView(messageInput);
                original.removeView(sendButton);

                written.addView(scroll, 1,
                    new LinearLayout.LayoutParams(-1, 0, 1f));

                composer.addView(messageInput,
                    new LinearLayout.LayoutParams(0, -2, 1f));

                composer.addView(sendButton,
                    new LinearLayout.LayoutParams(-2, -2));

                normal.setVisibility(android.view.View.GONE);
                written.setVisibility(android.view.View.VISIBLE);
                writtenChatMode = true;
                refreshWrittenChatStatus();
                toggle.setText("MODO VOZ");
                messageInput.setHint("Escribile a ALMA...");
                messageInput.setBackground(null);
                messageInput.setInputType(
                    android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

                messageInput.setMaxLines(6);
                messageInput.setPadding(
                    chatDp(12), chatDp(12),
                    chatDp(8), chatDp(12));
                sendButton.setText("");
                sendButton.setContentDescription("Enviar mensaje");
                setChatIcon(sendButton, R.drawable.alma_chat_send);
                chatText.setTextIsSelectable(true);
                renderChatHistory(ChatHistoryStore.load(this));
            } else {
                written.removeView(scroll);
                composer.removeView(messageInput);
                composer.removeView(sendButton);

                original.addView(scroll, scrollIndex, scrollParams);
                original.addView(messageInput, inputIndex, inputParams);
                original.addView(sendButton, sendIndex, sendParams);

                written.setVisibility(android.view.View.GONE);
                normal.setVisibility(android.view.View.VISIBLE);
                writtenChatMode = false;
                refreshWrittenChatStatus();
                toggle.setText("MODO ESCRITO");
                messageInput.setHint(originalHint);
                messageInput.setBackground(
                    originalInputBackground);

                messageInput.setInputType(
                    originalInputType);

                messageInput.setMaxLines(
                    originalMaxLines);

                messageInput.setPadding(
                    originalPadding[0],
                    originalPadding[1],
                    originalPadding[2],
                    originalPadding[3]);
                sendButton.setText(originalSend);
                sendButton.setContentDescription(
                    originalSendDescription);

                sendButton.setCompoundDrawables(
                    originalSendIcons[0],
                    originalSendIcons[1],
                    originalSendIcons[2],
                    originalSendIcons[3]);
                chatText.setTextIsSelectable(originalSelectable);
                renderChatHistory(ChatHistoryStore.load(this));
            }

            scroll.post(() -> scroll.scrollTo(0,
                (scroll.getChildAt(0) == null ? 0 : scroll.getChildAt(0).getHeight())));
        });
    }

    private void sendMessage() {
        sendMessagePayload(messageInput.getText().toString().trim());
    }

    private void sendMessagePayload(String message) {

        if (ChatHistoryStore.isRecoveryPending(this)) {
            android.widget.Toast.makeText(
                this,
                "Finaliza la recuperacion de memoria antes de conversar.",
                android.widget.Toast.LENGTH_LONG
            ).show();
            return;
        }

        final boolean isImage = message.startsWith("__IMAGE__:");
        final boolean privateTurn =
            !isImage && HistoryPrivacy.isPrivate(message);
        if (message.isEmpty()) {
            startWakeWordListening();
            return;
        }

        if (!privateTurn && !isImage && handleNotificationCommand(message)) {
            return;
        }

        if (!privateTurn && !isImage && handleContactMessageCommand(message)) {
            return;
        }

        if (!privateTurn && !isImage && handleCallCommand(message)) {
            return;
        }

        if (!privateTurn && !isImage && handleCalendarCommand(message)) {
            return;
        }

        if (!privateTurn && !isImage && handleNavigationCommand(message)) {
            return;
        }

        if (!privateTurn && !isImage && handleLocalAppLaunchCommand(message)) {
            return;
        }

        String token = tokenStore.load();
        if (token == null) {
            requestAccessKey();
            startWakeWordListening();
            return;
        }

        if (!privateTurn && !isImage && handleLocalAlarmCommand(message, token)) {
            return;
        }

        if (!privateTurn && !isImage) {
            String timeReply = AlmaTimeCommand.respondDirect(message);
            if (timeReply != null) {
                append("Vos: " + message);
                messageInput.setText("");
                setChatSendEnabled(false);
                waitingForResponse = true;
                finishTvCommand(timeReply, token);
                return;
            }
        }

        if (!privateTurn && !isImage && handleLocalYoutubeCommand(message, token)) {
            return;
        }

        if (!privateTurn && !isImage && handleLocalTvCommand(message, token)) {
            return;
        }

        if (!privateTurn && !isImage && handleRouteMemoryQuestion(message, token)) {
            return;
        }

        if (!privateTurn && !isImage && sendLiveVisionMessage(message, token)) {
            return;
        }

        handler.removeCallbacks(conversationTimeoutRunnable);
        waitingForResponse = true;

        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {
            }
        }

        if (!privateTurn) append(message.startsWith("__IMAGE__:") ? "Vos: [Foto]" : "Vos: " + message);
        messageInput.setText("");
        setChatSendEnabled(false);

        new Thread(() -> {
            try {
                String reply = privateTurn
                    ? api.chat(userId, sessionId, message, token)
                    : message.startsWith("__IMAGE__:") ? api.chatWithImage(userId, sessionId, "Mirá esta imagen y contame qué ves", message.substring(10), "image/jpeg", token) : AlmaReadOnlyCoordinator.reply(getApplicationContext(), api, userId, sessionId, message, token);
                if (!privateTurn && openYoutubeReply(reply)) { runOnUiThread(() -> setChatSendEnabled(true)); return; }
                byte[] audio = replyAudio(reply, token);

                runOnUiThread(() -> {
                    waitingForResponse = false;
                    if (!privateTurn) append("ALMA: " + reply);
                    else if (writtenChatMode) {
                        new android.app.AlertDialog.Builder(this)
                            .setTitle("Respuesta privada")
                            .setMessage(reply)
                            .setPositiveButton("Cerrar", null)
                            .show();
                    }
                    playAudio(audio);
                });
            } catch (Exception e) {
                if (e.getMessage() != null && e.getMessage().contains("401")) {
                    tokenStore.clear();

                    runOnUiThread(() -> {
                        waitingForResponse = false;
                        append("ALMA: La clave de acceso no es válida. Volvé a ingresarla.");
                        requestAccessKey();
                        resumeHandsFreeAfterResponse();
                    });
                } else {
                    runOnUiThread(() -> {
                        waitingForResponse = false;
                        if (!privateTurn) append(
                                "ALMA ERROR: "
                                        + e.getClass().getSimpleName()
                                        + ": "
                                        + String.valueOf(e.getMessage())
                        );
                        resumeHandsFreeAfterResponse();
                    });
                }
            } finally {
                runOnUiThread(() -> setChatSendEnabled(true));
            }
        }).start();
    }

    private boolean openYoutubeReply(String r){int p=r.indexOf("youtube.com/watch?v=");if(p<0)return false;int s=p+20,e=s;String ok="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-";while(e<r.length()&&ok.indexOf(r.charAt(e))>=0)e++;String id=r.substring(s,e);if(id.isEmpty())return false;runOnUiThread(()->{waitingForResponse=false;append("ALMA: Abriendo video en YouTube");Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/watch?v="+id));i.setPackage("com.google.android.youtube");try{startActivity(i);}catch(Exception ex){i.setPackage(null);startActivity(i);}});return true;}

    private byte[] replyAudio(String reply, String token)
            throws Exception {
        if (writtenChatMode) return null;
        return api.tts(reply, token);
    }

    private void playAudio(byte[] audio) {
        if (audio == null && writtenChatMode) {
            audioPlaying = false;
            resumeHandsFreeAfterResponse();
            return;
        }

        try {
            audioPlaying = true;

            if (speechRecognizer != null) {
                try {
                    speechRecognizer.cancel();
                } catch (Exception ignored) {
                }
            }

            File file = File.createTempFile(
                    "alma_voice_",
                    ".mp3",
                    getCacheDir()
            );

            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(audio);
            }

            currentPlayer = new MediaPlayer();
            currentPlayer.setDataSource(file.getAbsolutePath());

            currentPlayer.setOnCompletionListener(mp -> {
                mp.release();
                currentPlayer = null;
                file.delete();

                audioPlaying = false;
                resumeHandsFreeAfterResponse();
            });

            currentPlayer.setOnErrorListener((mp, what, extra) -> {
                mp.release();
                currentPlayer = null;
                file.delete();

                audioPlaying = false;
                resumeHandsFreeAfterResponse();
                return true;
            });

            currentPlayer.prepare();
            currentPlayer.setPlaybackParams(
                    currentPlayer
                            .getPlaybackParams()
                            .setSpeed(1.0f)
                            .setPitch(1.0f)
            );
            currentPlayer.start();
        } catch (Exception e) {
            audioPlaying = false;
            append("ALMA: No pude reproducir la voz.");
            resumeHandsFreeAfterResponse();
        }
    }

    private void resumeHandsFreeAfterResponse() {
        if (!handsFreeMode) {
            return;
        }

        startWakeWordListening();

        if (conversationActive) {
            handler.removeCallbacks(conversationTimeoutRunnable);
            handler.postDelayed(
                    conversationTimeoutRunnable,
                    CONVERSATION_SILENCE_MS
            );
        }
    }

    private void append(String line) {
        if (line != null && line.startsWith("ALMA: ")) {
            lastAlmaReply = line.substring(6).trim();
        }

        ChatHistoryStore.append(this, line);
        renderChatHistory(ChatHistoryStore.load(this));
        if (writtenChatMode) {
            ScrollView scroll = findViewById(R.id.chatScroll);
            scroll.post(() -> scroll.scrollTo(0, (scroll.getChildAt(0) == null ? 0 : scroll.getChildAt(0).getHeight())));
        }
    }

    @Override
    protected void onStop() {
        if (routeRecording) stopRouteRecording(false);
        if (liveVisionActive) stopLiveVision();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handsFreeMode = false;
        handler.removeCallbacksAndMessages(null);
        routeHandler.removeCallbacksAndMessages(null);

        if (speechRecognizer != null) {
            speechRecognizer.destroy();
            speechRecognizer = null;
        }

        if (currentPlayer != null) {
            try {
                currentPlayer.release();
            } catch (Exception ignored) {
            }
            currentPlayer = null;
        }

        if (liveVisionProvider != null) {
            liveVisionProvider.unbindAll();
        }

        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }

        super.onDestroy();
    }
}
