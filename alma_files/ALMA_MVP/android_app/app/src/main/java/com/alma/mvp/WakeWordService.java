package com.alma.mvp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.MediaPlayer;
import android.provider.MediaStore;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.alma.mvp.tv.TvDirectBridge;
import com.alma.mvp.alarm.AlmaAlarmCommand;
import com.alma.mvp.alarm.AlmaAlarmScheduler;

import java.io.File;
import java.io.FileOutputStream;
import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public class WakeWordService extends Service
        implements VoskWakeWord.Listener {

    private static final String CHANNEL_ID =
            "alma_hands_free_silent_v3";
    private static final int NOTIFICATION_ID = 41;
    private static final long CONVERSATION_IDLE_MS = 10000L;

    private static final Pattern END_PHRASE = Pattern.compile(
            "^(chau|chao|adios|listo|gracias|terminamos|"
                    + "eso es todo|nada mas|hasta luego)$"
    );

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private final AlmaApiClient api = new AlmaApiClient();
    private final String userId = "android_prueba_alarmas_0810";
    private String sessionId;

    private SecureTokenStore tokenStore;
    private MediaPlayer currentPlayer;
    private File currentAudioFile;
    private VoskWakeWord voskWakeWord;

    private boolean speaking = false;
    private boolean conversationActive = false;
    private boolean destroyed = false;
    private ComposeCommand.Draft pendingComposeDraft = null;
    private CalendarCommand.Draft pendingCalendarDraft = null;
    private ContactCallCommand.Resolution pendingCall = null;
    private String pendingCallMethod = null;
    private ContactMessageCommand.Draft pendingContactMessage = null;
    private ContactCallCommand.Resolution pendingMessageContact = null;
    private String pendingMessageMethod = null;

    private static final long WAKE_FULL_RESET_MS = 120000L;

    private final Runnable wakeFullReset = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;

            if (!speaking && !conversationActive
                    && voskWakeWord != null) {
                diag("WAKE REINICIO COMPLETO DEL MOTOR");
                voskWakeWord.destroy();
                voskWakeWord = new VoskWakeWord(
                        WakeWordService.this,
                        WakeWordService.this
                );
                voskWakeWord.startWake();
            }

            handler.postDelayed(this, WAKE_FULL_RESET_MS);
        }
    };


    private boolean initiativePreparing = false;
    private long nextInitiativeAttempt = 0L;

    private boolean canOfferInitiative() {

        if (destroyed || speaking || conversationActive
                || ChatHistoryStore.isRecoveryPending(this)
                || currentPlayer != null
                || voskWakeWord == null
                || alarmVoicePending()
                || pendingComposeDraft != null
                || pendingCalendarDraft != null
                || pendingCall != null
                || pendingContactMessage != null
                || pendingMessageContact != null
                || com.alma.mvp.alarm.AlmaAlarmService.isActive()
                || !AlmaInitiativeControl.enabled(this))
            return false;

        if (getSharedPreferences("alma_runtime", MODE_PRIVATE)
                .getBoolean("meeting_mode", false))
            return false;

        int hour = java.time.ZonedDateTime.now().getHour();

        if (hour < 9 || hour >= 21)
            return false;

        if (System.currentTimeMillis()
                - lastWakeAcceptedAt < 60000L)
            return false;

        android.os.PowerManager power =
            getSystemService(android.os.PowerManager.class);

        android.media.AudioManager audio =
            getSystemService(android.media.AudioManager.class);

        NotificationManager notifications =
            getSystemService(NotificationManager.class);

        return power != null && !power.isInteractive()
            && audio != null && !audio.isMusicActive()
            && audio.getMode() ==
                android.media.AudioManager.MODE_NORMAL
            && notifications != null
            && notifications.getCurrentInterruptionFilter()
                == NotificationManager.INTERRUPTION_FILTER_ALL;
    }

    private final Runnable initiativeReview = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;

            try {
                reviewInitiative();
            } catch (Exception e) {
                android.util.Log.w("ALMA-Initiative",
                    "Revision no disponible", e);
            } finally {
                if (!destroyed)
                    handler.postDelayed(this, 300000L);
            }
        }
    };

    private void reviewInitiative() throws Exception {

        if (initiativePreparing || !canOfferInitiative()
                || System.currentTimeMillis()
                    < nextInitiativeAttempt)
            return;

        AlmaPendingQuestions q =
            AlmaReadOnlyCoordinator.questions(this);

        if (!q.beginReview(System.currentTimeMillis())) return;
        final String pending = q.peek();
        final String lastLearning = q.lastLearning();
        initiativePreparing = true;
        nextInitiativeAttempt = System.currentTimeMillis() + 900000L;

        new Thread(() -> {
            byte[] prepared = null;
            String question = null;
            String action = "silence";
            String evidence = "";
            String reason = "";
            try {
                String token = tokenStore.load();
                if (token != null && !token.trim().isEmpty()) {
                    org.json.JSONObject review = api.reviewInitiative(
                        userId, sessionId, pending, lastLearning, token);
                    action = review.optString("action", "silence");
                    evidence = review.optString("evidence", "");
                    reason = review.optString("reason", "").trim();
                    if ("ask".equals(action)) {
                        question = review.optString("question", "").trim();
                        if (!reason.isEmpty() && reason.length() <= 500
                                && !question.isEmpty() && question.length() <= 500
                                && (pending == null || pending.equals(question)))
                            prepared = api.tts(question, token);
                    }
                }
            } catch (Exception e) {
                android.util.Log.w("ALMA-Initiative", "Revision no disponible", e);
            }
            final byte[] speech = prepared;
            final String invitation = question;
            final String decision = action;
            final String proof = evidence;
            final String motive = reason;
            handler.post(() -> {
                initiativePreparing = false;
                if (!canOfferInitiative()) return;
                try {
                    synchronized (q) {
                        if (!q.isCurrent(pending)) return;
                        if ("resolved".equals(decision) && pending != null
                                && !proof.trim().isEmpty()) {
                            // Archive the closed question and its context; do not run tasks.
                            q.discardIfCurrent(pending);
                            return;
                        }
                        if (!"ask".equals(decision) || speech == null || speech.length == 0
                                || invitation == null || invitation.isEmpty()) return;
                        if (pending == null && !q.offerInitiative(invitation, motive)) return;
                        String claimed = q.claimForConversation(System.currentTimeMillis(),
                            AlmaInitiativeControl.enabled(this), false, java.time.ZoneId.systemDefault());
                        if (claimed == null || !claimed.equals(invitation)) return;
                    }
                    speaking = true;
                    voskWakeWord.stopListening();
                    saveVoiceHistory("ALMA [iniciativa]: " + invitation);
                    playAudio(speech, this::resetToWakeMode);
                } catch (Exception e) {
                    speaking = false;
                    resetToWakeMode();
                }
            });
        }, "ALMA-Initiative").start();
    }


    private volatile byte[] wakeAckAudio;
    private static final long WAKE_SECURITY_COOLDOWN_MS = 4000L;
    private static final long ACTION_CONFIRMATION_TTL_MS = 45000L;

    private long lastWakeAcceptedAt = 0L;
    private long pendingCallStartedAt = 0L;
    private long pendingMessageStartedAt = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        sessionId = ChatHistoryStore.sessionId(this);
        diag("BUILD " + BUILD_ID + " INTERRUPT_ENABLED=" + INTERRUPT_ENABLED);

        tokenStore = new SecureTokenStore(this);
        voskWakeWord = new VoskWakeWord(this, this);

        createNotificationChannel();

        startForeground(
                NOTIFICATION_ID,
                buildNotification("Esperando que digas \"ALMA\"")
        );

        preloadWakeAcknowledgement();
        voskWakeWord.startWake();
        handler.postDelayed(wakeFullReset, WAKE_FULL_RESET_MS);
        handler.postDelayed(initiativeReview, 60000L);

    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {
        return START_STICKY;
    }

    private String normalize(String text) {
        if (text == null) return "";

        return Normalizer.normalize(
                        text,
                        Normalizer.Form.NFD
                )
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    private String removeWakeWord(String text) {
        if (text == null) return "";

        return text.replaceFirst(
                "(?i)^\\s*(?:hola\\s+)?alma\\b[\\s,:-]*",
                ""
        ).trim();
    }

    private boolean isEndPhrase(String text) {
        return END_PHRASE.matcher(normalize(text)).matches();
    }

    private void activateConversation(String recognizedText) {
        if (destroyed || conversationActive || speaking) {
            return;
        }

        conversationActive = true;
        updateNotification("ALMA te escuchó");

        String remainder = removeWakeWord(recognizedText);

        if (!remainder.isEmpty()) {
            sendToAlma(remainder);
            return;
        }

        playWakeAcknowledgement();
    }

    private void playWakeAcknowledgement() {
        byte[] cached = wakeAckAudio;

        if (cached != null && cached.length > 0) {
            playAudio(
                    cached,
                    this::resumeConversationListening
            );
            return;
        }

        speakAlmaText(
                "Sí, te escucho.",
                this::resumeConversationListening
        );
    }

    private void preloadWakeAcknowledgement() {
        new Thread(() -> {
            String token = tokenStore.load();

            if (token == null || token.trim().isEmpty()) {
                handler.postDelayed(this::preloadWakeAcknowledgement, 1500);
                return;
            }

            try {
                wakeAckAudio =
                        api.tts("Sí, te escucho.", token);
            } catch (Exception ignored) {
            }
        }, "ALMA-Wake-Ack-Preload").start();
    }

    private void resumeConversationListening() {
        if (currentPlayer != null) return;
        if (destroyed || voskWakeWord == null) return;

        speaking = false;
        conversationActive = true;
        updateNotification("Conversación activa");

        voskWakeWord.startConversation(
                CONVERSATION_IDLE_MS
        );
    }

    private void resetToWakeMode() {
        if (currentPlayer != null) return;
        if (destroyed || voskWakeWord == null) return;

        speaking = false;
        conversationActive = false;
        updateNotification("Esperando que digas \"ALMA\"");

        voskWakeWord.startWake();
    }


    private boolean handlePendingComposeConfirmation(String message) {
        if (pendingComposeDraft == null) {
            return false;
        }

        String n = normalize(message);

        boolean confirmed =
                n.equals("si")
                || n.equals("si envia")
                || n.equals("si envialo")
                || n.equals("envia")
                || n.equals("envialo")
                || n.equals("confirmo");

        boolean cancelled =
                n.equals("no")
                || n.equals("cancela")
                || n.equals("cancelalo")
                || n.equals("espera")
                || n.equals("dejalo");

        if (cancelled) {
            pendingComposeDraft = null;

            speakAlmaText(
                    "Cancelado. No envié nada.",
                    this::resetToWakeMode
            );

            return true;
        }

        if (!confirmed) {
            speakAlmaText(
                    "No te entendí. Decí sí, enviá, o cancelá.",
                    this::resumeConversationListening
            );

            return true;
        }

        ComposeCommand.Draft draft = pendingComposeDraft;
        pendingComposeDraft = null;

        speakAlmaText(
                "Confirmado. Abro el mensaje listo para enviar.",
                () -> openComposeDraft(draft)
        );

        return true;
    }

    private boolean handleMeetingModeCommand(String message) {
        String n = normalize(message);

        boolean enable =
                n.equals("modo reunion")
                || n.equals("activa modo reunion")
                || n.equals("activar modo reunion")
                || n.equals("inicia modo reunion")
                || n.equals("inicia reunion")
                || n.equals("empeza reunion");

        if (!enable) {
            return false;
        }

        getSharedPreferences(
                "alma_runtime",
                android.content.Context.MODE_PRIVATE
        ).edit()
         .putBoolean("meeting_mode", true)
         .apply();

        speakAlmaText(
                "Modo reunión activado. Dejo de escuchar hasta que lo desactives.",
                this::stopSelf
        );

        return true;
    }

    private boolean handleComposeRequest(String message) {
        ComposeCommand.Draft draft =
                ComposeCommand.parse(message);

        if (draft == null) {
            return false;
        }

        pendingComposeDraft = draft;

        String label =
                "whatsapp".equals(draft.type)
                        ? "WhatsApp"
                        : "correo";

        speakAlmaText(
                "Preparé el " + label
                        + " que dice: "
                        + draft.text
                        + ". ¿Confirmás? Decí sí, enviá, o cancelá.",
                this::resumeConversationListening
        );

        return true;
    }

    private void openComposeDraft(ComposeCommand.Draft draft) {
        if (draft == null) {
            resetToWakeMode();
            return;
        }

        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, draft.text);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            if ("whatsapp".equals(draft.type)) {
                intent.setPackage("com.whatsapp");

                try {
                    startActivity(intent);
                } catch (Exception first) {
                    intent.setPackage("com.whatsapp.w4b");
                    startActivity(intent);
                }

            } else {
                intent.setPackage("com.google.android.gm");
                startActivity(intent);
            }

            speaking = false;
            stopSelf();

        } catch (Exception e) {
            intent.setPackage(null);

            try {
                Intent chooser =
                        Intent.createChooser(
                                intent,
                                "Enviar mensaje"
                        );

                chooser.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK
                );

                startActivity(chooser);
                speaking = false;
                stopSelf();

            } catch (Exception ignored) {
                speaking = false;
                resetToWakeMode();
            }
        }
    }

    private void clearPendingContactMessage() {
        pendingContactMessage = null;
        pendingMessageContact = null;
        pendingMessageMethod = null;
        pendingMessageStartedAt = 0L;
    }

    private boolean handlePendingContactMessageFlow(String message) {
        if (pendingContactMessage == null
                || pendingMessageContact == null) {
            return false;
        }

        if (pendingMessageStartedAt > 0L
                && System.currentTimeMillis() - pendingMessageStartedAt
                > ACTION_CONFIRMATION_TTL_MS) {
            clearPendingContactMessage();

            speakAlmaText(
                    "La confirmación del mensaje venció. Repetí el pedido.",
                    this::resetToWakeMode
            );

            return true;
        }

        String n = normalize(message);

        boolean cancelled =
                n.equals("no")
                || n.equals("cancela")
                || n.equals("cancelalo")
                || n.equals("espera")
                || n.equals("dejalo");

        if (cancelled) {
            clearPendingContactMessage();

            speakAlmaText(
                    "Cancelado. No envié nada.",
                    this::resetToWakeMode
            );

            return true;
        }

        if (pendingMessageMethod == null) {
            String method =
                    ContactMessageCommand.parseMethod(message);

            if (method == null) {
                speakAlmaText(
                        "Decime WhatsApp o mensaje de texto.",
                        this::resumeConversationListening
                );

                return true;
            }

            pendingMessageMethod = method;
            askContactMessageConfirmation();
            return true;
        }

        boolean confirmed =
                n.equals("si")
                || n.equals("si envia")
                || n.equals("si envialo")
                || n.equals("envia")
                || n.equals("envialo")
                || n.equals("confirmo");

        if (!confirmed) {
            speakAlmaText(
                    "No te entendí. Decí sí, enviá, o cancelá.",
                    this::resumeConversationListening
            );

            return true;
        }

        ContactMessageCommand.Draft draft =
                pendingContactMessage;

        ContactCallCommand.Resolution contact =
                pendingMessageContact;

        String method = pendingMessageMethod;

        clearPendingContactMessage();

        speakAlmaText(
                "Confirmado. Abro el mensaje preparado para "
                        + contact.displayName
                        + ".",
                () -> openContactMessage(
                        contact,
                        draft.text,
                        method
                )
        );

        return true;
    }

    private boolean handleNotificationRequest(String message) {
        if (!NotificationCommand.matches(message)) {
            return false;
        }

        if (!AlmaNotificationListener.hasAccess(this)) {
            speakAlmaText(
                    "Necesito acceso a notificaciones. Abrí ALMA, tocá PERMISOS y habilitá el acceso a notificaciones.",
                    this::resetToWakeMode
            );

            return true;
        }

        String reply =
                AlmaNotificationListener.readSummary(
                        this,
                        NotificationCommand.requestedLimit(message)
                );

        speakAlmaText(
                reply,
                this::resumeConversationListening
        );

        return true;
    }

    private boolean handleContactMessageRequest(String message) {
        ContactMessageCommand.Draft draft =
                ContactMessageCommand.parse(message);

        if (draft == null) return false;

        if (checkSelfPermission(
                android.Manifest.permission.READ_CONTACTS
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {

            speakAlmaText(
                    "Necesito permiso de contactos. Abrí ALMA y tocá PERMISOS.",
                    this::resetToWakeMode
            );

            return true;
        }

        ContactCallCommand.Resolution contact =
                ContactCallCommand.resolve(
                        this,
                        draft.requestedName
                );

        if (contact.ambiguous) {
            speakAlmaText(
                    "Encontré más de un contacto parecido. Repetí el pedido usando el nombre completo.",
                    this::resumeConversationListening
            );

            return true;
        }

        if (!contact.found()) {
            speakAlmaText(
                    "No encontré ese contacto.",
                    this::resumeConversationListening
            );

            return true;
        }

        pendingContactMessage = draft;
        pendingMessageContact = contact;
        pendingMessageMethod = draft.preferredMethod;
        pendingMessageStartedAt = System.currentTimeMillis();

        if (pendingMessageMethod == null) {
            speakAlmaText(
                    "Encontré a "
                            + contact.displayName
                            + ". El mensaje dice: "
                            + draft.text
                            + ". ¿WhatsApp o mensaje de texto?",
                    this::resumeConversationListening
            );
        } else {
            askContactMessageConfirmation();
        }

        return true;
    }

    private void askContactMessageConfirmation() {
        if (pendingContactMessage == null
                || pendingMessageContact == null
                || pendingMessageMethod == null) {

            clearPendingContactMessage();
            resetToWakeMode();
            return;
        }

        String label =
                ContactMessageCommand.METHOD_WHATSAPP.equals(
                        pendingMessageMethod
                )
                        ? "WhatsApp"
                        : "mensaje de texto";

        speakAlmaText(
                "Para "
                        + pendingMessageContact.displayName
                        + ", por "
                        + label
                        + ": "
                        + pendingContactMessage.text
                        + ". ¿Confirmás? Decí sí, enviá, o cancelá.",
                this::resumeConversationListening
        );
    }

    private void openContactMessage(
            ContactCallCommand.Resolution contact,
            String text,
            String method
    ) {
        Intent intent = new Intent(
                Intent.ACTION_SENDTO,
                android.net.Uri.parse(
                        "smsto:" + android.net.Uri.encode(
                                contact.phoneNumber
                        )
                )
        );

        intent.putExtra("sms_body", text);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        if (ContactMessageCommand.METHOD_WHATSAPP.equals(method)) {
            intent.setPackage("com.whatsapp");
        }

        try {
            startActivity(intent);
            speaking = false;
            resetToWakeMode();

        } catch (Exception first) {
            if (ContactMessageCommand.METHOD_WHATSAPP.equals(method)) {
                intent.setPackage("com.whatsapp.w4b");

                try {
                    startActivity(intent);
                    speaking = false;
                    resetToWakeMode();

                } catch (Exception second) {
                    speaking = false;
                    resetToWakeMode();
                }

            } else {
                speaking = false;
                resetToWakeMode();
            }
        }
    }

    private void clearPendingCall() {
        pendingCall = null;
        pendingCallMethod = null;
        pendingCallStartedAt = 0L;
    }

    private boolean handlePendingCallFlow(String message) {
        if (pendingCall == null) return false;

        if (pendingCallStartedAt > 0L
                && System.currentTimeMillis() - pendingCallStartedAt
                > ACTION_CONFIRMATION_TTL_MS) {
            clearPendingCall();

            speakAlmaText(
                    "La confirmación de la llamada venció. Repetí el pedido.",
                    this::resetToWakeMode
            );

            return true;
        }

        String n = normalize(message);

        boolean cancelled =
                n.equals("no")
                || n.equals("cancela")
                || n.equals("cancelalo")
                || n.equals("espera")
                || n.equals("dejalo");

        if (cancelled) {
            clearPendingCall();

            speakAlmaText(
                    "Cancelado. No hice la llamada.",
                    this::resetToWakeMode
            );

            return true;
        }

        if (pendingCallMethod == null) {
            String method =
                    ContactCallCommand.parseMethod(message);

            if (method == null) {
                speakAlmaText(
                        "Decime WhatsApp o línea.",
                        this::resumeConversationListening
                );
                return true;
            }

            pendingCallMethod = method;
            askCallConfirmation();
            return true;
        }

        boolean confirmed =
                n.equals("si")
                || n.equals("si llama")
                || n.equals("si llamalo")
                || n.equals("llama")
                || n.equals("llamalo")
                || n.equals("confirmo")
                || n.equals("confirmado");

        if (!confirmed) {
            speakAlmaText(
                    "No te entendí. Decí sí, llamá, o cancelá.",
                    this::resumeConversationListening
            );
            return true;
        }

        ContactCallCommand.Resolution call = pendingCall;
        String method = pendingCallMethod;

        clearPendingCall();

        if (ContactCallCommand.METHOD_LINE.equals(method)) {
            if (checkSelfPermission(
                    android.Manifest.permission.CALL_PHONE
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                speakAlmaText(
                        "Falta el permiso de llamadas. Abrí ALMA y tocá PERMISOS.",
                        this::resetToWakeMode
                );
                return true;
            }

            speakAlmaText(
                    "Confirmado. Llamando a "
                            + call.displayName
                            + " por línea.",
                    () -> openLineCall(call)
            );

        } else {
            speakAlmaText(
                    "Confirmado. Abro WhatsApp en "
                            + call.displayName
                            + ".",
                    () -> openWhatsAppContact(call)
            );
        }

        return true;
    }

    private boolean handleCallRequest(String message) {
        ContactCallCommand.Draft draft =
                ContactCallCommand.parse(message);

        if (draft == null) return false;

        if (checkSelfPermission(
                android.Manifest.permission.READ_CONTACTS
        ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {

            speakAlmaText(
                    "Necesito permiso de contactos. Abrí ALMA y tocá PERMISOS.",
                    this::resetToWakeMode
            );
            return true;
        }

        ContactCallCommand.Resolution resolution =
                ContactCallCommand.resolve(
                        this,
                        draft.requestedName
                );

        if (resolution.ambiguous) {
            speakAlmaText(
                    "Encontré más de un contacto o número parecido. Decime el nombre completo.",
                    this::resumeConversationListening
            );
            return true;
        }

        if (!resolution.found()) {
            speakAlmaText(
                    "No encontré ese contacto.",
                    this::resumeConversationListening
            );
            return true;
        }

        pendingCall = resolution;
        pendingCallMethod = draft.preferredMethod;
        pendingCallStartedAt = System.currentTimeMillis();

        if (pendingCallMethod == null) {
            speakAlmaText(
                    "Encontré a "
                            + resolution.displayName
                            + ". ¿Querés llamar por WhatsApp o por línea?",
                    this::resumeConversationListening
            );
        } else {
            askCallConfirmation();
        }

        return true;
    }

    private void askCallConfirmation() {
        if (pendingCall == null || pendingCallMethod == null) {
            clearPendingCall();
            resetToWakeMode();
            return;
        }

        String label =
                ContactCallCommand.METHOD_WHATSAPP.equals(
                        pendingCallMethod
                )
                        ? "WhatsApp"
                        : "línea";

        speakAlmaText(
                pendingCall.displayName
                        + " por "
                        + label
                        + ". ¿Confirmás? Decí sí, llamá, o cancelá.",
                this::resumeConversationListening
        );
    }

    private void openLineCall(
            ContactCallCommand.Resolution call
    ) {
        Intent intent = new Intent(
                Intent.ACTION_CALL,
                android.net.Uri.parse(
                        "tel:" + android.net.Uri.encode(
                                call.phoneNumber
                        )
                )
        );

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            startActivity(intent);
            speaking = false;
            stopSelf();
        } catch (Exception e) {
            speaking = false;
            resetToWakeMode();
        }
    }

    private void openWhatsAppContact(
            ContactCallCommand.Resolution call
    ) {
        Intent intent = new Intent(
                Intent.ACTION_SENDTO,
                android.net.Uri.parse(
                        "smsto:" + android.net.Uri.encode(
                                call.phoneNumber
                        )
                )
        );

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.setPackage("com.whatsapp");

        try {
            startActivity(intent);
            speaking = false;
            stopSelf();

        } catch (Exception first) {
            intent.setPackage("com.whatsapp.w4b");

            try {
                startActivity(intent);
                speaking = false;
                stopSelf();

            } catch (Exception second) {
                speaking = false;
                resetToWakeMode();
            }
        }
    }

    private boolean handlePendingCalendarConfirmation(String message) {
        if (pendingCalendarDraft == null) {
            return false;
        }

        String n = normalize(message);

        boolean confirmed =
                n.equals("si")
                || n.equals("si confirma")
                || n.equals("confirmo")
                || n.equals("confirmalo")
                || n.equals("agenda")
                || n.equals("agendalo");

        boolean cancelled =
                n.equals("no")
                || n.equals("cancela")
                || n.equals("cancelalo")
                || n.equals("espera")
                || n.equals("dejalo");

        if (cancelled) {
            pendingCalendarDraft = null;

            speakAlmaText(
                    "Cancelado. No agendé nada.",
                    this::resetToWakeMode
            );

            return true;
        }

        if (!confirmed) {
            speakAlmaText(
                    "No te entendí. Decí sí, confirmá, o cancelá.",
                    this::resumeConversationListening
            );

            return true;
        }

        CalendarCommand.Draft draft = pendingCalendarDraft;
        pendingCalendarDraft = null;

        speakAlmaText(
                "Confirmado. Abro el evento preparado.",
                () -> openCalendarDraft(draft)
        );

        return true;
    }

    private boolean handleCalendarRequest(String message) {
        CalendarCommand.Draft draft =
                CalendarCommand.parse(message);

        if (draft == null) {
            return false;
        }

        pendingCalendarDraft = draft;

        String when = new java.text.SimpleDateFormat(
                "EEEE d 'de' MMMM 'a las' HH:mm",
                new Locale("es", "AR")
        ).format(new java.util.Date(draft.startMillis));

        speakAlmaText(
                "Preparé " + draft.title
                        + ", " + when
                        + ". ¿Confirmás? Decí sí, confirmá, o cancelá.",
                this::resumeConversationListening
        );

        return true;
    }

    private void openCalendarDraft(CalendarCommand.Draft draft) {
        if (draft == null) {
            resetToWakeMode();
            return;
        }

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
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            startActivity(intent);
            speaking = false;
            stopSelf();
        } catch (Exception e) {
            speaking = false;
            resetToWakeMode();
        }
    }

    private boolean handleNavigationCommand(String message) {
        String destination =
                NavigationCommand.parseDestination(message);

        if (destination == null) {
            return false;
        }

        String encoded =
                android.net.Uri.encode(destination);

        Intent maps = new Intent(
                Intent.ACTION_VIEW,
                android.net.Uri.parse(
                        "google.navigation:q=" + encoded
                )
        );

        maps.setPackage(
                "com.google.android.apps.maps"
        );
        maps.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            startActivity(maps);
            speaking = false;
            stopSelf();
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(
                        Intent.ACTION_VIEW,
                        android.net.Uri.parse(
                                "geo:0,0?q=" + encoded
                        )
                );

                fallback.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK
                );

                startActivity(fallback);
                speaking = false;
                stopSelf();

            } catch (Exception ignored) {
                speaking = false;
                resetToWakeMode();
            }
        }

        return true;
    }

    private boolean handleAppLaunchCommand(String message) {
        AppLaunchCommand.Target target = AppLaunchCommand.parse(message);

        if (target == null) {
            return false;
        }

        for (String packageName : target.packages) {
            Intent launch =
                    getPackageManager().getLaunchIntentForPackage(packageName);

            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                updateNotification("Abriendo " + target.label);

                try {
                    startActivity(launch);
                    speaking = false;
                    stopSelf();
                } catch (Exception e) {
                    speaking = false;
                    resetToWakeMode();
                }

                return true;
            }
        }

        updateNotification(target.label + " no está instalado");
        speaking = false;
        resetToWakeMode();
        return true;
    }

    private boolean handleAlarmCommand(String message) {
        AlmaAlarmCommand.Parsed parsed =
                AlmaAlarmCommand.parse(message);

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

        if (!exact) {
            reply += " Android todavía no habilitó alarmas exactas.";
        }

        speakAlmaText(
                reply,
                this::resumeConversationListening
        );

        return true;
    }


    private String tvAction(String message) {
        String n = normalize(message);

        if (!(n.contains("televisor")
                || n.contains("tele")
                || n.contains("tv"))) {
            return null;
        }

        if (n.contains("apaga") || n.contains("apagar")) {
            return "power_off";
        }

        if (n.contains("enciende")
                || n.contains("encender")
                || n.contains("prende")
                || n.contains("prender")) {
            return "power_on";
        }

        if (n.contains("volumen")
                && (n.contains("subi")
                || n.contains("sube")
                || n.contains("aumenta"))) {
            return "volume_up";
        }

        if (n.contains("volumen")
                && (n.contains("baja")
                || n.contains("baje")
                || n.contains("disminui"))) {
            return "volume_down";
        }

        if (n.contains("silencio")
                || n.contains("silencia")
                || n.contains("mute")) {
            return "mute";
        }

        if (n.contains("inicio")
                || n.contains("home")
                || n.contains("pantalla principal")) {
            return "home";
        }

        if (n.contains("atras")
                || n.contains("volver")
                || n.contains("volve")) {
            return "back";
        }

        return null;
    }


    private boolean handleTvCommand(String message) {
        String action = tvAction(message);

        if (action == null) {
            return false;
        }

        speaking = true;
        updateNotification("Controlando el televisor");

        TvDirectBridge.send(
                this,
                action,
                (ok, reply) -> handler.post(() -> {
                    speaking = false;

                    String answer = reply == null || reply.trim().isEmpty()
                            ? (ok ? "Listo." : "No pude controlar el televisor.")
                            : reply.trim();

                    speakAlmaText(
                            answer,
                            this::resumeConversationListening
                    );
                })
        );

        return true;
    }


    private boolean handleVideoCommand(String message) {
        String normalized = normalize(message);

        boolean wantsVideo =
                normalized.contains("video")
                || normalized.contains("youtube")
                || ((normalized.startsWith("pone ")
                        || normalized.startsWith("poneme ")
                        || normalized.startsWith("reproduci ")
                        || normalized.startsWith("reproduce "))
                    && normalized.contains("altavoz"));

        if (!wantsVideo) {
            return false;
        }

        String query = normalized
                .replaceFirst("^(busca|buscame|mostra|mostrame|pone|poneme|reproduci|reproduce)\\s+", "")
                .replaceFirst("^un\\s+", "")
                .replaceFirst("^video\\s+(de|del)?\\s*", "")
                .replaceAll("\\b(en\\s+)?youtube\\b", "")
                .replaceAll("\\b(en\\s+el\\s+|por\\s+el\\s+)?altavoz\\b", "")
                .replaceAll("\\s+", " ")
                .trim();

        if (query.isEmpty()) {
            return false;
        }

        speaking = true;
        updateNotification("Buscando en YouTube: " + query);

        new Thread(() -> {
            String token = tokenStore.load();

            if (token == null || token.trim().isEmpty()) {
                handler.post(() -> {
                    speaking = false;
                    updateNotification("Abrí ALMA para configurar la clave");
                    resetToWakeMode();
                });
                return;
            }

            try {
                org.json.JSONObject result = api.searchYouTube(query, token);
                String videoId = result.getString("video_id");
                String title = result.optString("title", query);

                handler.post(() -> {
                    try {
                        Intent intent = new Intent(
                                Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://www.youtube.com/watch?v=" + videoId)
                        );
                        intent.setPackage("com.google.android.youtube");
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    } catch (Exception e) {
                        Intent fallback = new Intent(
                                Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://www.youtube.com/watch?v=" + videoId)
                        );
                        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(fallback);
                    }

                    speaking = false;
                    resetToWakeMode();
                });

            } catch (Exception e) {
                handler.post(() -> {
                    speaking = false;
                    updateNotification("No pude buscar el video");
                    resetToWakeMode();
                });
            }
        }, "ALMA-YouTube").start();

        return true;
    }


    private void saveVoiceHistory(String line) {
        ChatHistoryStore.append(this, line);
    }


    private boolean alarmVoicePending() {
        return getSharedPreferences("alma_alarm_voice", MODE_PRIVATE)
            .getLong("active_until", 0L) > System.currentTimeMillis();
    }

    private boolean handleAlarmVoiceReply(String message) {
        if (!alarmVoicePending()) return false;

        String command = normalize(removeWakeWord(message))
            .replaceAll("[.!?]+$", "").trim();

        boolean stop = command.matches(
            "gracias|listo|ya esta|apaga la alarma|deten la alarma|para la alarma"
        );

        java.util.regex.Matcher snooze =
            Pattern.compile("^(?:otros?\\s+)?(\\d{1,2}|cinco|diez)\\s+minutos?\\s+mas$")
                .matcher(command);

        if (!stop && !snooze.matches()) return false;

        String reply;
        if (stop) {
            reply = "De nada. Alarma finalizada.";
        } else {
            String value = snooze.group(1);
            int minutes = value.equals("cinco") ? 5
                : value.equals("diez") ? 10 : Integer.parseInt(value);
            if (minutes < 1 || minutes > 30) return false;

            boolean exact = AlmaAlarmScheduler.schedule(
                this, System.currentTimeMillis() + minutes * 60000L, ""
            );
            reply = "Perfecto, te vuelvo a avisar en " + minutes + " minutos.";
            if (!exact) reply += " La hora exacta depende de Android.";
        }

        getSharedPreferences("alma_alarm_voice", MODE_PRIVATE)
            .edit().remove("active_until").apply();

        saveVoiceHistory("Vos: " + message + "\n\nALMA: " + reply);
        speakAlmaText(reply, this::resetToWakeMode);
        return true;
    }

    private void sendToAlma(String message) {

        if (ChatHistoryStore.isRecoveryPending(this)) {
            resetToWakeMode();
            updateNotification(
                "Recuperacion de memoria pendiente");
            return;
        }

        if (message == null || message.trim().isEmpty()) {
            resetToWakeMode();
            return;
        }

        final boolean privateTurn = HistoryPrivacy.isPrivate(message);

        if (!privateTurn) {
            if (handleAlarmVoiceReply(message)) return;

            if (handleMeetingModeCommand(message)) {
                return;
            }

            if (handlePendingContactMessageFlow(message)) {
                return;
            }

            if (handlePendingCallFlow(message)) {
                return;
            }

            if (handlePendingComposeConfirmation(message)) {
                return;
            }

            if (handlePendingCalendarConfirmation(message)) {
                return;
            }

            if (handleComposeRequest(message)) {
                return;
            }

            if (handleCalendarRequest(message)) {
                return;
            }

            if (handleNotificationRequest(message)) {
                return;
            }

            if (handleContactMessageRequest(message)) {
                return;
            }

            if (handleCallRequest(message)) {
                return;
            }

            if (handleAlarmCommand(message)) {
                return;
            }

            String timeReply = AlmaTimeCommand.respondDirect(message);
            if (timeReply != null) {
                saveVoiceHistory("Vos: " + message + "\n\nALMA: " + timeReply);
                speakAlmaText(timeReply, this::resumeConversationListening);
                return;
            }

            if (handleTvCommand(message)) {
                return;
            }

            if (handleNavigationCommand(message)) {
                return;
            }

            if (handleAppLaunchCommand(message)) {
                return;
            }

            if (handleVideoCommand(message)) {
                return;
            }
        }

        speaking = true;
        updateNotification("ALMA está pensando");

        new Thread(() -> {
            String token = tokenStore.load();

            if (token == null || token.trim().isEmpty()) {
                handler.post(() -> {
                    speaking = false;
                    conversationActive = false;
                    updateNotification(
                            "Abrí ALMA para configurar la clave"
                    );

                    handler.postDelayed(
                            this::resetToWakeMode,
                            1200
                    );
                });
                return;
            }

            try {
                String reply = privateTurn
                    ? api.chat(userId, sessionId, message, token)
                    : AlmaReadOnlyCoordinator.reply(
                        getApplicationContext(),
                        api,
                        userId,
                        sessionId,
                        message,
                        token
                );

                if (!privateTurn) saveVoiceHistory("Vos: " + message + "\n\nALMA: " + reply);
                byte[] audio = api.tts(reply, token);

                handler.post(() ->
                        playAudio(
                                audio,
                                this::resumeConversationListening
                        )
                );

            } catch (Exception e) {
                handler.post(() -> {
                    speaking = false;
                    updateNotification(
                            "Error de conexión. ALMA sigue activa"
                    );
                    resumeConversationListening();
                });
            }
        }, "ALMA-Chat").start();
    }

    private void speakAlmaText(
            String text,
            Runnable afterPlayback
    ) {
        speaking = true;

        new Thread(() -> {
            String token = tokenStore.load();

            if (token == null || token.trim().isEmpty()) {
                handler.post(() -> {
                    speaking = false;
                    conversationActive = false;
                    updateNotification(
                            "Abrí ALMA para configurar la clave"
                    );
                    handler.postDelayed(
                            this::resetToWakeMode,
                            1200
                    );
                });
                return;
            }

            try {
                byte[] audio = api.tts(text, token);

                handler.post(() ->
                        playAudio(audio, afterPlayback)
                );

            } catch (Exception e) {
                handler.post(() -> {
                    speaking = false;

                    if (afterPlayback != null) {
                        afterPlayback.run();
                    }
                });
            }
        }, "ALMA-TTS").start();
    }

    // ---- Reproducción de voz ----

    // Las interrupciones por voz quedan desactivadas hasta demostrar que
    // Vosk no se dispara con el audio de la propia ALMA (ver onInterrupt).
    private static final boolean INTERRUPT_ENABLED = false;

    // Diagnóstico visible en el historial del propio celular ("[DIAG] ...").
    // Poner en false cuando el problema esté verificado como resuelto.
    private static final boolean DIAG_TO_HISTORY = false;
    private static final String BUILD_ID = "ALMA-0.8.8-endpoint-correcto";

    private int playCounter = 0;
    private void diag(String line) {
        android.util.Log.i("ALMA_AUDIO_DIAG", line);

        if (!DIAG_TO_HISTORY) return;

        try {
            saveVoiceHistory("[DIAG] " + line);
        } catch (Exception ignored) {
        }
    }

    private static int safePosition(MediaPlayer mp) {
        try {
            return mp.getCurrentPosition();
        } catch (Exception e) {
            return -1;
        }
    }

    private static int safeDuration(MediaPlayer mp) {
        try {
            return mp.getDuration();
        } catch (Exception e) {
            return -1;
        }
    }

    private static String mp3Head(byte[] audio) {
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < Math.min(4, audio.length); i++) {
            sb.append(String.format(Locale.ROOT, "%02x", audio[i] & 0xff));
        }

        return sb.toString();
    }

    private void playAudio(
            byte[] audio,
            Runnable afterPlayback
    ) {
        if (destroyed) {
            diag("PLAY ignorado: servicio destruido");
            return;
        }

        speaking = true;

        if (audio == null || audio.length == 0) {
            diag("PLAY audio vacio (bytes=0)");
            speaking = false;

            if (afterPlayback != null) {
                afterPlayback.run();
            }
            return;
        }

        if (currentPlayer != null) {
            // No iniciar un segundo MediaPlayer ni cambiar el estado de escucha.
            // El solapamiento es un defecto de secuenciación que debe diagnosticarse.
            diag("PLAY SOLAPADO rechazado bytes=" + audio.length);
            return;
        }

        final int pid = ++playCounter;
        final long startedAt = System.currentTimeMillis();
        final File file;

        try {
            file = File.createTempFile(
                    "alma_handsfree_",
                    ".mp3",
                    getCacheDir()
            );

            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(audio);
            }
        } catch (Exception e) {
            diag("PLAY#" + pid + " ERROR escribiendo MP3: " + e);
            speaking = false;

            if (afterPlayback != null) {
                afterPlayback.run();
            }
            return;
        }

        final MediaPlayer player = new MediaPlayer();
        currentPlayer = player;
        currentAudioFile = file;

        player.setOnCompletionListener(mp -> {
            int pos = safePosition(mp);
            int dur = safeDuration(mp);
            diag("PLAY#" + pid + " FIN NORMAL pos=" + pos + "ms dur=" + dur
                    + "ms reproducido="
                    + (dur > 0 ? (pos * 100L / dur) : -1) + "% pared="
                    + (System.currentTimeMillis() - startedAt) + "ms");
            finishPlayback(player, file, pid, afterPlayback);
        });

        player.setOnErrorListener((mp, what, extra) -> {
            diag("PLAY#" + pid + " ERROR what=" + what + " extra=" + extra
                    + " pos=" + safePosition(mp) + "ms dur=" + safeDuration(mp)
                    + "ms pared=" + (System.currentTimeMillis() - startedAt) + "ms");
            finishPlayback(player, file, pid, afterPlayback);
            return true;
        });

        try {
            player.setDataSource(file.getAbsolutePath());
            player.prepare();
            int dur = player.getDuration();
            player.start();
            diag("PLAY#" + pid + " INICIO bytes=" + audio.length
                    + " dur=" + dur + "ms cabecera=" + mp3Head(audio));

            if (INTERRUPT_ENABLED && voskWakeWord != null) {
                voskWakeWord.startInterrupt();
            }

            updateNotification("ALMA está hablando");
        } catch (Exception e) {
            diag("PLAY#" + pid + " EXCEPCION " + e);
            finishPlayback(player, file, pid, afterPlayback);
        }
    }

    /**
     * Cierre único de una reproducción (fin normal, error o excepción).
     * Es idempotente: un callback tardío de un reproductor que ya no es el
     * actual libera lo suyo pero no toca el estado de la reproducción vigente.
     */
    private void finishPlayback(
            MediaPlayer player,
            File file,
            int pid,
            Runnable afterPlayback
    ) {
        try {
            player.setOnCompletionListener(null);
            player.setOnErrorListener(null);
        } catch (Exception ignored) {
        }

        try {
            player.release();
        } catch (Exception ignored) {
        }

        try {
            file.delete();
        } catch (Exception ignored) {
        }

        if (currentPlayer != player) {
            diag("PLAY#" + pid + " callback tardio ignorado");
            return;
        }

        currentPlayer = null;
        currentAudioFile = null;
        speaking = false;

        if (afterPlayback != null) {
            afterPlayback.run();
        }
    }

    private void createNotificationChannel() {
        NotificationManager manager =
                getSystemService(NotificationManager.class);

        if (manager == null) return;

        NotificationChannel channel =
                new NotificationChannel(
                        CHANNEL_ID,
                        "ALMA manos libres",
                        NotificationManager.IMPORTANCE_LOW
                );

        channel.setDescription(
                "ALMA escucha la palabra de activación "
                        + "mientras el modo manos libres está activo."
        );
        channel.setSound(null, null);
        channel.enableVibration(false);

        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(String status) {
        Intent openApp =
                new Intent(this, MainActivity.class);

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        0,
                        openApp,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE
                );

        return new Notification.Builder(
                this,
                CHANNEL_ID
        )
                .setSmallIcon(
                        android.R.drawable.ic_btn_speak_now
                )
                .setContentTitle("ALMA · Manos libres")
                .setContentText(status)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String status) {
        NotificationManager manager =
                getSystemService(NotificationManager.class);

        if (manager != null) {
            manager.notify(
                    NOTIFICATION_ID,
                    buildNotification(status)
            );
        }
    }

    @Override
    public void onWakeDiagnostic(String detail) {
        if (!destroyed) diag("WAKE " + detail);
    }

    @Override
    public void onWakeWord(String recognizedText) {
        if (destroyed || speaking) return;

        long now = System.currentTimeMillis();

        if (now - lastWakeAcceptedAt < WAKE_SECURITY_COOLDOWN_MS) {
            return;
        }

        lastWakeAcceptedAt = now;
        activateConversation(recognizedText);
    }

    @Override
    public void onInterrupt(String recognizedText) {
        MediaPlayer p = currentPlayer;
        diag("INTERRUPT recibido texto='" + recognizedText + "' speaking="
                + speaking + " pos=" + (p == null ? -1 : safePosition(p))
                + " habilitado=" + INTERRUPT_ENABLED);

        if (!INTERRUPT_ENABLED) return;
        if (destroyed || !speaking) return;


        MediaPlayer player = currentPlayer;
        currentPlayer = null;

        if (player != null) {
            try {
                player.setOnCompletionListener(null);
                player.setOnErrorListener(null);
                player.stop();
            } catch (Exception ignored) {
            }

            try {
                player.release();
            } catch (Exception ignored) {
            }
        }

        File file = currentAudioFile;
        currentAudioFile = null;

        if (file != null) {
            try {
                file.delete();
            } catch (Exception ignored) {
            }
        }

        speaking = false;
        conversationActive = true;
        updateNotification("Te escucho");

        if (voskWakeWord != null) {
            voskWakeWord.startConversation(
                    CONVERSATION_IDLE_MS
            );
        }
    }

    @Override
    public void onConversationAudio(byte[] pcm16, String localText) {
        if (destroyed || speaking) return;

        String fastText = localText == null
                ? ""
                : localText.trim();

        if (!fastText.isEmpty()) {
            if (isEndPhrase(fastText) && !alarmVoicePending()) {
                resetToWakeMode();
            } else {
                sendToAlma(fastText);
            }
            return;
        }

        speaking = true;
        updateNotification("Entendiendo tu voz");

        new Thread(() -> {
            String token = tokenStore.load();

            if (token == null || token.trim().isEmpty()) {
                handler.post(() -> {
                    speaking = false;
                    resetToWakeMode();
                });
                return;
            }

            try {
                String transcript = api.transcribe(pcm16, token);

                handler.post(() -> {
                    speaking = false;

                    String text = transcript == null
                            ? ""
                            : transcript.trim();

                    if (text.isEmpty()) {
                        resumeConversationListening();
                        return;
                    }

                    if (isEndPhrase(text) && !alarmVoicePending()) {
                        resetToWakeMode();
                        return;
                    }

                    sendToAlma(text);
                });

            } catch (Exception e) {
                handler.post(() -> {
                    speaking = false;

                    String fallback = localText == null
                            ? ""
                            : localText.trim();

                    if (!fallback.isEmpty()) {
                        if (isEndPhrase(fallback) && !alarmVoicePending()) {
                            resetToWakeMode();
                        } else {
                            sendToAlma(fallback);
                        }
                    } else {
                        updateNotification("Seguimos escuchando");
                        resumeConversationListening();
                    }
                });
            }
        }, "ALMA-Transcribe").start();
    }

    @Override
    public void onConversationTimeout() {
        if (destroyed) return;
                if (speaking) return;

        resetToWakeMode();
    }

    @Override
    public void onError(Exception error) {
        diag("VOSK onError speaking=" + speaking + " " + error);
        if (destroyed) return;

        if (speaking) {
            updateNotification("ALMA está hablando");
            return;
        }

        updateNotification(
                "Reiniciando reconocimiento"
        );

        if (voskWakeWord != null) {
            voskWakeWord.stopListening();
        }

        handler.postDelayed(
                this::resetToWakeMode,
                800
        );
    }

    @Override
    public void onDestroy() {
        diag("SERVICE onDestroy speaking=" + speaking
                + " player=" + (currentPlayer != null));
        destroyed = true;
        handler.removeCallbacksAndMessages(null);

        if (voskWakeWord != null) {
            voskWakeWord.destroy();
            voskWakeWord = null;
        }

        if (currentPlayer != null) {
            try {
                currentPlayer.release();
            } catch (Exception ignored) {
            }
            currentPlayer = null;
        }

        if (currentAudioFile != null) {
            try {
                if (!currentAudioFile.delete())
                    diag("SERVICE MP3 temporal no eliminado");
            } catch (Exception e) {
                diag("SERVICE error limpiando MP3: " + e);
            }
            currentAudioFile = null;
        }

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
