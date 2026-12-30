package com.ai.app.my;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.util.Base64;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public class GeminiLiveManager {

    private static final String LIVE_MODEL_PRIMARY = "models/gemini-4-live";
    private static final String LIVE_MODEL_FALLBACK = "models/gemini-2.5-flash-native-audio-preview-12-2025";
    private static final String LIVE_MODEL_THIRD = "models/gemini-3.8-live";

    // Auto-reconnect & confirmation safety timings
    private static final int MAX_RECONNECT_ATTEMPTS = 4;
    private static final long RECONNECT_HEALTHY_RESET_MS = 15000L;
    private static final long CONFIRM_EXPIRY_MS = 45000L;
    private static final long DUPLICATE_ACTION_GUARD_MS = 6000L;
    private static final long VOICE_CONTROL_DEBOUNCE_MS = 380L;
    private static final int MAX_CONTEXT_TURNS = 12;
    private static final int MAX_CONTEXT_CHARS = 2400;

    public interface LiveCallback {
        String getApiKey();
        String getSystemPromptForLive();
        String getVoiceName();
        boolean isWebSearchEnabled();
        boolean isSpeakerOn();
        boolean isOwnerAuthorized();
        boolean isCurrentUserSayem();
        String getCurrentUserFirstName();
        boolean isChatActive();
        boolean isActivityInForeground();
        boolean hasOverlayPermission();
        void setFlashlightEnabled(boolean on);
        boolean isFlashlightOn();
        void launchInstalledAppByName(String appName);
        void openPhoneSettingsScreen(String section);
        String getCurrentDeviceClockSummary();
        void saveReportToSayemInbox(String message, String category);
        void onLiveStateChanged(boolean liveActive, String orbState, String tvStateText);
        void onLiveHeroCaption(String sub, String subColorHex, String mainText, float sizeSp);
        void onLiveFloatingCaption(String caption);
        void onLiveOrbAudioLevel(boolean isMic, float level);
        void onLiveSaveTurn(String role, String text);
        void onLivePendingCallCheck();
        void onLiveStoppedCleanupUi();
        void onLiveToast(String msg, boolean longToast);
        void onStopTextAndTtsBeforeLive();
        void onLiveCloseAppRequested();
        void onLiveSpeakerRoleChanged(String roleSummary);
    }

    private static class PendingAction {
        final String actionType;   // "call", "sms", "whatsapp_send", "save_contact"
        final String target;
        final String label;
        final String message;
        final boolean loudSpeaker;
        final boolean saveContactFirst;
        final long createdAtMs;

        PendingAction(String actionType, String target, String label, String message,
                      boolean loudSpeaker, boolean saveContactFirst, long createdAtMs) {
            this.actionType = actionType;
            this.target = target;
            this.label = label;
            this.message = message;
            this.loudSpeaker = loudSpeaker;
            this.saveContactFirst = saveContactFirst;
            this.createdAtMs = createdAtMs;
        }
    }

    private final Context context;
    private final Handler mainHandler;
    private final LiveCallback callback;
    private final ExecutorService toolExecutor = Executors.newCachedThreadPool();

    private OkHttpClient wsClient;
    private volatile WebSocket liveWebSocket;
    private final Object audioLock = new Object();
    private AudioRecord audioRecord;
    private AudioTrack audioTrack;
    private AcousticEchoCanceler echoCanceler;
    private NoiseSuppressor noiseSuppressor;
    private AutomaticGainControl autoGainControl;
    private AudioFocusRequest focusRequest;
    private volatile boolean isConversationPaused = false;
    private volatile boolean audioFocusHeld = false;
    private Thread micStreamThread;
    private PowerManager.WakeLock liveWakeLock;

    private volatile boolean isLiveActive = false;
    private volatile boolean userRequestedStop = false;
    private volatile boolean liveSetupCompleted = false;
    private volatile boolean isReconnecting = false;
    private volatile boolean hasEverConnected = false;
    private volatile int liveModelAttemptIdx = 0;
    private volatile int reconnectAttemptCount = 0;
    private volatile long lastSetupCompleteMs = 0L;
    private volatile String currentLiveModel = LIVE_MODEL_PRIMARY;
    private volatile long mediaQuietGuardUntilMs = 0L;
    private volatile long lastOrbLevelPostMs = 0L;
    private volatile long aiPlaybackUntilMs = 0L;
    private volatile long lastUserSpeechChunkMs = 0L;
    private volatile long lastTurnCompleteMs = 0L;
    private volatile long lastActionTimestampMs = 0L;
    private volatile String lastActionSignature = "";
    private volatile String lastAppliedLang = "";
    private volatile String lastAppliedPersona = "";
    // Controlled dynamically by Admin App (com.admin.Liya) per user profile
    private volatile boolean adminPhoneControlAllowed = true;

    // Dynamic ambient noise floor for smoother background music / fan handling
    private volatile float ambientNoiseFloor = 0.015f;

    // Transcript buffers & rolling context memory for seamless auto-reconnect
    private final StringBuilder liveUserBuf = new StringBuilder();
    private final StringBuilder liveAiBuf = new StringBuilder();
    private final List<String> recentTurnsHistory = new ArrayList<String>();
    private boolean userTurnSaved = false;
    private boolean lastWasAiTurn = false;

    // Debounced voice control (prevents false pause/close mid-sentence)
    private Runnable pendingVoiceControlRunnable = null;

    // Real user confirmation guard for sensitive actions (Call / SMS / WhatsApp Auto-Send)
    private final Object confirmLock = new Object();
    private PendingAction pendingAction = null;
    private volatile long lastUserAffirmationMs = 0L;
    private volatile String lastUserAffirmationText = "";
    private volatile long lastUserDenialMs = 0L;

    // Auto-reconnect runnable
    private Runnable pendingReconnectRunnable = null;

    // Mid-session preference listener (Language & Personality live sync)
    private SharedPreferences prefs;
    private boolean prefListenerRegistered = false;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                    if (!isLiveActive || !liveSetupCompleted) return;
                    if (LiyaDialogsHelper.KEY_LANG_STYLE.equals(key)
                            || LiyaDialogsHelper.KEY_AI_PERSONALITY.equals(key)) {
                        notifyPreferencesChanged();
                    }
                }
            };

    public GeminiLiveManager(Context context, Handler mainHandler, LiveCallback callback) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.mainHandler = mainHandler;
        this.callback = callback;
        this.wsClient = buildWsClient();
        if (this.context != null) {
            try {
                this.prefs = this.context.getSharedPreferences(LiyaDialogsHelper.PREFS_NAME, Context.MODE_PRIVATE);
            } catch (Exception ignored) {}
        }
    }

    private OkHttpClient buildWsClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(18, TimeUnit.SECONDS)
                .build();
    }

    public boolean isLiveActive() {
        return isLiveActive;
    }

    public boolean isPaused() {
        return isConversationPaused;
    }

    public void setAdminPhoneControlAllowed(boolean allowed) {
        this.adminPhoneControlAllowed = allowed;
    }

    private boolean isPhoneControlTool(String name) {
        return "control_flashlight".equals(name)
                || "open_device_app".equals(name)
                || "open_device_settings".equals(name)
                || "lookup_contacts".equals(name)
                || "save_contact".equals(name)
                || "get_call_logs".equals(name)
                || "call_phone_number".equals(name)
                || "whatsapp_action".equals(name)
                || "phone_settings_control".equals(name)
                || "read_notifications".equals(name)
                || "reply_notification".equals(name)
                || "control_screen".equals(name)
                || "sms_control".equals(name)
                || "set_alarm_timer".equals(name)
                || "set_brightness".equals(name)
                || "control_media".equals(name)
                || "play_youtube_music".equals(name)
                || "start_navigation".equals(name)
                || "screen_vision".equals(name)
                || "ui_memory".equals(name)
                || "code_files".equals(name)
                || "task_manager".equals(name);
    }

    public String getCurrentAiCaptionOrDefault() {
        synchronized (liveAiBuf) {
            if (liveAiBuf.length() > 0) {
                return stripIncompleteTags(liveAiBuf.toString().trim());
            }
        }
        if (callback == null) return "Listening...";
        return callback.isCurrentUserSayem()
                ? "Listening, Boss..."
                : "Listening, " + callback.getCurrentUserFirstName() + "...";
    }

    /**
     * Dynamically updates Language / Personality instructions inside an active Live session
     * without forcing the user to restart the conversation.
     */
    public void notifyPreferencesChanged() {
        if (!isLiveActive || !liveSetupCompleted || context == null || prefs == null) return;
        String curLang = prefs.getString(LiyaDialogsHelper.KEY_LANG_STYLE, "bangla");
        String curPersona = prefs.getString(LiyaDialogsHelper.KEY_AI_PERSONALITY, "friendly");
        if (curLang.equals(lastAppliedLang) && curPersona.equals(lastAppliedPersona)) return;
        lastAppliedLang = curLang;
        lastAppliedPersona = curPersona;

        String instruction = "";
        try {
            instruction = LiyaDialogsHelper.buildPreferencesPromptInstruction(context);
        } catch (Throwable ignored) {}
        if (instruction == null || instruction.trim().isEmpty()) return;

        sendSilentContextNote(
                "[LIVE PREFERENCE UPDATE — APPLY IMMEDIATELY]\n"
                        + instruction
                        + "\nAcknowledge silently and follow this language & personality style from your very next reply."
        );
    }

    public void updateSpeakerOutput(boolean speakerOn) {
        if (context == null) return;
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                // Keep MODE_IN_COMMUNICATION active so hardware Echo Cancellation stays enabled
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                am.setSpeakerphoneOn(speakerOn);
            }
        } catch (Exception ignored) {}
    }

    public void startSession() {
        if (context == null || callback == null) return;

        if (!LiyaPhoneToolsHelper.isInternetAvailable(context)) {
            callback.onLiveToast("No internet connection. Please connect to Wi-Fi or Mobile Data and try again.", true);
            return;
        }

        // Pre-flight API key check (prevents looping dead models on invalid/empty key)
        String key = callback.getApiKey() != null ? callback.getApiKey().replaceAll("\\s+", "") : "";
        if (key.isEmpty()) {
            callback.onLiveToast("API Key missing! Add a valid key in Settings -> My Gemini API Key.", true);
            return;
        }

        callback.onStopTextAndTtsBeforeLive();
        if (!initAudioPipeline()) {
            callback.onLiveToast("Unable to start microphone or audio. Check if another app is using the mic.", true);
            return;
        }

        userRequestedStop = false;
        isLiveActive = true;
        liveSetupCompleted = false;
        isReconnecting = false;
        hasEverConnected = false;
        isConversationPaused = false;
        liveModelAttemptIdx = 0;
        reconnectAttemptCount = 0;
        currentLiveModel = LIVE_MODEL_PRIMARY;
        ambientNoiseFloor = 0.015f;
        aiPlaybackUntilMs = 0L;
        lastUserSpeechChunkMs = 0L;
        lastTurnCompleteMs = 0L;
        lastUserAffirmationMs = 0L;
        lastUserDenialMs = 0L;
        lastActionSignature = "";
        lastActionTimestampMs = 0L;
        clearPendingAction();
        cancelPendingReconnect();
        cancelPendingVoiceControl();

        synchronized (liveUserBuf) { liveUserBuf.setLength(0); }
        synchronized (liveAiBuf) { liveAiBuf.setLength(0); }
        synchronized (recentTurnsHistory) { recentTurnsHistory.clear(); }
        userTurnSaved = false;
        lastWasAiTurn = false;

        if (prefs != null) {
            lastAppliedLang = prefs.getString(LiyaDialogsHelper.KEY_LANG_STYLE, "bangla");
            lastAppliedPersona = prefs.getString(LiyaDialogsHelper.KEY_AI_PERSONALITY, "friendly");
            registerPrefListener();
        }

        acquireLiveWakeLock();
        // Stream live MediaProjection screen frames directly into Gemini Live WebSocket when active
        LiyaScreenVisionService.setFrameListener(new LiyaScreenVisionService.FrameListener() {
            @Override
            public void onVisionFrame(String base64Jpeg, int width, int height, String source) {
                if (!isLiveActive || !liveSetupCompleted || isConversationPaused) return;
                if ("media_projection".equals(source)) {
                    sendVisionFrameBase64(base64Jpeg, "");
                }
            }
        });
        callback.onLiveStateChanged(true, "thinking", "LIYA BABY • LIVE");
        if (!callback.isChatActive()) {
            callback.onLiveHeroCaption("Liya Baby Live", "#00D9F5", "Connecting...", 20f);
        }

        connectLiveWebSocket(currentLiveModel, false);
    }

    public void stopSession() {
        userRequestedStop = true;
        boolean wasLive = isLiveActive;
        isLiveActive = false;
        liveSetupCompleted = false;
        isReconnecting = false;
        isConversationPaused = false;
        cancelPendingReconnect();
        cancelPendingVoiceControl();
        clearPendingAction();
        unregisterPrefListener();
        LiyaScreenVisionService.setFrameListener(null);
        releaseDuckFocus();

        if (wasLive) {
            flushLiveUserTurn();
            flushLiveAiTurn(false);
        }
        releaseWakeLock();
        stopMicThread();

        WebSocket wsToClose = liveWebSocket;
        liveWebSocket = null;
        if (wsToClose != null) {
            try { wsToClose.close(1000, "User stopped"); } catch (Exception ignored) {}
        }
        releaseAudioPipeline();
        if (callback != null) {
            callback.onLiveStateChanged(false, "idle", null);
            callback.onLiveStoppedCleanupUi();
        }
    }

    public void releaseWakeLock() {
        try {
            if (liveWakeLock != null && liveWakeLock.isHeld()) liveWakeLock.release();
        } catch (Exception ignored) {}
    }

    public void shutdown() {
        if (isLiveActive) stopSession();
        unregisterPrefListener();
        cancelPendingReconnect();
        cancelPendingVoiceControl();
        toolExecutor.shutdownNow();
        if (wsClient != null) {
            try { wsClient.dispatcher().executorService().shutdown(); } catch (Exception ignored) {}
        }
        releaseWakeLock();
    }

    private void registerPrefListener() {
        if (prefs != null && !prefListenerRegistered) {
            try {
                prefs.registerOnSharedPreferenceChangeListener(prefListener);
                prefListenerRegistered = true;
            } catch (Exception ignored) {}
        }
    }

    private void unregisterPrefListener() {
        if (prefs != null && prefListenerRegistered) {
            try {
                prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
            } catch (Exception ignored) {}
            prefListenerRegistered = false;
        }
    }

    private void acquireLiveWakeLock() {
        if (context == null) return;
        try {
            if (liveWakeLock == null) {
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                if (pm != null) liveWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LIYA_BABY:LiveLock");
            }
            if (liveWakeLock != null && !liveWakeLock.isHeld()) {
                liveWakeLock.acquire(60 * 60 * 1000L);
            }
        } catch (Exception ignored) {}
    }

    private void stopMicThread() {
        if (micStreamThread != null) {
            micStreamThread.interrupt();
            micStreamThread = null;
        }
    }

    private void releaseAudioPipeline() {
        synchronized (audioLock) {
            if (echoCanceler != null) { try { echoCanceler.release(); } catch (Exception ignored) {} echoCanceler = null; }
            if (noiseSuppressor != null) { try { noiseSuppressor.release(); } catch (Exception ignored) {} noiseSuppressor = null; }
            if (autoGainControl != null) { try { autoGainControl.release(); } catch (Exception ignored) {} autoGainControl = null; }
            if (audioRecord != null) { try { audioRecord.stop(); audioRecord.release(); } catch (Exception ignored) {} audioRecord = null; }
            if (audioTrack != null) { try { audioTrack.stop(); audioTrack.release(); } catch (Exception ignored) {} audioTrack = null; }
        }
    }

    private void cancelPendingReconnect() {
        if (pendingReconnectRunnable != null && mainHandler != null) {
            mainHandler.removeCallbacks(pendingReconnectRunnable);
            pendingReconnectRunnable = null;
        }
    }

    private void cancelPendingVoiceControl() {
        if (pendingVoiceControlRunnable != null && mainHandler != null) {
            mainHandler.removeCallbacks(pendingVoiceControlRunnable);
            pendingVoiceControlRunnable = null;
        }
    }

    private void clearPendingAction() {
        synchronized (confirmLock) {
            pendingAction = null;
        }
    }

    private boolean isFatalAuthOrQuotaError(String text) {
        if (text == null) return false;
        String low = text.toLowerCase(Locale.ROOT);
        return low.contains("api_key_invalid")
                || low.contains("api key not valid")
                || low.contains("invalid api key")
                || low.contains("permission_denied")
                || low.contains("unauthenticated")
                || low.contains("resource_exhausted")
                || low.contains("quota exceeded")
                || low.contains("403")
                || low.contains("401");
    }

    private boolean isModelNotFoundError(String text) {
        if (text == null) return false;
        String low = text.toLowerCase(Locale.ROOT);
        return low.contains("not found")
                || low.contains("is not supported")
                || low.contains("unknown model")
                || low.contains("invalid model");
    }

    private boolean tryNextLiveFallbackModel() {
        if (!isLiveActive || userRequestedStop || liveSetupCompleted) return false;
        liveModelAttemptIdx++;
        if (liveModelAttemptIdx == 1) {
            currentLiveModel = LIVE_MODEL_FALLBACK;
            connectLiveWebSocket(currentLiveModel, hasEverConnected);
            return true;
        } else if (liveModelAttemptIdx == 2) {
            currentLiveModel = LIVE_MODEL_THIRD;
            connectLiveWebSocket(currentLiveModel, hasEverConnected);
            return true;
        }
        return false;
    }

    /**
     * Seamlessly reconnects mid-conversation after weak network drops, timeouts, or server GoAway
     * while preserving AudioRecord/AudioTrack and injecting recent turns so Liya remembers context.
     */
    private boolean scheduleAutoReconnect(String reasonText) {
        if (!isLiveActive || userRequestedStop) return false;
        if (isFatalAuthOrQuotaError(reasonText)) return false;

        // If connection had stayed healthy for 15s+, reset retry counter
        if (lastSetupCompleteMs > 0L && (System.currentTimeMillis() - lastSetupCompleteMs) > RECONNECT_HEALTHY_RESET_MS) {
            reconnectAttemptCount = 0;
        }
        if (reconnectAttemptCount >= MAX_RECONNECT_ATTEMPTS) return false;

        reconnectAttemptCount++;
        isReconnecting = true;
        liveSetupCompleted = false;

        // Flush any partial speech safely before reconnecting
        flushLiveUserTurn();
        flushLiveAiTurn(false);
        synchronized (liveUserBuf) { liveUserBuf.setLength(0); }
        userTurnSaved = false;

        final long delayMs;
        if (reconnectAttemptCount == 1) delayMs = 1200L;
        else if (reconnectAttemptCount == 2) delayMs = 2500L;
        else if (reconnectAttemptCount == 3) delayMs = 4500L;
        else delayMs = 7000L;

        // Rotate fallback model on 3rd+ reconnect if current model keeps dropping
        if (reconnectAttemptCount >= 3) {
            if (LIVE_MODEL_PRIMARY.equals(currentLiveModel)) {
                currentLiveModel = LIVE_MODEL_FALLBACK;
            } else if (LIVE_MODEL_FALLBACK.equals(currentLiveModel)) {
                currentLiveModel = LIVE_MODEL_THIRD;
            } else {
                currentLiveModel = LIVE_MODEL_PRIMARY;
            }
        }

        if (callback != null) {
            callback.onLiveStateChanged(true, "thinking", "LIYA • RECONNECTING");
            if (!callback.isChatActive()) {
                callback.onLiveHeroCaption("Reconnecting (" + reconnectAttemptCount + "/" + MAX_RECONNECT_ATTEMPTS + ")",
                        "#FBBF24", "নেটওয়ার্ক ফিরে আসছে, আবার সংযুক্ত হচ্ছি...", 17f);
            }
        }

        cancelPendingReconnect();
        pendingReconnectRunnable = new Runnable() {
            @Override
            public void run() {
                pendingReconnectRunnable = null;
                if (!isLiveActive || userRequestedStop) return;
                connectLiveWebSocket(currentLiveModel, true);
            }
        };
        mainHandler.postDelayed(pendingReconnectRunnable, delayMs);
        return true;
    }

    private void connectLiveWebSocket(final String modelToUse, final boolean isReconnectAttempt) {
        if (callback == null || !isLiveActive || userRequestedStop) return;
        if (wsClient == null) {
            wsClient = buildWsClient();
        }
        WebSocket oldWs = liveWebSocket;
        liveWebSocket = null;
        if (oldWs != null) {
            try { oldWs.close(1000, "Switching connection"); } catch (Exception ignored) {}
        }

        String apiKey = callback.getApiKey() != null ? callback.getApiKey().replaceAll("\\s+", "") : "";
        String encodedKey;
        try {
            encodedKey = URLEncoder.encode(apiKey, "UTF-8");
        } catch (Exception e) {
            encodedKey = apiKey;
        }

        String wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
                + encodedKey;
        Request request = new Request.Builder()
                .url(wsUrl)
                .addHeader("x-goog-api-key", apiKey)
                .build();

        WebSocket newWs = wsClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(@NonNull final WebSocket webSocket, @NonNull Response response) {
                if (webSocket != liveWebSocket || !isLiveActive || userRequestedStop) return;
                try {
                    JSONObject setup = new JSONObject();
                    setup.put("model", modelToUse);

                    JSONObject genCfg = new JSONObject();
                    genCfg.put("responseModalities", new JSONArray().put("AUDIO"));
                    genCfg.put("speechConfig", new JSONObject().put("voiceConfig",
                            new JSONObject().put("prebuiltVoiceConfig",
                                    new JSONObject().put("voiceName", callback.getVoiceName()))));
                    if (modelToUse.contains("2.5")) {
                        genCfg.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
                    }
                    setup.put("generationConfig", genCfg);

                    // Balanced Bengali-friendly VAD: avoids cutting off natural pauses/breathing
                    // and avoids false self-interruptions from fan noise or coughs.
                    JSONObject aad = new JSONObject();
                    aad.put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW");
                    aad.put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW");
                    aad.put("prefixPaddingMs", 280);
                    aad.put("silenceDurationMs", 1200);
                    setup.put("realtimeInputConfig", new JSONObject().put("automaticActivityDetection", aad));

                    String sysPrompt = callback.getSystemPromptForLive();
                    if (sysPrompt == null) sysPrompt = "";
                    // Extra runtime voice, safety, screen-first phone control & unrestricted full-reply rules for Live Voice mode
                    sysPrompt += "\n\nNATURAL BANGLADESHI BENGALI VOICE DELIVERY (HIGHEST PRIORITY):\n"
                            + "- Speak in natural, everyday Bangladeshi Bengali (not stiff textbook/formal Bangla).\n"
                            + "- Use a soft, sweet, gentle, feminine voice with genuine warmth and effortless charm.\n"
                            + "- Sound like a real, caring human having a relaxed friendly conversation — with natural rhythm, soft pauses, gentle breaths, and authentic emotional expression.\n"
                            + "- Avoid robotic, flat, overly formal, exaggerated, or overly dramatic speech.\n"
                            + "\nLIVE VOICE TASK, PHONE CONTROL & FULL-REPLY RULES (STRICTLY ENFORCE):\n"
                            + "- COMPLETE EVERY REQUEST: If asked for today's news, weather, facts, or anything online, use Google Search immediately and give real up-to-date answers — never give up or guess.\n"
                            + "- SCREEN-FIRST & VISUAL PHONE CONTROL: Whenever controlling the phone, combine control_screen(action='read_screen') with screen_vision(action='capture_now') whenever you need to see icons, layouts, custom editors (MT Manager, Sketchware Pro canvas/blocks), or compile logs. Verify after every step until the task is genuinely complete. Never tap blindly.\n"
                            + "- PERSISTENT UI MEMORY: Use ui_memory(action='get_app_memory') to recall learned buttons/transitions for any app, and ui_memory(action='save_note') to memorize tricky icons or settings permanently.\n"
                            + "- MT MANAGER & SKETCHWARE PRO CODING: When asked to create, clone/duplicate, edit, or debug an app in Sketchware Pro or MT Manager: (1) call task_manager(action='start_task', quiet_mode=true, ...) with a clear step checklist, (2) use code_files(list_sketchware_projects / read_file / write_file / patch_file / copy_path) for exact zero-typo file editing on storage, (3) use screen_vision(capture_now / start_live_share) + control_screen to create projects, inspect UI design, press Run/Compile, read error logs, and fix errors until it builds cleanly.\n"
                            + "- SILENT AUTONOMOUS WORKER MODE: While executing long multi-step or coding tasks (even if a task takes hours), DO NOT chatter or narrate every single click! Speak ONLY brief essential updates (at start, if blocked/needing permission/confirmation, or when finished). Update task_manager checkpoints after each step so progress survives reconnects.\n"
                            + "- SHORT WORDS DURING PHONE CONTROL: While executing phone actions, keep spoken updates ultra-brief (e.g., 'Checking...', 'Working...', 'Done!') — never ramble during actions.\n"
                            + "- ACCURATE MOBILE DATA / WI-FI CHECK: Always call phone_settings_control(mode='get_status') and read mobile_data, mobile_data_detail, wifi, active_network, and has_internet accurately before answering.\n"
                            + "- LOCATION / NAVIGATION: When the user says they want to go somewhere or start directions from current location (e.g. 'I am going to Dhaka, start navigation'), call start_navigation(destination=...) right away.\n"
                            + "- Give FULL, NATURAL, COMPLETE answers when explaining, teaching, storytelling, or answering questions. NEVER stop early unless the user asks for a short reply (or you are in Silent Autonomous Worker Mode).\n"
                            + "- If the user asks you to COUNT (e.g., 1 to 100, 1 to 1000), say EVERY SINGLE NUMBER clearly in order from start to finish without skipping unless told to stop.\n"
                            + "- NEVER claim a phone call, SMS, or WhatsApp auto-send succeeded unless the tool returned status='sent' or 'calling'.\n"
                            + "- If lookup_contacts or call/SMS returns 'ambiguous_contacts', read the options aloud and ask which exact person the user means.\n"
                            + "- For sensitive/important actions (phone calls, SMS send, WhatsApp auto-send, deleting important user data, payments, factory reset, uninstalling), ALWAYS wait for the user's explicit verbal confirmation first.\n"
                            + "- If a tool returns 'PAUSED_BLOCKED', stay silent and do not perform any phone action.\n"
                            + "- If a tool returns 'ADMIN_DISABLED_PHONE_CONTROL', politely tell the user that Admin has disabled phone control (including music playback) for their account.\n";

                    setup.put("systemInstruction", new JSONObject().put("parts",
                            new JSONArray().put(new JSONObject().put("text", sysPrompt))));
                    setup.put("inputAudioTranscription", new JSONObject());
                    setup.put("outputAudioTranscription", new JSONObject());

                    JSONArray toolsArr = new JSONArray();
                    toolsArr.put(new JSONObject().put("functionDeclarations", buildLiveFunctionDeclarations()));
                    if (callback.isWebSearchEnabled()) {
                        toolsArr.put(new JSONObject().put("googleSearch", new JSONObject()));
                    }
                    setup.put("tools", toolsArr);

                    webSocket.send(new JSONObject().put("setup", setup).toString());
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (webSocket != liveWebSocket || !isLiveActive || userRequestedStop) return;
                            if (isReconnectAttempt && scheduleAutoReconnect(e.getMessage())) return;
                            if (callback != null) callback.onLiveToast("Live Setup Error: " + e.getMessage(), true);
                            stopSession();
                        }
                    });
                }
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket, @NonNull String text) {
                if (webSocket == liveWebSocket && isLiveActive && !userRequestedStop) handleLiveServerMessage(text);
            }

            @Override
            public void onMessage(@NonNull WebSocket webSocket, @NonNull ByteString bytes) {
                if (webSocket == liveWebSocket && isLiveActive && !userRequestedStop) handleLiveServerMessage(bytes.utf8());
            }

            @Override
            public void onFailure(@NonNull final WebSocket webSocket, @NonNull final Throwable t, final Response response) {
                final String detail = (t != null && t.getMessage() != null ? t.getMessage() : "")
                        + (response != null ? " HTTP " + response.code() + " " + response.message() : "");
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (webSocket != liveWebSocket || !isLiveActive || userRequestedStop) return;
                        if (isFatalAuthOrQuotaError(detail)) {
                            showFriendlyLiveError(detail);
                            stopSession();
                            return;
                        }
                        if (!liveSetupCompleted && !isReconnectAttempt && tryNextLiveFallbackModel()) return;
                        if (hasEverConnected && scheduleAutoReconnect(detail)) return;
                        if (tryNextLiveFallbackModel()) return;
                        showFriendlyLiveError(detail);
                        stopSession();
                    }
                });
            }

            @Override
            public void onClosed(@NonNull final WebSocket webSocket, final int code, @NonNull final String reason) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (webSocket != liveWebSocket || !isLiveActive || userRequestedStop) return;
                        if (code == 1000 && "User stopped".equals(reason)) return;
                        if (isFatalAuthOrQuotaError(reason)) {
                            showFriendlyLiveError(reason);
                            stopSession();
                            return;
                        }
                        if (!liveSetupCompleted && isModelNotFoundError(reason) && tryNextLiveFallbackModel()) return;
                        if (hasEverConnected && scheduleAutoReconnect("Closed " + code + ": " + reason)) return;
                        if (tryNextLiveFallbackModel()) return;
                        showFriendlyLiveError("Live Closed (" + code + ")" + (reason.isEmpty() ? "" : ": " + reason));
                        stopSession();
                    }
                });
            }
        });
        liveWebSocket = newWs;
    }

    private void showFriendlyLiveError(String raw) {
        if (callback == null) return;
        String low = raw != null ? raw.toLowerCase(Locale.ROOT) : "";
        if (low.contains("api_key_invalid") || low.contains("api key not valid") || low.contains("invalid api key")) {
            callback.onLiveToast("Invalid API Key! Copy a valid key from Google AI Studio into Settings -> My Gemini API Key, or use the Default Key.", true);
        } else if (low.contains("resource_exhausted") || low.contains("quota")) {
            callback.onLiveToast("API quota reached! Try again shortly or switch to your own API Key in Settings.", true);
        } else if (low.contains("unable to resolve host") || low.contains("timeout") || low.contains("network")) {
            callback.onLiveToast("Weak or disconnected internet. Check your connection and try again.", true);
        } else {
            callback.onLiveToast("Live Error: " + (raw != null && !raw.trim().isEmpty() ? raw.trim() : "Connection lost"), true);
        }
    }

    private boolean initAudioPipeline() {
        synchronized (audioLock) {
            try {
                boolean speaker = callback.isSpeakerOn();
                AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    // Use MODE_IN_COMMUNICATION so hardware Acoustic Echo Cancellation stays active
                    // even when speakerphone is ON (crucial when YouTube/music plays in background).
                    am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    am.setSpeakerphoneOn(speaker);
                }
                int minIn = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minIn <= 0) minIn = 3200;
                audioRecord = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minIn, 3200));
                if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                    audioRecord.release();
                    audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minIn, 3200));
                }
                if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                    audioRecord.release();
                    audioRecord = null;
                    return false;
                }

                int recSessionId = audioRecord.getAudioSessionId();
                if (recSessionId != 0) {
                    if (AcousticEchoCanceler.isAvailable()) {
                        try {
                            echoCanceler = AcousticEchoCanceler.create(recSessionId);
                            if (echoCanceler != null) echoCanceler.setEnabled(true);
                        } catch (Exception ignored) {}
                    }
                    if (NoiseSuppressor.isAvailable()) {
                        try {
                            noiseSuppressor = NoiseSuppressor.create(recSessionId);
                            if (noiseSuppressor != null) noiseSuppressor.setEnabled(true);
                        } catch (Exception ignored) {}
                    }
                    if (AutomaticGainControl.isAvailable()) {
                        try {
                            autoGainControl = AutomaticGainControl.create(recSessionId);
                            if (autoGainControl != null) autoGainControl.setEnabled(true);
                        } catch (Exception ignored) {}
                    }
                }

                int minOut = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minOut <= 0) minOut = 4800;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(speaker ? AudioAttributes.USAGE_MEDIA : AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build();
                    AudioFormat fmt = new AudioFormat.Builder()
                            .setSampleRate(24000)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build();
                    audioTrack = new AudioTrack(attrs, fmt, Math.max(minOut, 4800),
                            AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE);
                } else {
                    audioTrack = new AudioTrack(AudioManager.STREAM_MUSIC, 24000,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minOut, 4800), AudioTrack.MODE_STREAM);
                }
                audioTrack.play();
                return true;
            } catch (Exception e) {
                if (audioRecord != null) { try { audioRecord.release(); } catch (Exception ignored) {} audioRecord = null; }
                if (audioTrack != null) { try { audioTrack.release(); } catch (Exception ignored) {} audioTrack = null; }
                return false;
            }
        }
    }

    private float computePcm16Amplitude(byte[] pcm, int len) {
        if (pcm == null || len < 2) return 0f;
        long sumSq = 0L;
        int samples = len / 2;
        for (int i = 0; i < len - 1; i += 2) {
            short sample = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            sumSq += (long) sample * (long) sample;
        }
        float norm = (float) Math.min(1.0, Math.sqrt((double) sumSq / Math.max(1, samples)) / 9000.0);
        return norm < 0.02f ? 0f : norm;
    }

    private void postOrbAudioLevel(final boolean isMic, final float level) {
        long now = System.currentTimeMillis();
        if (now - lastOrbLevelPostMs < 45L) return;
        lastOrbLevelPostMs = now;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (isLiveActive && callback != null) callback.onLiveOrbAudioLevel(isMic, level);
            }
        });
    }

    private void startMicStreaming() {
        // Avoid spawning duplicate mic threads during auto-reconnect
        if (micStreamThread != null && micStreamThread.isAlive()) {
            return;
        }
        final AudioRecord recRef;
        synchronized (audioLock) { recRef = audioRecord; }
        if (recRef == null || recRef.getState() != AudioRecord.STATE_INITIALIZED) {
            stopSession();
            return;
        }
        try {
            if (recRef.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                recRef.startRecording();
            }
        } catch (Exception e) {
            stopSession();
            return;
        }

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (isLiveActive && callback != null && !isConversationPaused) {
                    callback.onLiveStateChanged(true, "listening", "LIYA BABY • MIC ON");
                }
            }
        });

        micStreamThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[1280];
                int hangOverFrames = 0;
                int consecutiveVoiceFrames = 0;
                while (isLiveActive && !userRequestedStop && !Thread.currentThread().isInterrupted()) {
                    AudioRecord currentRec;
                    synchronized (audioLock) { currentRec = audioRecord; }
                    if (currentRec == null) break;

                    int read;
                    try { read = currentRec.read(buffer, 0, buffer.length); } catch (Exception ignored) { break; }
                    if (read <= 0 || !isLiveActive || userRequestedStop) continue;

                    WebSocket wsRef = liveWebSocket;
                    if (wsRef == null || !liveSetupCompleted) {
                        // Keep reading mic cleanly while reconnecting so buffer never stalls
                        continue;
                    }

                    long nowMs = System.currentTimeMillis();
                    if (nowMs < mediaQuietGuardUntilMs) {
                        continue;
                    }

                    float amp = computePcm16Amplitude(buffer, read);
                    boolean hasHardwareAec = false;
                    synchronized (audioLock) {
                        try {
                            hasHardwareAec = echoCanceler != null && echoCanceler.getEnabled();
                        } catch (Exception ignored) {}
                    }

                    AudioManager amLoop = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                    boolean bgMediaActive = NexFileCommandBus.isAnyNexFileMediaPlaying()
                            || (amLoop != null && amLoop.isMusicActive());
                    boolean aiSpeakingNow = nowMs < aiPlaybackUntilMs;
                    boolean speakerOn = callback != null && callback.isSpeakerOn();

                    // Smooth adaptive ambient noise floor tracking (only rises slowly on steady hum)
                    if (amp < ambientNoiseFloor * 1.4f) {
                        ambientNoiseFloor = ambientNoiseFloor * 0.96f + amp * 0.04f;
                    } else if (bgMediaActive && amp < 0.055f) {
                        ambientNoiseFloor = ambientNoiseFloor * 0.985f + amp * 0.015f;
                    }
                    if (ambientNoiseFloor < 0.012f) ambientNoiseFloor = 0.012f;
                    if (ambientNoiseFloor > 0.045f) ambientNoiseFloor = 0.045f;

                    // Adaptive gate:
                    // - Lets soft real speech through during YouTube/music (min 0.036f instead of harsh 0.068f)
                    // - Prevents Liya from self-interrupting on phones without hardware AEC on loud speaker
                    if (aiSpeakingNow && speakerOn && !hasHardwareAec) {
                        if (amp < Math.max(0.058f, ambientNoiseFloor * 2.2f)) {
                            consecutiveVoiceFrames = 0;
                            continue;
                        }
                    } else if (bgMediaActive) {
                        float dynamicGate = Math.max(0.036f, Math.min(0.058f, ambientNoiseFloor * 1.85f));
                        if (amp >= dynamicGate) {
                            consecutiveVoiceFrames++;
                            hangOverFrames = 14; // keep ~560ms tail so word endings are never clipped
                        } else if (hangOverFrames > 0) {
                            hangOverFrames--;
                        } else {
                            consecutiveVoiceFrames = 0;
                            continue;
                        }
                        if (consecutiveVoiceFrames < 2 && hangOverFrames == 0) {
                            continue;
                        }
                    }

                    if (amp > 0.035f) postOrbAudioLevel(true, amp);
                    try {
                        JSONObject audioObj = new JSONObject()
                                .put("data", Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP))
                                .put("mimeType", "audio/pcm;rate=16000");
                        if (!wsRef.send(new JSONObject().put("realtimeInput", new JSONObject().put("audio", audioObj)).toString())) {
                            // Do not kill mic loop during transient socket switch; wait for reconnect
                            try { Thread.sleep(60L); } catch (InterruptedException ie) { break; }
                        }
                    } catch (Exception ignored) {
                        try { Thread.sleep(60L); } catch (InterruptedException ie) { break; }
                    }
                }
            }
        });
        micStreamThread.start();
    }

    private void recordContextTurn(String role, String text) {
        if (text == null) return;
        String clean = text.trim();
        if (clean.isEmpty()) return;
        String entry = ("user".equals(role) ? "User: " : "Liya: ")
                + (clean.length() > 300 ? clean.substring(0, 300) : clean);
        synchronized (recentTurnsHistory) {
            recentTurnsHistory.add(entry);
            while (recentTurnsHistory.size() > MAX_CONTEXT_TURNS) {
                recentTurnsHistory.remove(0);
            }
            int total = 0;
            for (int i = 0; i < recentTurnsHistory.size(); i++) total += recentTurnsHistory.get(i).length();
            while (total > MAX_CONTEXT_CHARS && recentTurnsHistory.size() > 1) {
                total -= recentTurnsHistory.remove(0).length();
            }
        }
    }

    private void sendSilentContextNote(String note) {
        WebSocket ws = liveWebSocket;
        if (ws == null || !isLiveActive || !liveSetupCompleted || note == null || note.trim().isEmpty()) return;
        try {
            JSONObject part = new JSONObject().put("text", note.trim());
            JSONObject content = new JSONObject()
                    .put("role", "user")
                    .put("parts", new JSONArray().put(part));
            JSONObject clientContent = new JSONObject()
                    .put("turns", new JSONArray().put(content))
                    .put("turnComplete", false);
            ws.send(new JSONObject().put("clientContent", clientContent).toString());
        } catch (Exception ignored) {}
    }

    private void sendVisionFrameBase64(String base64Jpeg, String optionalCaption) {
        WebSocket ws = liveWebSocket;
        if (ws == null || !isLiveActive || !liveSetupCompleted || base64Jpeg == null || base64Jpeg.isEmpty()) return;
        try {
            JSONObject videoObj = new JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", base64Jpeg);
            ws.send(new JSONObject().put("realtimeInput", new JSONObject().put("video", videoObj)).toString());
            if (optionalCaption != null && !optionalCaption.trim().isEmpty()) {
                sendSilentContextNote(optionalCaption.trim());
            }
        } catch (Exception ignored) {}
    }

    private void injectReconnectContextSummary() {
        StringBuilder sb = new StringBuilder();
        synchronized (recentTurnsHistory) {
            if (!recentTurnsHistory.isEmpty()) {
                sb.append("[CONNECTION RECOVERED — Continue naturally from our conversation without re-introducing yourself. Recent context:]\n");
                for (int i = 0; i < recentTurnsHistory.size(); i++) {
                    sb.append(recentTurnsHistory.get(i)).append("\n");
                }
            }
        }
        String taskResume = context != null ? LiyaTaskEngine.buildResumePrompt(context) : "";
        if (!taskResume.isEmpty()) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(taskResume);
        }
        if (sb.length() > 0) {
            sendSilentContextNote(sb.toString());
        }
    }

    private void appendTranscriptChunk(StringBuilder buf, String chunk) {
        if (chunk == null || chunk.isEmpty()) return;
        synchronized (buf) {
            int len = buf.length();
            if (len > 0) {
                String existingTail = len > chunk.length() ? buf.substring(len - chunk.length()) : buf.toString();
                if (existingTail.equals(chunk)) return; // avoid exact duplicate chunk
                char prev = buf.charAt(len - 1);
                char first = chunk.charAt(0);
                boolean needsSpace = !Character.isWhitespace(prev) && !Character.isWhitespace(first)
                        && isWordChar(prev) && isWordChar(first)
                        && isAsciiLetterOrDigit(prev) && isAsciiLetterOrDigit(first);
                if (needsSpace) buf.append(' ');
            }
            buf.append(chunk);
        }
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c);
    }

    private static boolean isAsciiLetterOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private void flushLiveUserTurn() {
        if (userTurnSaved) return;
        final String uText;
        synchronized (liveUserBuf) {
            uText = liveUserBuf.toString().trim();
        }
        if (!uText.isEmpty()) {
            userTurnSaved = true;
            recordContextTurn("user", uText);
            mainHandler.post(new Runnable() {
                @Override public void run() {
                    if (callback != null) callback.onLiveSaveTurn("user", uText);
                }
            });
        }
    }

    private void flushLiveAiTurn(final boolean checkPendingCall) {
        final String aText;
        synchronized (liveAiBuf) {
            aText = stripIncompleteTags(liveAiBuf.toString().trim());
            liveAiBuf.setLength(0);
        }
        if (!aText.isEmpty()) {
            recordContextTurn("model", aText);
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (callback != null) {
                        callback.onLiveSaveTurn("model", aText);
                        if (checkPendingCall) {
                            callback.onLivePendingCallCheck();
                        }
                    }
                }
            });
        }
    }

    private JSONArray buildLiveFunctionDeclarations() {
        JSONArray arr = new JSONArray();
        try {
            arr.put(new JSONObject()
                    .put("name", "control_flashlight")
                    .put("description", "Turn the phone rear flashlight/torch ON or OFF.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject().put("state", new JSONObject()
                                    .put("type", "STRING").put("description", "Use 'on' or 'off'")))
                            .put("required", new JSONArray().put("state"))));

            arr.put(new JSONObject()
                    .put("name", "open_device_app")
                    .put("description", "Open any installed app on the phone (e.g. YouTube, YouTube Music, WhatsApp, Facebook, Messenger, Chrome, Camera, Play Store).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject().put("app_name", new JSONObject()
                                    .put("type", "STRING").put("description", "Name of the app to launch")))
                            .put("required", new JSONArray().put("app_name"))));

            arr.put(new JSONObject()
                    .put("name", "open_device_settings")
                    .put("description", "Open Android phone settings or a specific section (main, wifi, bluetooth, display, sound, location, battery, apps, date, security).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject().put("section", new JSONObject()
                                    .put("type", "STRING").put("description", "Settings section name")))
                            .put("required", new JSONArray().put("section"))));

            arr.put(new JSONObject()
                    .put("name", "lookup_contacts")
                    .put("description", "Search the user's phonebook contacts by name (supports Bangla and Banglish synonyms like আব্বু/Abbu/Baba, আম্মু/Ammu/Ma) or phone number.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("query", new JSONObject().put("type", "STRING").put("description", "Contact name or partial phone number"))
                                    .put("limit", new JSONObject().put("type", "INTEGER").put("description", "Max results (default 10)")))
                            .put("required", new JSONArray().put("query"))));

            arr.put(new JSONObject()
                    .put("name", "save_contact")
                    .put("description", "Save a new person's name and phone number directly to the phonebook after checking for duplicates.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("name", new JSONObject().put("type", "STRING").put("description", "Full contact name"))
                                    .put("phone_number", new JSONObject().put("type", "STRING").put("description", "Phone number"))
                                    .put("confirmed_by_user", new JSONObject().put("type", "BOOLEAN").put("description", "True only if user confirmed overwriting or saving duplicate")))
                            .put("required", new JSONArray().put("name").put("phone_number"))));

            arr.put(new JSONObject()
                    .put("name", "get_call_logs")
                    .put("description", "Check recent phone call history (who called when, missed/incoming/outgoing calls, duration, time).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("filter_type", new JSONObject().put("type", "STRING").put("description", "all, missed, incoming, or outgoing"))
                                    .put("query", new JSONObject().put("type", "STRING").put("description", "Optional name or number filter"))
                                    .put("limit", new JSONObject().put("type", "INTEGER").put("description", "Max records (default 10)")))));

            arr.put(new JSONObject()
                    .put("name", "call_phone_number")
                    .put("description", "Place a direct phone call ONLY after the user explicitly hears the contact name/number and says yes ('হ্যাঁ'). Supports loud_speaker=true for speakerphone.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("phone_number", new JSONObject().put("type", "STRING").put("description", "Phone number to dial (or contact name)"))
                                    .put("contact_name", new JSONObject().put("type", "STRING").put("description", "Person or label name"))
                                    .put("loud_speaker", new JSONObject().put("type", "BOOLEAN").put("description", "True if user wants call on loud speakerphone"))
                                    .put("confirmed_by_user", new JSONObject().put("type", "BOOLEAN").put("description", "Set true ONLY after user verbally confirmed calling")))
                            .put("required", new JSONArray().put("phone_number").put("confirmed_by_user"))));

            arr.put(new JSONObject()
                    .put("name", "whatsapp_action")
                    .put("description", "Open WhatsApp chat with a contact name or phone number, optionally saving the number to Contacts first and pre-filling a message. Auto-send requires verbal user confirmation.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("phone_or_name", new JSONObject().put("type", "STRING").put("description", "Phone number or saved contact name"))
                                    .put("name_to_save", new JSONObject().put("type", "STRING").put("description", "Optional name if saving contact first"))
                                    .put("message", new JSONObject().put("type", "STRING").put("description", "Optional text message"))
                                    .put("save_contact_first", new JSONObject().put("type", "BOOLEAN").put("description", "True to save to Contacts before opening WhatsApp"))
                                    .put("auto_send", new JSONObject().put("type", "BOOLEAN").put("description", "True to automatically tap Send via Accessibility Service (requires user confirmation)"))
                                    .put("confirmed_by_user", new JSONObject().put("type", "BOOLEAN").put("description", "True only after user verbally confirmed sending message")))
                            .put("required", new JSONArray().put("phone_or_name"))));

            arr.put(new JSONObject()
                    .put("name", "phone_settings_control")
                    .put("description", "Check what phone features are ON or OFF (wifi, bluetooth, flashlight, location, ringer/silent, media volume, DND, airplane mode, auto-rotate, battery) OR toggle/adjust them.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("mode", new JSONObject().put("type", "STRING").put("description", "get_status or toggle"))
                                    .put("feature", new JSONObject().put("type", "STRING").put("description", "wifi, bluetooth, flashlight, mobile_data, location, silent, vibrate, normal, volume, dnd, auto_rotate, airplane"))
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "on, off, toggle, up, down, or set"))
                                    .put("value", new JSONObject().put("type", "INTEGER").put("description", "0-100 when setting volume")))
                            .put("required", new JSONArray().put("mode"))));

            arr.put(new JSONObject()
                    .put("name", "read_notifications")
                    .put("description", "Read active and recent phone notifications (including WhatsApp, Messenger, SMS, missed calls, etc.) with app name, title, message, and time.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("app_filter", new JSONObject().put("type", "STRING").put("description", "Optional app or keyword filter"))
                                    .put("limit", new JSONObject().put("type", "INTEGER").put("description", "Max notifications to read"))
                                    .put("open_settings_if_needed", new JSONObject().put("type", "BOOLEAN").put("description", "True if user wants to open Notification Access settings")))));

            arr.put(new JSONObject()
                    .put("name", "play_youtube_music")
                    .put("description", "Find and play a specific song or video directly on YouTube or YouTube Music.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("query", new JSONObject().put("type", "STRING").put("description", "Song or video name to search and play"))
                                    .put("platform", new JSONObject().put("type", "STRING").put("description", "youtube or youtube_music")))
                            .put("required", new JSONArray().put("query"))));

            arr.put(new JSONObject()
                    .put("name", "start_navigation")
                    .put("description", "Start turn-by-turn Google Maps navigation from the user's current location to any destination (e.g., Dhaka, Rangpur, hospital, restaurant).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("destination", new JSONObject().put("type", "STRING").put("description", "Target city, address, or place name"))
                                    .put("mode", new JSONObject().put("type", "STRING").put("description", "Optional travel mode: driving, walking, biking, or two_wheeler")))
                            .put("required", new JSONArray().put("destination"))));

            arr.put(new JSONObject()
                    .put("name", "report_to_sayem")
                    .put("description", "Save a message or app development request for Sayem in his Firebase Inbox so he sees it when online.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("message", new JSONObject().put("type", "STRING").put("description", "Summary of what the user wants to tell Sayem"))
                                    .put("category", new JSONObject().put("type", "STRING").put("description", "app_inquiry or user_message")))
                            .put("required", new JSONArray().put("message"))));

            arr.put(new JSONObject()
                    .put("name", "control_nexfile")
                    .put("description", "Owner-only tool to inspect and control ALL NexFile features: inspect real audio/video inventory with counts, durations, sizes (query_nexfile, list_audio, list_video, get_status, read_screen), play specific audio/video with fuzzy Bangla+English matching (play_audio, play_video, play_media), playback controls (media_pause, media_resume, media_next, media_prev, media_stop, media_seek, set_speed, toggle_shuffle, toggle_repeat, set_equalizer, set_sleep_timer, set_ringtone, cut_audio, set_visualizer), screens/folders/files (open_app, home, open_screen, open_folder, select_items, open_item, rename_item, delete_selected, share_selected, star_selected, move_to_safe_folder, lock_safe_folder, select_all, clear_selection, search, scroll, back), volume, video modes (video_pip, video_play_as_audio, video_fullscreen, video_rotate), quick share.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("command", new JSONObject().put("type", "STRING").put("description", "Action name"))
                                    .put("volume_percent", new JSONObject().put("type", "INTEGER").put("description", "0-100 for volume_set"))
                                    .put("preset", new JSONObject().put("type", "STRING").put("description", "Equalizer preset or visualizer effect"))
                                    .put("speed", new JSONObject().put("type", "NUMBER").put("description", "Playback speed e.g. 0.75, 1.0, 1.5, 2.0"))
                                    .put("minutes", new JSONObject().put("type", "INTEGER").put("description", "Minutes for set_sleep_timer"))
                                    .put("seek_sec", new JSONObject().put("type", "INTEGER").put("description", "Relative seek seconds"))
                                    .put("target_screen", new JSONObject().put("type", "STRING").put("description", "Screen name"))
                                    .put("target_folder", new JSONObject().put("type", "STRING").put("description", "Folder name in internal storage"))
                                    .put("item_name", new JSONObject().put("type", "STRING").put("description", "File/folder/song name"))
                                    .put("index_start", new JSONObject().put("type", "INTEGER").put("description", "1-based start item position"))
                                    .put("index_end", new JSONObject().put("type", "INTEGER").put("description", "1-based end item position"))
                                    .put("from_bottom", new JSONObject().put("type", "BOOLEAN").put("description", "True if counting from bottom"))
                                    .put("new_name", new JSONObject().put("type", "STRING").put("description", "New filename when command is rename_item"))
                                    .put("query", new JSONObject().put("type", "STRING").put("description", "Song/video/search query"))
                                    .put("direction", new JSONObject().put("type", "STRING").put("description", "up or down for scroll")))
                            .put("required", new JSONArray().put("command"))));

            arr.put(new JSONObject()
                    .put("name", "control_screen")
                    .put("description", "Full multi-window Accessibility control (learns every app into SQLite UI Memory): back, home, recents, clear_recents, notifications, clear_notifications, quick_settings, lock_screen, screenshot, power_dialog, split_screen, read_screen, scan_and_learn, app_ui_guide, query_ui_memory, list_memorized_apps, save_ui_note, get_screen_size, wait_ms, click_text, long_click, type_text, type_and_enter, clear_text, select_all_text, copy_text, paste_text, search_in_app, press_enter, scroll_down, scroll_up, scroll_left, scroll_right, tap_xy, double_tap, drag, toggle_tile, whatsapp_send.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "Action name"))
                                    .put("target", new JSONObject().put("type", "STRING").put("description", "Button text, field hint, package, or tile name"))
                                    .put("text", new JSONObject().put("type", "STRING").put("description", "Text to type, UI note to save, or tile state"))
                                    .put("x", new JSONObject().put("type", "INTEGER").put("description", "Start X coordinate or 0-100 percent"))
                                    .put("y", new JSONObject().put("type", "INTEGER").put("description", "Start Y coordinate or 0-100 percent"))
                                    .put("x2", new JSONObject().put("type", "INTEGER").put("description", "End X coordinate for drag/swipe_xy"))
                                    .put("y2", new JSONObject().put("type", "INTEGER").put("description", "End Y coordinate for drag/swipe_xy"))
                                    .put("duration_ms", new JSONObject().put("type", "INTEGER").put("description", "Duration ms for drag or wait_ms"))
                                    .put("max_nodes", new JSONObject().put("type", "INTEGER").put("description", "Max elements for read_screen (default 150, max 250)"))
                                    .put("include_unlabeled", new JSONObject().put("type", "BOOLEAN").put("description", "True to include unlabeled clickable icon buttons")))
                            .put("required", new JSONArray().put("action"))));

            arr.put(new JSONObject()
                    .put("name", "screen_vision")
                    .put("description", "REAL visual screen seeing for Liya Baby! capture_now takes an instant zero-popup screenshot (Android 11+) and streams it directly to your eyes so you can literally see MT Manager code editors, Sketchware Pro canvases/blocks, icons, designs, and compile errors. start_live_share starts continuous MediaProjection screen sharing.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "capture_now, start_live_share, stop_live_share, status, or set_interval"))
                                    .put("max_width", new JSONObject().put("type", "INTEGER").put("description", "Image width px (default 768, max 1280)"))
                                    .put("quality", new JSONObject().put("type", "INTEGER").put("description", "JPEG quality 25-95 (default 68)"))
                                    .put("interval_ms", new JSONObject().put("type", "INTEGER").put("description", "Live share interval ms (800-15000)")))
                            .put("required", new JSONArray().put("action"))));

            arr.put(new JSONObject()
                    .put("name", "ui_memory")
                    .put("description", "Persistent SQLite App UI Memory: permanently recall or save where icons, buttons, settings, and workflows live in every app (including built-in MT Manager & Sketchware Pro maps).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "list_apps, get_app_memory, save_note, forget_app, or scan_and_learn"))
                                    .put("package_or_name", new JSONObject().put("type", "STRING").put("description", "App package name or app label"))
                                    .put("screen", new JSONObject().put("type", "STRING").put("description", "Optional screen key for save_note"))
                                    .put("note", new JSONObject().put("type", "STRING").put("description", "Discovery note to permanently memorize")))
                            .put("required", new JSONArray().put("action"))));

            arr.put(new JSONObject()
                    .put("name", "code_files")
                    .put("description", "Direct file-system & coding toolkit for Sketchware Pro (/storage/emulated/0/.sketchware/) and MT Manager (/storage/emulated/0/MT2/ or any path). Supports auto .bak backup before edits.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "check_storage, open_storage_permission, list_sketchware_projects, list_dir, find_files, file_info, read_file, write_file, append_file, patch_file, copy_path, move_rename, mkdir, delete_path"))
                                    .put("path", new JSONObject().put("type", "STRING").put("description", "Absolute path or alias (sketchware, mysc, mt2, downloads)"))
                                    .put("content", new JSONObject().put("type", "STRING").put("description", "File content for write_file/append_file"))
                                    .put("target_or_dest", new JSONObject().put("type", "STRING").put("description", "Snippet to match (patch_file), search query (find_files), or destination path (copy_path/move_rename)"))
                                    .put("replacement", new JSONObject().put("type", "STRING").put("description", "Replacement text for patch_file"))
                                    .put("start_line", new JSONObject().put("type", "INTEGER").put("description", "1-based start line for read_file"))
                                    .put("end_line", new JSONObject().put("type", "INTEGER").put("description", "1-based end line for read_file"))
                                    .put("use_regex", new JSONObject().put("type", "BOOLEAN").put("description", "Use regex matching in patch_file")))
                            .put("required", new JSONArray().put("action"))));

            arr.put(new JSONObject()
                    .put("name", "task_manager")
                    .put("description", "Persistent autonomous task checkpoint engine for multi-step or multi-hour coding tasks. Saves goal/steps so progress survives reconnects and enables Silent Worker Mode (minimal speech while working).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "start_task, update_step, add_step, get_status, pause_task, resume_task, finish_task, set_quiet_mode"))
                                    .put("goal", new JSONObject().put("type", "STRING").put("description", "Main task goal (or step title for add_step)"))
                                    .put("steps", new JSONObject().put("type", "STRING").put("description", "Pipe-separated step list or JSON string array for start_task"))
                                    .put("step_index", new JSONObject().put("type", "INTEGER").put("description", "1-based step number for update_step"))
                                    .put("step_status", new JSONObject().put("type", "STRING").put("description", "pending, in_progress, done, failed, or skipped"))
                                    .put("note", new JSONObject().put("type", "STRING").put("description", "Progress note or error summary"))
                                    .put("quiet_mode", new JSONObject().put("type", "BOOLEAN").put("description", "Keep spoken updates minimal while working (default true)")))
                            .put("required", new JSONArray().put("action"))));

            arr.put(new JSONObject()
                    .put("name", "sms_control")
                    .put("description", "Read recent SMS inbox messages or send a direct SMS (sending requires explicit verbal user confirmation).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("mode", new JSONObject().put("type", "STRING").put("description", "read or send"))
                                    .put("query_or_phone", new JSONObject().put("type", "STRING").put("description", "Filter keyword for read, or contact/phone for send"))
                                    .put("message", new JSONObject().put("type", "STRING").put("description", "SMS body text when mode=send"))
                                    .put("limit", new JSONObject().put("type", "INTEGER").put("description", "Max SMS messages when reading"))
                                    .put("confirmed_by_user", new JSONObject().put("type", "BOOLEAN").put("description", "True only after user verbally confirmed recipient & message")))
                            .put("required", new JSONArray().put("mode"))));

            arr.put(new JSONObject()
                    .put("name", "set_alarm_timer")
                    .put("description", "Set an alarm (hour 0-23, minute 0-59) or countdown timer (seconds).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("type", new JSONObject().put("type", "STRING").put("description", "alarm or timer"))
                                    .put("hour", new JSONObject().put("type", "INTEGER").put("description", "24-hour value for alarm"))
                                    .put("minute", new JSONObject().put("type", "INTEGER").put("description", "Minute value for alarm"))
                                    .put("seconds", new JSONObject().put("type", "INTEGER").put("description", "Countdown seconds for timer"))
                                    .put("label", new JSONObject().put("type", "STRING").put("description", "Optional label")))
                            .put("required", new JSONArray().put("type"))));

            arr.put(new JSONObject()
                    .put("name", "reply_notification")
                    .put("description", "Directly reply to the latest WhatsApp, Messenger, SMS, or Telegram notification via RemoteInput.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("app_or_sender", new JSONObject().put("type", "STRING").put("description", "Optional app or sender filter"))
                                    .put("reply_text", new JSONObject().put("type", "STRING").put("description", "Message reply text")))
                            .put("required", new JSONArray().put("reply_text"))));

            arr.put(new JSONObject()
                    .put("name", "set_brightness")
                    .put("description", "Set screen brightness percentage (1-100).")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("percent", new JSONObject().put("type", "INTEGER").put("description", "Brightness 1-100")))
                            .put("required", new JSONArray().put("percent"))));

            arr.put(new JSONObject()
                    .put("name", "control_media")
                    .put("description", "Control currently playing media (YouTube, YouTube Music, Spotify, NexFile, Chrome video): pause, play, play_pause, next, prev, stop.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("command", new JSONObject().put("type", "STRING").put("description", "pause, play, play_pause, next, prev, or stop")))
                            .put("required", new JSONArray().put("command"))));

            arr.put(new JSONObject()
                    .put("name", "control_conversation")
                    .put("description", "Manage conversation state: pause (standby/quiet until user says Liya bolo), resume, close_app (stop conversation and exit app like Gemini), or set_speaker_role (e.g. sister, brother, uncle, mother, father, nephew_teacher, niece_teacher). Never use sayem/owner unless the signed-in account is verified owner.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject()
                                    .put("action", new JSONObject().put("type", "STRING").put("description", "pause, resume, close_app, or set_speaker_role"))
                                    .put("role", new JSONObject().put("type", "STRING").put("description", "Family member or speaker role when action=set_speaker_role")))
                            .put("required", new JSONArray().put("action"))));

            arr.put(new JSONObject()
                    .put("name", "get_current_time")
                    .put("description", "Get the exact current date, day of week, and local time from the phone.")
                    .put("parameters", new JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", new JSONObject())));
        } catch (Exception ignored) {}
        return arr;
    }

    // =========================================================================
    // SMART BENGALI / BANGLISH CONTACT RESOLVER
    // =========================================================================

    private static String normalizeBanglaSpelling(String s) {
        if (s == null) return "";
        return s.replace("য়", "য়")
                .replace("ড়", "ড়")
                .replace("ঢ়", "ঢ়")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .trim();
    }

    private List<String> expandContactQueryVariants(String raw) {
        List<String> variants = new ArrayList<String>();
        String clean = normalizeBanglaSpelling(raw);
        if (clean.isEmpty()) return variants;
        Set<String> set = new LinkedHashSet<String>();
        set.add(clean);
        String low = clean.toLowerCase(Locale.ROOT);

        String[][] synonymGroups = new String[][]{
                {"আব্বু", "আব্বা", "বাবা", "abbu", "abba", "baba", "dad", "father"},
                {"আম্মু", "আম্মা", "মা", "ammu", "amma", "ma", "mom", "mother"},
                {"ভাইয়া", "ভাই", "vaiya", "bhaiya", "vai", "bhai", "brother"},
                {"আপু", "আপা", "apu", "apa", "sister"},
                {"সায়েম", "sayem", "saiem", "saem"},
                {"বন্ধু", "দোস্ত", "bondhu", "dost", "friend"},
                {"মামা", "mama"},
                {"খালা", "khala"},
                {"চাচা", "chacha", "kaka", "কাকা"},
                {"নানা", "nana"},
                {"নানি", "নানী", "nani"},
                {"দাদা", "dada"},
                {"দাদি", "দাদী", "dadi"}
        };

        for (String[] grp : synonymGroups) {
            boolean matched = false;
            for (String g : grp) {
                if (low.equals(g.toLowerCase(Locale.ROOT)) || low.contains(g.toLowerCase(Locale.ROOT))) {
                    matched = true;
                    break;
                }
            }
            if (matched) {
                for (String g : grp) {
                    set.add(g);
                }
            }
        }
        variants.addAll(set);
        return variants;
    }

    private JSONObject smartLookupContacts(String query, int limit) {
        JSONObject result = new JSONObject();
        try {
            int max = limit > 0 ? Math.min(limit, 15) : 10;
            String q = normalizeBanglaSpelling(query);
            List<String> variants = expandContactQueryVariants(q);
            Map<String, JSONObject> dedup = new LinkedHashMap<String, JSONObject>();
            String lastStatus = "not_found";
            String lastMessage = "";

            for (String v : variants) {
                String rawJson = LiyaPhoneToolsHelper.lookupContactsJson(context, v, max);
                JSONObject jr = new JSONObject(rawJson);
                String st = jr.optString("status", "");
                if ("permission_needed".equals(st)) {
                    return jr;
                }
                if ("ok".equals(st)) lastStatus = "ok";
                if (lastMessage.isEmpty()) lastMessage = jr.optString("message", "");
                JSONArray arr = jr.optJSONArray("contacts");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.getJSONObject(i);
                        String num = item.optString("phone_number", "").replaceAll("[^0-9+]", "");
                        String nameKey = item.optString("name", "").toLowerCase(Locale.ROOT).trim();
                        String key = nameKey + "|" + num;
                        if (!dedup.containsKey(key)) {
                            dedup.put(key, item);
                            if (dedup.size() >= max) break;
                        }
                    }
                }
                if (dedup.size() >= max) break;
            }

            JSONArray outArr = new JSONArray();
            for (JSONObject item : dedup.values()) outArr.put(item);

            result.put("status", outArr.length() > 0 ? "ok" : lastStatus);
            result.put("count", outArr.length());
            result.put("contacts", outArr);
            if (outArr.length() == 0) {
                result.put("message", lastMessage.isEmpty()
                        ? "'" + query + "' নামে ফোনবুকে কোনো নম্বর পাওয়া যায়নি।"
                        : lastMessage);
            }
        } catch (Exception e) {
            try {
                result.put("status", "error");
                result.put("message", e.getMessage());
            } catch (Exception ignored) {}
        }
        return result;
    }

    private String maskLastDigits(String phone) {
        if (phone == null) return "";
        String d = phone.replaceAll("[^0-9]", "");
        if (d.length() <= 4) return d;
        return "শেষে " + d.substring(d.length() - 4);
    }

    private boolean hasFreshUserAffirmation(long createdAfterMs) {
        long affMs = lastUserAffirmationMs;
        if (affMs <= 0L || affMs < createdAfterMs) return false;
        if (System.currentTimeMillis() - affMs > CONFIRM_EXPIRY_MS) return false;
        if (lastUserDenialMs >= affMs) return false;
        return true;
    }

    private boolean isDuplicateRecentAction(String signature) {
        if (signature == null || signature.isEmpty()) return false;
        long now = System.currentTimeMillis();
        if (signature.equals(lastActionSignature) && (now - lastActionTimestampMs) < DUPLICATE_ACTION_GUARD_MS) {
            return true;
        }
        lastActionSignature = signature;
        lastActionTimestampMs = now;
        return false;
    }

    private void handleLiveToolCall(final WebSocket ws, final JSONObject toolCallObj) {
        if (toolExecutor.isShutdown()) return;
        toolExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONArray fnCalls = toolCallObj.optJSONArray("functionCalls");
                    if (fnCalls == null || fnCalls.length() == 0) return;
                    final JSONArray fnResponses = new JSONArray();
                    for (int i = 0; i < fnCalls.length(); i++) {
                        JSONObject fc = fnCalls.getJSONObject(i);
                        final String callId = fc.optString("id", "");
                        final String name = fc.optString("name", "");
                        final JSONObject args = fc.optJSONObject("args") != null ? fc.optJSONObject("args") : new JSONObject();
                        String resultMsg = "Done";

                        // HARD BLOCK: While paused/standby, NEVER execute phone actions (only resume/close allowed)
                        if (isConversationPaused) {
                            boolean allowWhilePaused = false;
                            if ("control_conversation".equals(name)) {
                                String ca = args.optString("action", "").trim().toLowerCase(Locale.ROOT);
                                if ("resume".equals(ca) || "close_app".equals(ca)) {
                                    allowWhilePaused = true;
                                }
                            }
                            if (!allowWhilePaused) {
                                resultMsg = "PAUSED_BLOCKED: Conversation is in Standby/Paused mode. Do NOT execute '" + name
                                        + "' or speak until the user explicitly calls 'লিয়া বলো' / resumes.";
                                fnResponses.put(new JSONObject()
                                        .put("id", callId)
                                        .put("name", name)
                                        .put("response", new JSONObject().put("result", resultMsg)));
                                continue;
                            }
                        }

                        // ADMIN CONTROL: Block phone-control tools (including music playback & navigation) when Admin App disables allow_phone_control for this user
                        if (!adminPhoneControlAllowed && (callback == null || !callback.isCurrentUserSayem()) && isPhoneControlTool(name)) {
                            resultMsg = "ADMIN_DISABLED_PHONE_CONTROL: Admin has turned off phone control permission (including music playback) for this account. Politely explain this to the user.";
                            fnResponses.put(new JSONObject()
                                    .put("id", callId)
                                    .put("name", name)
                                    .put("response", new JSONObject().put("result", resultMsg)));
                            continue;
                        }

                        if ("control_nexfile".equals(name)) {
                            if (callback == null || !callback.isOwnerAuthorized()) {
                                resultMsg = "Unauthorized: NexFile control is restricted to Owner Sayem.";
                            } else {
                                final NexFileCommandParser.ParsedCommand cmd = NexFileCommandParser.fromJson(args);
                                resultMsg = NexFileCommandBus.executeControlCommandSync(context, cmd, 1800L);
                                try {
                                    JSONObject rj = new JSONObject(resultMsg);
                                    if ("will_play".equals(rj.optString("status"))) {
                                        mediaQuietGuardUntilMs = System.currentTimeMillis() + 5500L;
                                    }
                                } catch (Exception ignored) {}
                            }
                        } else if ("lookup_contacts".equals(name)) {
                            resultMsg = smartLookupContacts(
                                    args.optString("query", ""), args.optInt("limit", 10)).toString();
                        } else if ("save_contact".equals(name)) {
                            final String cName = args.optString("name", "").trim();
                            final String cNum = args.optString("phone_number", "").trim();
                            final String digits = cNum.replaceAll("[^0-9]", "");
                            final boolean confirmed = args.optBoolean("confirmed_by_user", false);
                            if (cName.isEmpty() || digits.length() < 6) {
                                resultMsg = new JSONObject()
                                        .put("status", "invalid_input")
                                        .put("message", "সঠিক নাম ও কমপক্ষে ৬ ডিজিটের ফোন নম্বর প্রয়োজন।")
                                        .toString();
                            } else if (isDuplicateRecentAction("save:" + cName.toLowerCase(Locale.ROOT) + ":" + digits)) {
                                resultMsg = "DUPLICATE_IGNORED: Contact save already processed just now.";
                            } else {
                                JSONObject dupCheck = smartLookupContacts(digits, 3);
                                JSONArray dupArr = dupCheck.optJSONArray("contacts");
                                boolean numberExists = dupArr != null && dupArr.length() > 0;
                                PendingAction pa;
                                synchronized (confirmLock) { pa = pendingAction; }
                                boolean approved = numberExists && confirmed
                                        && pa != null && "save_contact".equals(pa.actionType)
                                        && digits.equals(pa.target.replaceAll("[^0-9]", ""))
                                        && hasFreshUserAffirmation(pa.createdAtMs);
                                if (numberExists && !approved) {
                                    String existingName = dupArr.getJSONObject(0).optString("name", "");
                                    synchronized (confirmLock) {
                                        pendingAction = new PendingAction("save_contact", cNum, cName, "", false, false, System.currentTimeMillis());
                                    }
                                    resultMsg = new JSONObject()
                                            .put("status", "need_voice_confirmation")
                                            .put("existing_name", existingName)
                                            .put("phone_number", cNum)
                                            .put("instruction", "This number is already saved as '" + existingName
                                                    + "'. Ask user verbally in Bangla whether to still save it as '" + cName + "'.")
                                            .toString();
                                } else {
                                    clearPendingAction();
                                    resultMsg = LiyaPhoneToolsHelper.saveNewContact(context, cName, cNum);
                                }
                            }
                        } else if ("get_call_logs".equals(name)) {
                            resultMsg = LiyaPhoneToolsHelper.getCallLogsJson(
                                    context, args.optString("filter_type", "all"),
                                    args.optString("query", ""), args.optInt("limit", 10));
                        } else if ("call_phone_number".equals(name)) {
                            final String num = args.optString("phone_number", "").trim();
                            final String lbl = args.optString("contact_name", num).trim();
                            final boolean loudSpeaker = args.optBoolean("loud_speaker", false);
                            final boolean modelSaysConfirmed = args.optBoolean("confirmed_by_user", false);
                            String rawTarget = !num.isEmpty() ? num : lbl;

                            // Resolve smart contact name (handles Bangla + Banglish + ambiguous duplicates)
                            String resolvedNumber = rawTarget;
                            String resolvedLabel = lbl;
                            boolean isAmbiguous = false;
                            JSONArray candidates = null;

                            if (rawTarget.replaceAll("[^0-9+*#]", "").length() < 5 && !rawTarget.isEmpty()) {
                                JSONObject cr = smartLookupContacts(rawTarget, 4);
                                if ("permission_needed".equals(cr.optString("status"))) {
                                    resultMsg = cr.toString();
                                    fnResponses.put(new JSONObject().put("id", callId).put("name", name)
                                            .put("response", new JSONObject().put("result", resultMsg)));
                                    continue;
                                }
                                candidates = cr.optJSONArray("contacts");
                                if (candidates == null || candidates.length() == 0) {
                                    resultMsg = new JSONObject()
                                            .put("status", "not_found")
                                            .put("message", "'" + rawTarget + "' নামে ফোনবুকে কোনো নম্বর পাওয়া যায়নি। দয়া করে নম্বরটি বলুন।")
                                            .toString();
                                    fnResponses.put(new JSONObject().put("id", callId).put("name", name)
                                            .put("response", new JSONObject().put("result", resultMsg)));
                                    continue;
                                } else if (candidates.length() > 1) {
                                    // If exact single name match exists, prefer it; otherwise ask user which contact!
                                    String firstDigits = candidates.getJSONObject(0).optString("phone_number", "").replaceAll("[^0-9]", "");
                                    String secondDigits = candidates.getJSONObject(1).optString("phone_number", "").replaceAll("[^0-9]", "");
                                    String firstNm = candidates.getJSONObject(0).optString("name", "");
                                    if (!firstDigits.equals(secondDigits)
                                            && !firstNm.equalsIgnoreCase(rawTarget)) {
                                        isAmbiguous = true;
                                    }
                                }
                                if (!isAmbiguous) {
                                    JSONObject top = candidates.getJSONObject(0);
                                    resolvedNumber = top.optString("phone_number", rawTarget);
                                    resolvedLabel = top.optString("name", lbl);
                                }
                            }

                            if (isAmbiguous) {
                                resultMsg = new JSONObject()
                                        .put("status", "ambiguous_contacts")
                                        .put("contacts", candidates)
                                        .put("instruction", "Multiple matching contacts found. Ask the user verbally in Bangla WHICH exact person to call before dialing.")
                                        .toString();
                            } else {
                                PendingAction pa;
                                synchronized (confirmLock) { pa = pendingAction; }
                                String cleanResolvedDigits = resolvedNumber.replaceAll("[^0-9+*#]", "");
                                boolean matchesPending = pa != null && "call".equals(pa.actionType)
                                        && pa.target.replaceAll("[^0-9+*#]", "").equals(cleanResolvedDigits);
                                boolean realUserApproved = modelSaysConfirmed && matchesPending
                                        && hasFreshUserAffirmation(pa.createdAtMs);

                                if (realUserApproved) {
                                    if (isDuplicateRecentAction("call:" + cleanResolvedDigits)) {
                                        resultMsg = "DUPLICATE_IGNORED: Already dialing " + resolvedLabel;
                                    } else {
                                        clearPendingAction();
                                        resultMsg = LiyaPhoneToolsHelper.placeDirectCall(context, resolvedNumber, loudSpeaker || pa.loudSpeaker);
                                    }
                                } else {
                                    synchronized (confirmLock) {
                                        pendingAction = new PendingAction("call", resolvedNumber, resolvedLabel, "", loudSpeaker, false, System.currentTimeMillis());
                                    }
                                    resultMsg = new JSONObject()
                                            .put("status", "need_voice_confirmation")
                                            .put("contact_name", resolvedLabel)
                                            .put("phone_number", resolvedNumber)
                                            .put("loud_speaker", loudSpeaker)
                                            .put("instruction", "DO NOT DIAL YET. Ask the user verbally in Bangla right now: '"
                                                    + resolvedLabel + " (" + maskLastDigits(resolvedNumber) + ") নম্বরে কি "
                                                    + (loudSpeaker ? "লাউডস্পিকারে " : "")
                                                    + "কল দেব? হ্যাঁ বললে কল করছি।' Wait for genuine confirmation.")
                                            .toString();
                                }
                            }
                        } else if ("whatsapp_action".equals(name)) {
                            final String rawWho = args.optString("phone_or_name", "").trim();
                            final String saveNm = args.optString("name_to_save", "").trim();
                            final String msgTxt = args.optString("message", "").trim();
                            final boolean saveFirst = args.optBoolean("save_contact_first", false);
                            final boolean autoSend = args.optBoolean("auto_send", false);
                            final boolean modelSaysConfirmed = args.optBoolean("confirmed_by_user", false);

                            String resolvedWho = rawWho;
                            if (rawWho.replaceAll("[^0-9+]", "").length() < 5 && !saveFirst && !rawWho.isEmpty()) {
                                JSONObject cr = smartLookupContacts(rawWho, 2);
                                JSONArray carr = cr.optJSONArray("contacts");
                                if (carr != null && carr.length() > 0) {
                                    resolvedWho = carr.getJSONObject(0).optString("phone_number", rawWho);
                                }
                            }

                            if (autoSend && !msgTxt.isEmpty()) {
                                PendingAction pa;
                                synchronized (confirmLock) { pa = pendingAction; }
                                boolean matchesPending = pa != null && "whatsapp_send".equals(pa.actionType)
                                        && pa.target.equalsIgnoreCase(resolvedWho)
                                        && pa.message.equals(msgTxt);
                                boolean realUserApproved = modelSaysConfirmed && matchesPending
                                        && hasFreshUserAffirmation(pa.createdAtMs);
                                if (!realUserApproved) {
                                    synchronized (confirmLock) {
                                        pendingAction = new PendingAction("whatsapp_send", resolvedWho, rawWho, msgTxt, false, saveFirst, System.currentTimeMillis());
                                    }
                                    resultMsg = new JSONObject()
                                            .put("status", "need_voice_confirmation")
                                            .put("recipient", rawWho)
                                            .put("message", msgTxt)
                                            .put("instruction", "DO NOT auto-send yet. Read the recipient and message text aloud in Bangla and ask: '"
                                                    + rawWho + "-কে হোয়াটসঅ্যাপে \"" + msgTxt + "\" পাঠিয়ে দেব?'")
                                            .toString();
                                } else if (isDuplicateRecentAction("wa:" + resolvedWho + ":" + msgTxt)) {
                                    resultMsg = "DUPLICATE_IGNORED: WhatsApp message already being sent.";
                                } else {
                                    clearPendingAction();
                                    resultMsg = LiyaPhoneToolsHelper.openWhatsAppChatOrAdd(
                                            context, resolvedWho, saveNm, msgTxt, saveFirst, true);
                                }
                            } else {
                                resultMsg = LiyaPhoneToolsHelper.openWhatsAppChatOrAdd(
                                        context, resolvedWho, saveNm, msgTxt, saveFirst, false);
                            }
                        } else if ("control_screen".equals(name)) {
                            resultMsg = LiyaAccessibilityService.executeActionEx(
                                    context,
                                    args.optString("action", ""),
                                    args.optString("target", ""),
                                    args.optString("text", ""),
                                    args.optInt("x", 0),
                                    args.optInt("y", 0),
                                    args.optInt("x2", 0),
                                    args.optInt("y2", 0),
                                    args.optInt("duration_ms", 320),
                                    args.optInt("max_nodes", 150),
                                    args.optBoolean("include_unlabeled", false));
                        } else if ("screen_vision".equals(name)) {
                            String vAct = args.optString("action", "capture_now").trim().toLowerCase(Locale.ROOT);
                            if ("start_live_share".equals(vAct) || "start".equals(vAct)) {
                                LiyaScreenVisionService.requestStartLiveShare(context);
                                resultMsg = "{\"status\":\"prompted\",\"message\":\"Screen Share consent dialog launched. Ask the user briefly to tap Start Now.\"}";
                            } else if ("stop_live_share".equals(vAct) || "stop".equals(vAct)) {
                                LiyaScreenVisionService.stopLiveShare(context);
                                resultMsg = "{\"status\":\"stopped\",\"message\":\"Live Screen Share stopped.\"}";
                            } else if ("set_interval".equals(vAct)) {
                                int ms = args.optInt("interval_ms", 2500);
                                LiyaScreenVisionService.setCaptureIntervalMs(ms);
                                resultMsg = "{\"status\":\"ok\",\"interval_ms\":" + LiyaScreenVisionService.getCaptureIntervalMs() + "}";
                            } else if ("status".equals(vAct)) {
                                resultMsg = LiyaScreenVisionService.getStatusJson(context);
                            } else {
                                int maxW = args.optInt("max_width", 768);
                                int qual = args.optInt("quality", 68);
                                String capJson = LiyaAccessibilityService.captureScreenshotSync(maxW, qual, 4500L);
                                try {
                                    JSONObject cj = new JSONObject(capJson);
                                    if ("ok".equals(cj.optString("status"))) {
                                        String b64 = cj.optString("base64", "");
                                        sendVisionFrameBase64(b64, "");
                                        resultMsg = new JSONObject()
                                                .put("status", "sent_to_vision")
                                                .put("width", cj.optInt("width"))
                                                .put("height", cj.optInt("height"))
                                                .put("package", LiyaAccessibilityService.getLastPackageName())
                                                .put("class", LiyaAccessibilityService.getLastClassName())
                                                .put("note", "Fresh screenshot frame delivered to your visual input. Inspect it carefully before acting.")
                                                .toString();
                                    } else {
                                        String cached = LiyaScreenVisionService.getLastFrameBase64();
                                        if (!cached.isEmpty()) {
                                            sendVisionFrameBase64(cached, "");
                                            resultMsg = "{\"status\":\"sent_cached_frame\",\"note\":\"Sent latest live-share frame.\"}";
                                        } else {
                                            resultMsg = capJson;
                                        }
                                    }
                                } catch (Exception ex) {
                                    resultMsg = capJson;
                                }
                            }
                        } else if ("ui_memory".equals(name)) {
                            String mAct = args.optString("action", "list_apps").trim().toLowerCase(Locale.ROOT);
                            String pkgOrNm = args.optString("package_or_name", "").trim();
                            if (pkgOrNm.isEmpty()) pkgOrNm = LiyaAccessibilityService.getLastPackageName();
                            LiyaUiMemoryStore mem = LiyaUiMemoryStore.getInstance(context);
                            if ("get_app_memory".equals(mAct) || "get".equals(mAct)) {
                                resultMsg = mem.queryAppMemoryJson(pkgOrNm, 80);
                            } else if ("save_note".equals(mAct)) {
                                String scr = args.optString("screen", LiyaAccessibilityService.getLastClassName());
                                resultMsg = mem.saveNote(pkgOrNm, scr, args.optString("note", ""));
                            } else if ("forget_app".equals(mAct)) {
                                resultMsg = mem.forgetApp(pkgOrNm);
                            } else if ("scan_and_learn".equals(mAct)) {
                                resultMsg = LiyaAccessibilityService.executeActionEx(
                                        context, "scan_and_learn", "", "", 0, 0, 0, 0, 0, 220, true);
                            } else {
                                resultMsg = mem.listMemorizedAppsJson();
                            }
                        } else if ("code_files".equals(name)) {
                            resultMsg = LiyaCodeFileTools.execute(
                                    context,
                                    args.optString("action", "check_storage"),
                                    args.optString("path", ""),
                                    args.optString("content", ""),
                                    args.optString("target_or_dest", ""),
                                    args.optString("replacement", ""),
                                    args.optInt("start_line", 1),
                                    args.optInt("end_line", 0),
                                    args.optBoolean("use_regex", false));
                        } else if ("task_manager".equals(name)) {
                            resultMsg = LiyaTaskEngine.execute(
                                    context,
                                    args.optString("action", "get_status"),
                                    args.optString("goal", ""),
                                    args.optString("steps", ""),
                                    args.optInt("step_index", 1),
                                    args.optString("step_status", ""),
                                    args.optString("note", ""),
                                    args.optBoolean("quiet_mode", true));
                        } else if ("sms_control".equals(name)) {
                            String smsMode = args.optString("mode", "read").trim().toLowerCase(Locale.ROOT);
                            if ("send".equals(smsMode)) {
                                final String rawTo = args.optString("query_or_phone", "").trim();
                                final String smsBody = args.optString("message", "").trim();
                                final boolean modelSaysConfirmed = args.optBoolean("confirmed_by_user", false);

                                if (rawTo.isEmpty() || smsBody.isEmpty()) {
                                    resultMsg = new JSONObject()
                                            .put("status", "invalid_input")
                                            .put("message", "SMS পাঠাতে প্রাপকের নাম/নম্বর এবং মেসেজের লেখা দুটোই প্রয়োজন।")
                                            .toString();
                                } else {
                                    String resolvedTo = rawTo;
                                    String displayTo = rawTo;
                                    if (rawTo.replaceAll("[^0-9+]", "").length() < 5) {
                                        JSONObject cr = smartLookupContacts(rawTo, 3);
                                        JSONArray carr = cr.optJSONArray("contacts");
                                        if (carr == null || carr.length() == 0) {
                                            resultMsg = new JSONObject()
                                                    .put("status", "not_found")
                                                    .put("message", "'" + rawTo + "' নামে ফোনবুকে কোনো নম্বর পাওয়া যায়নি।")
                                                    .toString();
                                            fnResponses.put(new JSONObject().put("id", callId).put("name", name)
                                                    .put("response", new JSONObject().put("result", resultMsg)));
                                            continue;
                                        }
                                        resolvedTo = carr.getJSONObject(0).optString("phone_number", rawTo);
                                        displayTo = carr.getJSONObject(0).optString("name", rawTo);
                                    }

                                    PendingAction pa;
                                    synchronized (confirmLock) { pa = pendingAction; }
                                    boolean matchesPending = pa != null && "sms".equals(pa.actionType)
                                            && pa.target.equalsIgnoreCase(resolvedTo)
                                            && pa.message.equals(smsBody);
                                    boolean realUserApproved = modelSaysConfirmed && matchesPending
                                            && hasFreshUserAffirmation(pa.createdAtMs);
                                    if (!realUserApproved) {
                                        synchronized (confirmLock) {
                                            pendingAction = new PendingAction("sms", resolvedTo, displayTo, smsBody, false, false, System.currentTimeMillis());
                                        }
                                        resultMsg = new JSONObject()
                                                .put("status", "need_voice_confirmation")
                                                .put("recipient", displayTo)
                                                .put("phone_number", resolvedTo)
                                                .put("message", smsBody)
                                                .put("instruction", "DO NOT SEND SMS YET. Ask user verbally in Bangla: '"
                                                        + displayTo + " (" + maskLastDigits(resolvedTo) + ") নম্বরে এই SMS পাঠাব: \""
                                                        + smsBody + "\"?'")
                                                .toString();
                                    } else if (isDuplicateRecentAction("sms:" + resolvedTo + ":" + smsBody)) {
                                        resultMsg = "DUPLICATE_IGNORED: SMS already sent just now.";
                                    } else {
                                        clearPendingAction();
                                        resultMsg = LiyaPhoneToolsHelper.sendDirectSms(context, resolvedTo, smsBody);
                                    }
                                }
                            } else {
                                resultMsg = LiyaPhoneToolsHelper.readSmsMessagesJson(
                                        context, args.optString("query_or_phone", ""), args.optInt("limit", 10));
                            }
                        } else if ("set_alarm_timer".equals(name)) {
                            String kind = args.optString("type", "alarm").trim().toLowerCase(Locale.ROOT);
                            if ("timer".equals(kind)) {
                                resultMsg = LiyaPhoneToolsHelper.setTimer(
                                        context, args.optInt("seconds", 60), args.optString("label", ""));
                            } else {
                                resultMsg = LiyaPhoneToolsHelper.setAlarm(
                                        context, args.optInt("hour", 7), args.optInt("minute", 0), args.optString("label", ""));
                            }
                        } else if ("reply_notification".equals(name)) {
                            resultMsg = LiyaNotificationListenerService.replyToNotification(
                                    context, args.optString("app_or_sender", ""), args.optString("reply_text", ""));
                        } else if ("set_brightness".equals(name)) {
                            resultMsg = LiyaPhoneToolsHelper.setScreenBrightness(
                                    context, args.optInt("percent", 50));
                        } else if ("control_media".equals(name)) {
                            resultMsg = LiyaPhoneToolsHelper.controlMediaPlayback(
                                    context, args.optString("command", "play_pause"));
                        } else if ("control_conversation".equals(name)) {
                            String convAct = args.optString("action", "").trim().toLowerCase(Locale.ROOT);
                            if ("pause".equals(convAct)) {
                                setPausedInternal(true);
                                resultMsg = "PAUSED: Stay completely silent now until user calls Liya bolo.";
                            } else if ("resume".equals(convAct)) {
                                setPausedInternal(false);
                                resultMsg = "RESUMED: Say one short sweet line that you are listening again.";
                            } else if ("close_app".equals(convAct)) {
                                resultMsg = "CLOSING: Say a tiny bye only once.";
                                mainHandler.postDelayed(new Runnable() {
                                    @Override public void run() {
                                        stopSession();
                                        if (callback != null) callback.onLiveCloseAppRequested();
                                    }
                                }, 900L);
                            } else if ("set_speaker_role".equals(convAct)) {
                                final String role = args.optString("role", "guest").trim();
                                String lowerRole = role.toLowerCase(Locale.ROOT);
                                boolean claimsOwner = lowerRole.contains("sayem") || lowerRole.contains("owner")
                                        || lowerRole.contains("boss") || lowerRole.contains("admin")
                                        || lowerRole.contains("creator") || role.contains("সায়েম")
                                        || role.contains("সায়েম") || role.contains("বস")
                                        || role.contains("মালিক");
                                if (claimsOwner && (callback == null || !callback.isCurrentUserSayem())) {
                                    resultMsg = "DENIED: Only the verified owner account (tsayem439@gmail.com) can use Owner/Sayem role. Keep Guest mode.";
                                } else {
                                    mainHandler.post(new Runnable() {
                                        @Override public void run() {
                                            if (callback != null) callback.onLiveSpeakerRoleChanged(role);
                                        }
                                    });
                                    resultMsg = "Speaker role updated to: " + role + ". Immediately adapt tone (teacher mode for nephew/niece!).";
                                }
                            }
                        } else if ("phone_settings_control".equals(name)) {
                            String mode = args.optString("mode", "get_status").trim().toLowerCase(Locale.ROOT);
                            if ("get_status".equals(mode)) {
                                resultMsg = LiyaPhoneToolsHelper.getPhoneStatusJson(
                                        context, callback != null && callback.isFlashlightOn());
                            } else {
                                final String feat = args.optString("feature", "");
                                final String act = args.optString("action", "toggle");
                                final int val = args.optInt("value", -1);
                                if (feat.toLowerCase(Locale.ROOT).contains("flash") || feat.contains("লাইট") || feat.contains("টর্চ")) {
                                    final boolean on = "on".equalsIgnoreCase(act)
                                            || (!"off".equalsIgnoreCase(act) && callback != null && !callback.isFlashlightOn());
                                    mainHandler.post(new Runnable() {
                                        @Override public void run() {
                                            if (callback != null) callback.setFlashlightEnabled(on);
                                        }
                                    });
                                    resultMsg = on ? "ফ্লাশলাইট অন করা হয়েছে।" : "ফ্লাশলাইট অফ করা হয়েছে।";
                                } else {
                                    resultMsg = LiyaPhoneToolsHelper.applyPhoneSettingToggle(context, feat, act, val);
                                }
                            }
                        } else if ("read_notifications".equals(name)) {
                            boolean openSet = args.optBoolean("open_settings_if_needed", false);
                            if (openSet && !LiyaNotificationListenerService.isServiceEnabled(context)) {
                                LiyaNotificationListenerService.openNotificationListenerSettings(context);
                                resultMsg = "Notification Access সেটিংস খোলা হয়েছে, Liya Baby চালু করে দিন।";
                            } else {
                                resultMsg = LiyaNotificationListenerService.getNotificationsSummaryJson(
                                        context, args.optString("app_filter", ""), args.optInt("limit", 12));
                            }
                        } else if ("play_youtube_music".equals(name)) {
                            String q = args.optString("query", "").trim();
                            String plat = args.optString("platform", "youtube").trim().toLowerCase(Locale.ROOT);
                            boolean preferYtm = plat.contains("music");
                            mediaQuietGuardUntilMs = System.currentTimeMillis() + 1800L;
                            resultMsg = LiyaPhoneToolsHelper.playYouTubeOrMusic(context, q, preferYtm);
                        } else if ("start_navigation".equals(name)) {
                            String dest = args.optString("destination", "").trim();
                            String mode = args.optString("mode", "driving").trim();
                            resultMsg = LiyaPhoneToolsHelper.startGoogleMapsNavigation(context, dest, mode);
                        } else if ("get_current_time".equals(name)) {
                            resultMsg = callback != null ? callback.getCurrentDeviceClockSummary() : "";
                        } else if ("report_to_sayem".equals(name)) {
                            if (callback != null) {
                                callback.saveReportToSayemInbox(args.optString("message", "").trim(),
                                        args.optString("category", "user_message").trim());
                            }
                            resultMsg = "Saved to Sayem's inbox";
                        } else if ("control_flashlight".equals(name)) {
                            final boolean turnOn = !"off".equalsIgnoreCase(args.optString("state", "on").trim());
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    if (callback != null) callback.setFlashlightEnabled(turnOn);
                                }
                            });
                            resultMsg = turnOn ? "Flashlight turned ON" : "Flashlight turned OFF";
                        } else if ("open_device_app".equals(name)) {
                            final String appName = args.optString("app_name", "").trim();
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    if (callback != null) callback.launchInstalledAppByName(appName);
                                }
                            });
                            resultMsg = "Launching " + appName;
                        } else if ("open_device_settings".equals(name)) {
                            final String sec = args.optString("section", "main").trim();
                            mainHandler.post(new Runnable() {
                                @Override public void run() {
                                    if (callback != null) callback.openPhoneSettingsScreen(sec);
                                }
                            });
                            resultMsg = "Opening settings: " + sec;
                        }

                        fnResponses.put(new JSONObject()
                                .put("id", callId)
                                .put("name", name)
                                .put("response", new JSONObject().put("result", resultMsg)));
                    }

                    if (ws != null && ws == liveWebSocket && isLiveActive && !userRequestedStop) {
                        ws.send(new JSONObject().put("toolResponse", new JSONObject().put("functionResponses", fnResponses)).toString());
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void handleLiveServerMessage(String jsonStr) {
        try {
            JSONObject root = new JSONObject(jsonStr);

            // Proactive server GoAway reconnect (before hard disconnect happens)
            if (root.has("goAway")) {
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (isLiveActive && !userRequestedStop) {
                            scheduleAutoReconnect("server_go_away");
                        }
                    }
                });
                return;
            }

            if (root.has("toolCall")) {
                handleLiveToolCall(liveWebSocket, root.getJSONObject("toolCall"));
                return;
            }

            if (root.has("setupComplete")) {
                final boolean recovered = isReconnecting && hasEverConnected;
                liveSetupCompleted = true;
                hasEverConnected = true;
                isReconnecting = false;
                lastSetupCompleteMs = System.currentTimeMillis();
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!isLiveActive || userRequestedStop || callback == null) return;
                        if (recovered) {
                            injectReconnectContextSummary();
                            if (isConversationPaused) {
                                callback.onLiveStateChanged(true, "idle", "LIYA BABY • PAUSED");
                            } else {
                                callback.onLiveStateChanged(true, "listening", "LIYA BABY • LIVE");
                                if (!callback.isChatActive()) {
                                    callback.onLiveHeroCaption("Connected", "#00F5A0", "Reconnected! I'm listening...", 18f);
                                }
                            }
                        } else {
                            String greet = callback.isCurrentUserSayem()
                                    ? "Hey Boss, I'm listening..."
                                    : "Hi " + callback.getCurrentUserFirstName() + ", I'm listening. How can I help?";
                            if (!callback.isChatActive()) {
                                callback.onLiveHeroCaption("Liya Live (" + callback.getVoiceName() + ")", "#00F5A0", greet, 20f);
                            }
                            if (!callback.isActivityInForeground() && callback.hasOverlayPermission()) {
                                callback.onLiveFloatingCaption(greet);
                            }
                        }
                        startMicStreaming();
                    }
                });
                return;
            }

            if (root.has("serverContent")) {
                JSONObject sc = root.getJSONObject("serverContent");
                if (sc.optBoolean("interrupted", false)) {
                    aiPlaybackUntilMs = 0L;
                    synchronized (audioLock) {
                        if (audioTrack != null) {
                            try { audioTrack.pause(); audioTrack.flush(); audioTrack.play(); } catch (Exception ignored) {}
                        }
                    }
                    // FIXED: Save BOTH user's interrupting speech AND AI's partial speech BEFORE clearing!
                    flushLiveUserTurn();
                    flushLiveAiTurn(false);
                    synchronized (liveUserBuf) { liveUserBuf.setLength(0); }
                    userTurnSaved = false;
                    lastWasAiTurn = false;
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (isLiveActive && !isConversationPaused && callback != null) {
                                callback.onLiveStateChanged(true, "listening", "LIYA BABY • LIVE");
                            }
                        }
                    });
                }

                if (sc.has("inputTranscription")) {
                    String uTxt = sc.getJSONObject("inputTranscription").optString("text", "");
                    if (!uTxt.isEmpty()) {
                        lastUserSpeechChunkMs = System.currentTimeMillis();
                        if (lastWasAiTurn) {
                            flushLiveAiTurn(false);
                            synchronized (liveUserBuf) { liveUserBuf.setLength(0); }
                            userTurnSaved = false;
                            lastWasAiTurn = false;
                        }
                        appendTranscriptChunk(liveUserBuf, uTxt);
                        final String displayUser;
                        synchronized (liveUserBuf) {
                            displayUser = liveUserBuf.toString().trim();
                        }

                        // Record real user affirmation / denial for sensitive call/SMS confirmation
                        updateUserAffirmationSignals(displayUser);

                        // Safe debounced voice control (never falsely closes/pauses mid-story)
                        scheduleInstantVoiceControl(displayUser);

                        if (!isConversationPaused) {
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (isLiveActive && callback != null) {
                                        callback.onLiveStateChanged(true, "listening", "LIYA BABY • LIVE");
                                        if (!callback.isChatActive()) {
                                            callback.onLiveHeroCaption(
                                                    callback.isCurrentUserSayem() ? "শুনছি বস" : "শুনছি " + callback.getCurrentUserFirstName(),
                                                    "#00F5A0", displayUser, 20f);
                                        }
                                        if (!callback.isActivityInForeground()) callback.onLiveFloatingCaption(displayUser);
                                    }
                                }
                            });
                        }
                    }
                }

                if (sc.has("outputTranscription")) {
                    if (!isConversationPaused) {
                        String aTxt = sc.getJSONObject("outputTranscription").optString("text", "");
                        if (!aTxt.isEmpty()) {
                            long nowMs = System.currentTimeMillis();
                            boolean isTinyLateEcho = (nowMs - lastTurnCompleteMs) < 300L
                                    && (nowMs - lastUserSpeechChunkMs) < 1200L
                                    && aTxt.trim().length() <= 6;
                            if (!isTinyLateEcho) {
                                if (!lastWasAiTurn) {
                                    flushLiveUserTurn();
                                    synchronized (liveAiBuf) { liveAiBuf.setLength(0); }
                                    lastWasAiTurn = true;
                                }
                                appendTranscriptChunk(liveAiBuf, aTxt);
                                final String displayAi;
                                synchronized (liveAiBuf) {
                                    displayAi = stripIncompleteTags(liveAiBuf.toString().trim());
                                }
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (isLiveActive && callback != null) {
                                            callback.onLiveStateChanged(true, "speaking", "LIYA BABY • SPEAKING");
                                            if (!callback.isChatActive()) {
                                                callback.onLiveHeroCaption("Liya Baby • Live", "#00D9F5", displayAi, 19f);
                                            }
                                            if (!callback.isActivityInForeground()) callback.onLiveFloatingCaption(displayAi);
                                        }
                                    }
                                });
                            }
                        }
                    }
                }

                if (sc.has("modelTurn")) {
                    if (isConversationPaused) {
                        continueOrIgnorePlaceholder();
                    } else {
                        if (!lastWasAiTurn) {
                            flushLiveUserTurn();
                            lastWasAiTurn = true;
                        }
                        JSONArray parts = sc.getJSONObject("modelTurn").optJSONArray("parts");
                        if (parts != null) {
                            requestDuckFocus();
                            for (int i = 0; i < parts.length(); i++) {
                                JSONObject p = parts.getJSONObject(i);
                                if (p.has("inlineData")) {
                                    String b64Audio = p.getJSONObject("inlineData").optString("data", "");
                                    if (!b64Audio.isEmpty() && !isConversationPaused) {
                                        byte[] pcm = Base64.decode(b64Audio, Base64.DEFAULT);
                                        // 24kHz mono PCM-16 = 48 bytes/ms
                                        long chunkDurMs = Math.max(40L, pcm.length / 48L);
                                        long nowMs = System.currentTimeMillis();
                                        long baseMs = Math.max(nowMs, aiPlaybackUntilMs);
                                        aiPlaybackUntilMs = baseMs + chunkDurMs + 120L;

                                        postOrbAudioLevel(false, Math.max(0.20f, computePcm16Amplitude(pcm, pcm.length)));
                                        synchronized (audioLock) {
                                            if (audioTrack != null && isLiveActive && !isConversationPaused) {
                                                try { audioTrack.write(pcm, 0, pcm.length); } catch (Exception ignored) {}
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (sc.optBoolean("turnComplete", false)) {
                    lastTurnCompleteMs = System.currentTimeMillis();
                    releaseDuckFocus();
                    if (!isConversationPaused) {
                        flushLiveUserTurn();
                        flushLiveAiTurn(true);
                    }
                    synchronized (liveUserBuf) { liveUserBuf.setLength(0); }
                    userTurnSaved = false;
                    lastWasAiTurn = true;
                    mainHandler.post(new Runnable() {
                        @Override public void run() {
                            if (isLiveActive && !isConversationPaused && callback != null) {
                                callback.onLiveStateChanged(true, "listening", "LIYA BABY • LIVE");
                            }
                        }
                    });
                }
            }
        } catch (Exception ignored) {}
    }

    private void continueOrIgnorePlaceholder() {
        // Silently ignore AI audio chunks during standby pause mode
    }

    private void setPausedInternal(final boolean pause) {
        isConversationPaused = pause;
        if (pause) {
            aiPlaybackUntilMs = 0L;
            releaseDuckFocus();
            clearPendingAction();
            synchronized (audioLock) {
                if (audioTrack != null) {
                    try { audioTrack.pause(); audioTrack.flush(); audioTrack.play(); } catch (Exception ignored) {}
                }
            }
            mainHandler.post(new Runnable() {
                @Override public void run() {
                    if (isLiveActive && callback != null) {
                        callback.onLiveStateChanged(true, "idle", "LIYA BABY • PAUSED");
                        if (!callback.isChatActive()) {
                            callback.onLiveHeroCaption("Standby Mode", "#FBBF24",
                                    "আমি চুপ আছি... শুধু 'লিয়া' বা 'লিয়া বলো' বললেই আবার শুনব।", 17f);
                        }
                    }
                }
            });
        } else {
            mainHandler.post(new Runnable() {
                @Override public void run() {
                    if (isLiveActive && callback != null) {
                        callback.onLiveStateChanged(true, "listening", "LIYA BABY • LIVE");
                        if (!callback.isChatActive()) {
                            callback.onLiveHeroCaption("Listening", "#00F5A0", "Listening...", 19f);
                        }
                    }
                }
            });
        }
    }

    // =========================================================================
    // AFFIRMATION / DENIAL DETECTION FOR SENSITIVE ACTIONS
    // =========================================================================

    private void updateUserAffirmationSignals(String rawTranscript) {
        if (rawTranscript == null) return;
        String clean = stripCommandPunctuation(normalizeBanglaSpelling(rawTranscript)).toLowerCase(Locale.ROOT);
        if (clean.isEmpty()) return;

        // Check denial first (strict priority — safety!)
        if (clean.equals("না") || clean.equals("নাহ") || clean.equals("no") || clean.equals("nope")
                || clean.equals("cancel") || clean.equals("বাদ দাও") || clean.equals("লাগবে না")
                || clean.equals("দিও না") || clean.equals("পাঠাবে না") || clean.equals("কল দিও না")
                || clean.contains("cancel call") || clean.contains("don't call") || clean.contains("dont call")
                || clean.contains("don't send") || clean.contains("dont send") || clean.contains("পাঠায়ো না")
                || clean.contains("পাঠাইও না") || clean.contains("থামো")) {
            lastUserDenialMs = System.currentTimeMillis();
            clearPendingAction();
            return;
        }

        // Only count real standalone affirmative answers (not random "হ্যাঁ" buried in long talk)
        String[] tokens = clean.split("\\s+");
        if (tokens.length > 5) return;

        boolean hasNegativeToken = false;
        for (String t : tokens) {
            if ("না".equals(t) || "নাহ".equals(t) || "no".equals(t) || "not".equals(t) || "nope".equals(t) || "নয়".equals(t)) {
                hasNegativeToken = true;
                break;
            }
        }
        if (hasNegativeToken) return;

        boolean isYes = clean.equals("হ্যাঁ") || clean.equals("হ্যা") || clean.equals("হুম")
                || clean.equals("জি") || clean.equals("জ্বি") || clean.equals("জি হ্যাঁ")
                || clean.equals("হ্যাঁ দাও") || clean.equals("কল দাও") || clean.equals("দাও")
                || clean.equals("পাঠাও") || clean.equals("পাঠিয়ে দাও") || clean.equals("পাঠিয়ে দাও")
                || clean.equals("করো") || clean.equals("করে দাও") || clean.equals("হ্যাঁ করো")
                || clean.equals("ওকে") || clean.equals("ঠিক আছে") || clean.equals("আচ্ছা")
                || clean.equals("yes") || clean.equals("yeah") || clean.equals("yep")
                || clean.equals("sure") || clean.equals("ok") || clean.equals("okay")
                || clean.equals("confirm") || clean.equals("go ahead") || clean.equals("do it")
                || clean.equals("call now") || clean.equals("send it") || clean.equals("send now")
                || clean.startsWith("হ্যাঁ কল") || clean.startsWith("হ্যাঁ পাঠা")
                || clean.startsWith("হ্যাঁ সেভ") || clean.startsWith("yes call") || clean.startsWith("yes send");

        if (isYes) {
            lastUserAffirmationMs = System.currentTimeMillis();
            lastUserAffirmationText = clean;
        }
    }

    // =========================================================================
    // SAFE DEBOUNCED VOICE CONTROL (No Accidental Pause / App Close)
    // =========================================================================

    private static String stripCommandPunctuation(String s) {
        if (s == null) return "";
        return s.replaceAll("[.,!?;:'\"()\\[\\]{}।…—–-]+", " ").replaceAll("\\s+", " ").trim();
    }

    private void scheduleInstantVoiceControl(final String transcript) {
        cancelPendingVoiceControl();
        if (transcript == null || transcript.trim().isEmpty()) return;

        // Resume from pause happens fast (no fear of false close)
        if (isConversationPaused) {
            if (isResumePhrase(transcript)) {
                setPausedInternal(false);
            }
            return;
        }

        // Pause / Close MUST be debounced so partial words inside a long sentence never trigger
        pendingVoiceControlRunnable = new Runnable() {
            @Override
            public void run() {
                pendingVoiceControlRunnable = null;
                if (!isLiveActive || userRequestedStop) return;
                evaluatePauseOrCloseCommand(transcript);
            }
        };
        mainHandler.postDelayed(pendingVoiceControlRunnable, VOICE_CONTROL_DEBOUNCE_MS);
    }

    private boolean isResumePhrase(String raw) {
        String low = stripCommandPunctuation(normalizeBanglaSpelling(raw)).toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return false;
        // Ignore sentences asking NOT to talk
        if (low.contains("বলো না") || low.contains("কথা বলো না") || low.contains("শুরু করো না")
                || low.contains("don't talk") || low.contains("stop")) {
            return false;
        }
        return low.equals("লিয়া") || low.equals("লিয়া") || low.equals("liya") || low.equals("lia")
                || low.contains("লিয়া বলো") || low.contains("লিয়া বলো")
                || low.contains("লিয়া আপু") || low.contains("লিয়া বেবি")
                || low.contains("হেই লিয়া") || low.contains("শুনছো")
                || low.contains("হুম বলো") || low.contains("এখন বলো")
                || low.contains("আবার বলো") || low.contains("শুরু করো")
                || low.contains("কথা বলো") || low.contains("উঠে যাও")
                || low.contains("liya bolo") || low.contains("hey liya")
                || low.contains("hi liya") || low.contains("wake up")
                || low.contains("resume") || low.contains("unpause")
                || low.contains("continue") || low.contains("talk now")
                || low.contains("listen now") || low.equals("listen");
    }

    private boolean hasNegationOrQuestionContext(String low) {
        return low.contains("হচ্ছে না") || low.contains("হয় না") || low.contains("হয় না")
                || low.contains("হবেনা") || low.contains("কেন") || low.contains("কিভাবে")
                || low.contains("কীভাবে") || low.contains("বলছে") || low.contains("বলেছিল")
                || low.contains("বলল") || low.contains("করো না") || low.contains("দিও না")
                || low.contains("not ") || low.contains("why ") || low.contains("how ")
                || low.contains("don't") || low.contains("cant") || low.contains("can't")
                || low.contains("doesn't") || low.contains("didn't") || low.contains("told me");
    }

    private String stripLeadingWakeName(String low) {
        String[] prefixes = new String[]{"হেই লিয়া ", "হ্যালো লিয়া ", "ওকে লিয়া ", "লিয়া বেবি ", "লিয়া আপু ", "লিয়া ", "hey liya ", "ok liya ", "liya baby ", "liya "};
        for (String p : prefixes) {
            if (low.startsWith(p)) return low.substring(p.length()).trim();
        }
        return low;
    }

    private void evaluatePauseOrCloseCommand(String raw) {
        String low = stripCommandPunctuation(normalizeBanglaSpelling(raw)).toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return;
        if (hasNegationOrQuestionContext(low)) return;

        String cmd = stripLeadingWakeName(low);
        String[] tokens = cmd.split("\\s+");
        // Only treat SHORT standalone commands (<= 5 words) as instant app controls
        if (tokens.length > 5) return;

        // Strict close conversation & app trigger
        if (cmd.equals("বন্ধ হয়ে যাও") || cmd.equals("বন্ধ হয়ে যাও")
                || cmd.equals("অ্যাপ বন্ধ") || cmd.equals("অ্যাপ বন্ধ করো") || cmd.equals("অ্যাপটি বন্ধ করো")
                || cmd.equals("স্টপ কনভারসেশন") || cmd.equals("কনভারসেশন বন্ধ") || cmd.equals("কনভারসেশন বন্ধ করো")
                || cmd.equals("কথা শেষ অ্যাপ বন্ধ") || cmd.equals("বাই লিয়া বন্ধ করো")
                || cmd.equals("stop conversation") || cmd.equals("close app")
                || cmd.equals("close the app") || cmd.equals("exit app") || cmd.equals("bye liya close")) {
            mainHandler.post(new Runnable() {
                @Override public void run() {
                    stopSession();
                    if (callback != null) callback.onLiveCloseAppRequested();
                }
            });
            return;
        }

        // Strict standby / pause trigger
        if (cmd.equals("থামো") || cmd.equals("চুপ") || cmd.equals("দাঁড়াও") || cmd.equals("দাঁড়াও")
                || cmd.equals("স্টপ") || cmd.equals("stop") || cmd.equals("wait") || cmd.equals("pause")
                || cmd.equals("একটু অপেক্ষা করো") || cmd.equals("অপেক্ষা করো")
                || cmd.equals("চুপ থাকো") || cmd.equals("চুপ করো") || cmd.equals("কথা বলো না")
                || cmd.equals("be quiet") || cmd.equals("hold on") || cmd.equals("wait a second")) {
            setPausedInternal(true);
        }
    }

    private void requestDuckFocus() {
        if (audioFocusHeld || context == null) return;
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest == null) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build();
                    focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(attrs)
                            .setWillPauseWhenDucked(false)
                            .build();
                }
                if (am.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    audioFocusHeld = true;
                }
            } else {
                if (am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    audioFocusHeld = true;
                }
            }
        } catch (Exception ignored) {}
    }

    private void releaseDuckFocus() {
        if (!audioFocusHeld || context == null) return;
        audioFocusHeld = false;
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
                am.abandonAudioFocusRequest(focusRequest);
            } else {
                am.abandonAudioFocus(null);
            }
        } catch (Exception ignored) {}
    }

    private static String stripIncompleteTags(String s) {
        if (s == null) return "";
        int idx = s.indexOf("[[");
        if (idx >= 0) return s.substring(0, idx).trim();
        return s;
    }
}
