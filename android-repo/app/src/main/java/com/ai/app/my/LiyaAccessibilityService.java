package com.ai.app.my;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Upgraded Full-Control Accessibility Service for Liya Baby (com.ai.app.my).
 *
 * Key Upgrades:
 * - Zero-popup instant screenshot capture on Android 11+ (API 30+) via takeScreenshot()
 * - Multi-window semantic reader (captures dialogs, popups, dropdowns & split windows)
 * - Lifted limits (default 150 nodes up to 250, 300-char text, full bounds, depth, parent_idx)
 * - Optional unlabeled icon-button capture (crucial for MT Manager & Sketchware Pro)
 * - Automatic persistent UI Memory learning & action transition tracking (LiyaUiMemoryStore)
 * - Editor & gesture actions: drag/swipe_xy, double_tap, clear_text, select_all_text, copy_text, paste_text
 * - Before/after screen verification returned right inside action result JSON
 * Sketchware Pro compatible (Java 7/8, zero lambdas, literal API levels).
 */
public class LiyaAccessibilityService extends AccessibilityService {

    public interface ScreenshotCallback {
        void onResult(boolean ok, String base64Jpeg, int width, int height, String error);
    }

    private static WeakReference<LiyaAccessibilityService> activeRef = new WeakReference<LiyaAccessibilityService>(null);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService memoryExecutor = Executors.newSingleThreadExecutor();
    private static volatile String lastPackageName = "";
    private static volatile String lastClassName = "";
    private static volatile String lastClickedPkg = "";
    private static volatile String lastClickedScreen = "";
    private static volatile String lastClickedLabel = "";
    private static volatile long lastClickedAtMs = 0L;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeRef = new WeakReference<LiyaAccessibilityService>(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        String newPkg = event.getPackageName() != null ? event.getPackageName().toString() : "";
        String newCls = event.getClassName() != null ? event.getClassName().toString() : "";
        int type = event.getEventType();

        if (!newPkg.isEmpty()) lastPackageName = newPkg;
        if (!newCls.isEmpty() && type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastClassName = newCls;
            // Learn transition when a recent click/action caused a window change
            long now = System.currentTimeMillis();
            if (!lastClickedLabel.isEmpty() && (now - lastClickedAtMs) <= 3500L) {
                final String fromP = lastClickedPkg;
                final String fromS = lastClickedScreen;
                final String lbl = lastClickedLabel;
                final String toP = newPkg;
                final String toS = newCls;
                lastClickedLabel = "";
                memoryExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        LiyaUiMemoryStore.getInstance(LiyaAccessibilityService.this)
                                .recordTransition(fromP, fromS, "click", lbl, toP, toS);
                    }
                });
            }
        } else if (!newCls.isEmpty() && lastClassName.isEmpty()) {
            lastClassName = newCls;
        }

        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            String clickedText = "";
            try {
                if (event.getText() != null && !event.getText().isEmpty()) {
                    clickedText = String.valueOf(event.getText().get(0)).trim();
                }
                if (clickedText.isEmpty() && event.getContentDescription() != null) {
                    clickedText = event.getContentDescription().toString().trim();
                }
            } catch (Exception ignored) {}
            if (!clickedText.isEmpty() && !newPkg.isEmpty()) {
                lastClickedPkg = newPkg;
                lastClickedScreen = lastClassName;
                lastClickedLabel = clickedText.length() > 60 ? clickedText.substring(0, 60) : clickedText;
                lastClickedAtMs = System.currentTimeMillis();
            }
        }
    }

    @Override
    public void onInterrupt() {
        // No-op
    }

    @Override
    public boolean onUnbind(Intent intent) {
        activeRef = new WeakReference<LiyaAccessibilityService>(null);
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        activeRef = new WeakReference<LiyaAccessibilityService>(null);
        super.onDestroy();
    }

    public static LiyaAccessibilityService getInstance() {
        return activeRef.get();
    }

    public static String getLastPackageName() {
        return lastPackageName;
    }

    public static String getLastClassName() {
        return lastClassName;
    }

    public static boolean isServiceEnabled(Context ctx) {
        if (ctx == null) return false;
        if (activeRef.get() != null) return true;
        try {
            String expected = new ComponentName(ctx, LiyaAccessibilityService.class).flattenToString();
            String enabled = Settings.Secure.getString(
                    ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (TextUtils.isEmpty(enabled)) return false;
            String[] parts = enabled.split(":");
            for (String p : parts) {
                if (expected.equalsIgnoreCase(p.trim())) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static void openAccessibilitySettings(Context ctx) {
        if (ctx == null) return;
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Exception ignored) {}
    }

    // =========================================================================
    // ZERO-POPUP SCREENSHOT CAPTURE (Android 11+ / API 30+)
    // =========================================================================
    public static void captureScreenshotBase64(final int maxWidth, final int quality, final ScreenshotCallback cb) {
        final LiyaAccessibilityService svc = activeRef.get();
        if (svc == null) {
            if (cb != null) cb.onResult(false, "", 0, 0, "Accessibility Service not enabled.");
            return;
        }
        if (Build.VERSION.SDK_INT < 30) {
            if (cb != null) cb.onResult(false, "", 0, 0, "Instant screenshot needs Android 11+. Use screen_vision(start_live_share) instead.");
            return;
        }
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.getMainExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult screenshot) {
                    HardwareBuffer hb = null;
                    Bitmap hwBmp = null;
                    Bitmap swBmp = null;
                    try {
                        hb = screenshot.getHardwareBuffer();
                        hwBmp = Bitmap.wrapHardwareBuffer(hb, screenshot.getColorSpace());
                        if (hwBmp == null) {
                            if (cb != null) cb.onResult(false, "", 0, 0, "Could not wrap screenshot buffer.");
                            return;
                        }
                        swBmp = hwBmp.copy(Bitmap.Config.ARGB_8888, false);
                        int w = swBmp.getWidth();
                        int h = swBmp.getHeight();
                        int useW = maxWidth > 240 ? Math.min(maxWidth, 1280) : 768;
                        int useQ = (quality >= 25 && quality <= 95) ? quality : 68;
                        String b64 = LiyaScreenVisionService.encodeBitmapToBase64Jpeg(swBmp, useW, useQ);
                        if (!b64.isEmpty()) {
                            LiyaScreenVisionService.deliverExternalFrame(b64, w, h, "accessibility_screenshot");
                            if (cb != null) cb.onResult(true, b64, w, h, "");
                        } else {
                            if (cb != null) cb.onResult(false, "", 0, 0, "JPEG encoding failed.");
                        }
                    } catch (Throwable t) {
                        if (cb != null) cb.onResult(false, "", 0, 0, "Screenshot error: " + t.getMessage());
                    } finally {
                        if (swBmp != null && !swBmp.isRecycled()) {
                            try { swBmp.recycle(); } catch (Exception ignored) {}
                        }
                        if (hwBmp != null && !hwBmp.isRecycled()) {
                            try { hwBmp.recycle(); } catch (Exception ignored) {}
                        }
                        if (hb != null) {
                            try { hb.close(); } catch (Exception ignored) {}
                        }
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    if (cb != null) {
                        cb.onResult(false, "", 0, 0, "takeScreenshot failed with error code: " + errorCode);
                    }
                }
            });
        } catch (Throwable t) {
            if (cb != null) cb.onResult(false, "", 0, 0, "takeScreenshot exception: " + t.getMessage());
        }
    }

    public static String captureScreenshotSync(final int maxWidth, final int quality, long timeoutMs) {
        final String[] out = new String[]{"{\"status\":\"error\",\"message\":\"Screenshot timeout\"}"};
        final CountDownLatch latch = new CountDownLatch(1);
        captureScreenshotBase64(maxWidth, quality, new ScreenshotCallback() {
            @Override
            public void onResult(boolean ok, String base64Jpeg, int width, int height, String error) {
                try {
                    JSONObject o = new JSONObject();
                    if (ok) {
                        o.put("status", "ok");
                        o.put("width", width);
                        o.put("height", height);
                        o.put("base64_len", base64Jpeg.length());
                        o.put("base64", base64Jpeg);
                    } else {
                        o.put("status", "error");
                        o.put("message", error);
                    }
                    out[0] = o.toString();
                } catch (Exception ignored) {}
                latch.countDown();
            }
        });
        try {
            latch.await(Math.max(1500L, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}
        return out[0];
    }

    // Backward-compatible overload
    public static String executeAction(Context ctx, String action, String target, String text, int x, int y) {
        return executeActionEx(ctx, action, target, text, x, y, 0, 0, 320, 150, false);
    }

    public static String executeActionEx(Context ctx, String action, String target, String text,
                                         int x, int y, int x2, int y2, int durationMs,
                                         int maxNodes, boolean includeUnlabeled) {
        LiyaAccessibilityService svc = activeRef.get();
        String a = action != null ? action.trim().toLowerCase(Locale.ROOT) : "";
        String t = target != null ? target.trim() : "";
        String tx = text != null ? text : "";

        if ("app_ui_guide".equals(a) || "ui_map".equals(a)) {
            return getMemorizedAppUiGuide(t.isEmpty() ? lastPackageName : t);
        }
        if ("query_ui_memory".equals(a) || "get_ui_memory".equals(a)) {
            return LiyaUiMemoryStore.getInstance(ctx).queryAppMemoryJson(t.isEmpty() ? lastPackageName : t, 80);
        }
        if ("list_memorized_apps".equals(a)) {
            return LiyaUiMemoryStore.getInstance(ctx).listMemorizedAppsJson();
        }
        if ("save_ui_note".equals(a)) {
            return LiyaUiMemoryStore.getInstance(ctx).saveNote(
                    t.isEmpty() ? lastPackageName : t, lastClassName, tx);
        }

        if (svc == null) {
            return "Accessibility Service চালু নেই। Settings -> Accessibility -> Liya Baby Full Control অন করুন।";
        }

        try {
            if ("back".equals(a) || "go_back".equals(a)) {
                boolean ok = svc.performGlobalAction(GLOBAL_ACTION_BACK);
                return ok ? "Back done (now: " + lastPackageName + ")" : "Back failed";
            }
            if ("home".equals(a) || "go_home".equals(a)) {
                boolean ok = svc.performGlobalAction(GLOBAL_ACTION_HOME);
                return ok ? "Home opened" : "Home failed";
            }
            if ("recents".equals(a) || "recent_apps".equals(a)) {
                boolean ok = svc.performGlobalAction(GLOBAL_ACTION_RECENTS);
                return ok ? "Recents opened" : "Recents failed";
            }
            if ("clear_recents".equals(a) || "close_all_apps".equals(a) || "clear_all_recents".equals(a)) {
                return svc.clearRecentApps();
            }
            if ("notifications".equals(a) || "open_notifications".equals(a)) {
                boolean ok = svc.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
                return ok ? "Notification panel opened" : "Notification panel failed";
            }
            if ("clear_notifications".equals(a) || "clear_all_notifications".equals(a) || "dismiss_notifications".equals(a)) {
                return svc.clearAllNotifications();
            }
            if ("quick_settings".equals(a)) {
                boolean ok = svc.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
                return ok ? "Quick Settings opened" : "Quick Settings failed";
            }
            if ("power_dialog".equals(a)) {
                boolean ok = svc.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
                return ok ? "Power menu opened" : "Power menu failed";
            }
            if ("split_screen".equals(a)) {
                if (Build.VERSION.SDK_INT >= 24) {
                    boolean ok = svc.performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN);
                    return ok ? "Split screen toggled" : "Split screen failed";
                }
                return "Split screen requires Android 7+";
            }
            if ("lock".equals(a) || "lock_screen".equals(a)) {
                if (Build.VERSION.SDK_INT >= 28) {
                    boolean ok = svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
                    return ok ? "Screen locked" : "Lock failed";
                }
                return "Lock screen requires Android 9+";
            }
            if ("screenshot".equals(a) || "take_screenshot".equals(a)) {
                if (Build.VERSION.SDK_INT >= 28) {
                    boolean ok = svc.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
                    return ok ? "Screenshot saved to gallery" : "Screenshot failed";
                }
                return "Screenshot requires Android 9+";
            }
            if ("get_screen_size".equals(a) || "screen_info".equals(a)) {
                DisplayMetrics dm = svc.getResources().getDisplayMetrics();
                return new JSONObject()
                        .put("width", dm.widthPixels)
                        .put("height", dm.heightPixels)
                        .put("dpi", dm.densityDpi)
                        .put("package", lastPackageName)
                        .put("class", lastClassName)
                        .toString();
            }
            if ("wait_ms".equals(a) || "wait".equals(a)) {
                long ms = durationMs > 0 ? Math.min(durationMs, 8000) : 1200;
                Thread.sleep(ms);
                return "Waited " + ms + "ms (screen: " + lastPackageName + " / " + lastClassName + ")";
            }
            if ("read_screen".equals(a) || "inspect".equals(a) || "scan_and_learn".equals(a)) {
                int useMax = maxNodes > 0 ? Math.min(maxNodes, 250) : 150;
                return svc.readScreenNodesJson(useMax, includeUnlabeled || "scan_and_learn".equals(a), true);
            }
            if ("click".equals(a) || "click_text".equals(a) || "tap_text".equals(a) || "click_icon".equals(a)) {
                if (t.isEmpty()) return "Missing target label/icon name";
                return svc.clickNodeSmartWithReport(t, false);
            }
            if ("long_click".equals(a)) {
                if (t.isEmpty()) return "Missing target for long click";
                return svc.clickNodeSmartWithReport(t, true);
            }
            if ("type".equals(a) || "input".equals(a) || "type_text".equals(a) || "set_text_replace".equals(a)) {
                boolean ok = svc.typeTextIntoNode(t, tx, false);
                return ok ? "Typed: " + tx : "No editable input box found. Tap search icon or input field first.";
            }
            if ("type_and_enter".equals(a) || "type_submit".equals(a)) {
                boolean ok = svc.typeTextIntoNode(t, tx, true);
                return ok ? "Typed and submitted: " + tx : "Could not find input box to type/submit.";
            }
            if ("clear_text".equals(a)) {
                boolean ok = svc.typeTextIntoNode(t, "", false);
                return ok ? "Cleared input text" : "No editable field found to clear.";
            }
            if ("select_all_text".equals(a)) {
                return svc.selectAllInFocusedInput();
            }
            if ("copy_text".equals(a)) {
                return svc.copyOrCutFocusedInput(false);
            }
            if ("paste_text".equals(a)) {
                return svc.pasteClipboardIntoInput(t, tx);
            }
            if ("search_in_app".equals(a) || "search".equals(a)) {
                String query = !tx.isEmpty() ? tx : t;
                if (query.isEmpty()) return "Missing search query";
                return svc.performInAppSearch(query);
            }
            if ("press_enter".equals(a) || "enter".equals(a) || "submit".equals(a)) {
                boolean ok = svc.pressEnterOrSend();
                return ok ? "Enter/Search pressed" : "Could not trigger Enter/Search button";
            }
            if ("scroll_down".equals(a) || "scroll_up".equals(a) || "scroll_left".equals(a) || "scroll_right".equals(a) || "scroll".equals(a)) {
                String dir = "scroll".equals(a) ? (t.isEmpty() ? "down" : t.toLowerCase(Locale.ROOT)) : a.replace("scroll_", "");
                boolean ok = svc.performSmartScroll(dir);
                return ok ? "Scrolled " + dir : "Scroll failed";
            }
            if ("tap".equals(a) || "tap_xy".equals(a)) {
                if (Build.VERSION.SDK_INT >= 24) {
                    DisplayMetrics dm = svc.getResources().getDisplayMetrics();
                    float fx = (x >= 0 && x <= 100 && y >= 0 && y <= 100) ? (x / 100f) * dm.widthPixels : x;
                    float fy = (x >= 0 && x <= 100 && y >= 0 && y <= 100) ? (y / 100f) * dm.heightPixels : y;
                    svc.recordManualActionOrigin("tap(" + Math.round(fx) + "," + Math.round(fy) + ")");
                    boolean ok = svc.dispatchTap(fx, fy);
                    return ok ? "Tapped at (" + Math.round(fx) + "," + Math.round(fy) + ")" : "Tap failed";
                }
                return "Tap requires Android 7+";
            }
            if ("double_tap".equals(a)) {
                if (Build.VERSION.SDK_INT >= 24) {
                    DisplayMetrics dm = svc.getResources().getDisplayMetrics();
                    final float fx = (x >= 0 && x <= 100 && y >= 0 && y <= 100) ? (x / 100f) * dm.widthPixels : x;
                    final float fy = (x >= 0 && x <= 100 && y >= 0 && y <= 100) ? (y / 100f) * dm.heightPixels : y;
                    boolean ok = svc.dispatchTap(fx, fy);
                    final LiyaAccessibilityService sRef = svc;
                    mainHandler.postDelayed(new Runnable() {
                        @Override public void run() { sRef.dispatchTap(fx, fy); }
                    }, 95L);
                    return ok ? "Double-tapped at (" + Math.round(fx) + "," + Math.round(fy) + ")" : "Double tap failed";
                }
                return "Double tap requires Android 7+";
            }
            if ("drag".equals(a) || "swipe_xy".equals(a)) {
                if (Build.VERSION.SDK_INT >= 24) {
                    DisplayMetrics dm = svc.getResources().getDisplayMetrics();
                    float fx1 = (x >= 0 && x <= 100 && y >= 0 && y <= 100) ? (x / 100f) * dm.widthPixels : x;
                    float fy1 = (x >= 0 && x <= 100 && y >= 0 && y <= 100) ? (y / 100f) * dm.heightPixels : y;
                    float fx2 = (x2 >= 0 && x2 <= 100 && y2 >= 0 && y2 <= 100) ? (x2 / 100f) * dm.widthPixels : x2;
                    float fy2 = (x2 >= 0 && x2 <= 100 && y2 >= 0 && y2 <= 100) ? (y2 / 100f) * dm.heightPixels : y2;
                    long dur = durationMs > 0 ? Math.max(120, Math.min(durationMs, 3000)) : 450;
                    boolean ok = svc.dispatchSwipe(fx1, fy1, fx2, fy2, dur);
                    return ok ? "Dragged (" + Math.round(fx1) + "," + Math.round(fy1) + ") -> (" + Math.round(fx2) + "," + Math.round(fy2) + ")" : "Drag failed";
                }
                return "Drag/swipe requires Android 7+";
            }
            if ("toggle_tile".equals(a) || "quick_toggle".equals(a)) {
                String res = toggleQuickSettingsTile(ctx, t, tx);
                return res != null ? res : "Tile not supported: " + t;
            }
            if ("whatsapp_send".equals(a)) {
                scheduleAutoSendWhatsApp();
                return "WhatsApp Send button triggered";
            }
            return "Unknown screen action: " + action;
        } catch (Exception e) {
            return "Screen control error: " + e.getMessage();
        }
    }

    private void recordManualActionOrigin(String label) {
        lastClickedPkg = lastPackageName;
        lastClickedScreen = lastClassName;
        lastClickedLabel = label;
        lastClickedAtMs = System.currentTimeMillis();
    }

    // =========================================================================
    // DEEP MULTI-WINDOW SEMANTIC SCREEN READER + AUTO UI MEMORY
    // =========================================================================
    public String readScreenNodesJson(int maxNodes) {
        return readScreenNodesJson(maxNodes, false, true);
    }

    public String readScreenNodesJson(int maxNodes, boolean includeUnlabeled, boolean saveToMemory) {
        JSONObject root = new JSONObject();
        final JSONArray items = new JSONArray();
        try {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            AccessibilityNodeInfo activeWin = getRootInActiveWindow();
            String pkg = lastPackageName;
            if (activeWin != null && activeWin.getPackageName() != null) {
                pkg = activeWin.getPackageName().toString();
            }
            final String finalPkg = pkg;
            final String appLabel = resolveAppLabel(pkg);
            final String detected = detectSemanticScreen(pkg, lastClassName);

            root.put("package", pkg);
            root.put("app_name", appLabel);
            root.put("activity_hint", lastClassName);
            root.put("detected_screen", detected);
            root.put("screen_w", dm.widthPixels);
            root.put("screen_h", dm.heightPixels);

            int windowsScanned = 0;
            List<AccessibilityNodeInfo> rootsToScan = new ArrayList<AccessibilityNodeInfo>();
            if (Build.VERSION.SDK_INT >= 21) {
                try {
                    List<AccessibilityWindowInfo> windows = getWindows();
                    if (windows != null && !windows.isEmpty()) {
                        for (AccessibilityWindowInfo w : windows) {
                            if (w == null) continue;
                            int wType = w.getType();
                            if (wType == AccessibilityWindowInfo.TYPE_SYSTEM && w.getTitle() == null) continue;
                            AccessibilityNodeInfo r = w.getRoot();
                            if (r != null) {
                                rootsToScan.add(r);
                                windowsScanned++;
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
            if (rootsToScan.isEmpty() && activeWin != null) {
                rootsToScan.add(activeWin);
                windowsScanned = 1;
            }

            if (rootsToScan.isEmpty()) {
                root.put("status", "empty_window");
                root.put("elements", items);
                return root.toString();
            }

            for (int i = 0; i < rootsToScan.size() && items.length() < maxNodes; i++) {
                collectSemanticNodes(rootsToScan.get(i), items, maxNodes, 0, -1, includeUnlabeled);
            }

            root.put("status", "ok");
            root.put("windows_scanned", windowsScanned);
            root.put("count", items.length());
            root.put("elements", items);

            // Persist screen snapshot into SQLite UI Memory asynchronously
            if (saveToMemory && items.length() > 0 && !TextUtils.isEmpty(finalPkg)) {
                final String clsSnap = lastClassName;
                final JSONArray copyArr = new JSONArray(items.toString());
                memoryExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        LiyaUiMemoryStore.getInstance(LiyaAccessibilityService.this)
                                .rememberScreenSnapshot(finalPkg, appLabel, clsSnap, detected, copyArr);
                    }
                });
            }
        } catch (Exception e) {
            try { root.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return root.toString();
    }

    private String resolveAppLabel(String pkg) {
        if (TextUtils.isEmpty(pkg)) return "";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence l = pm.getApplicationLabel(ai);
            return l != null ? l.toString() : pkg;
        } catch (Exception e) {
            return pkg;
        }
    }

    private String detectSemanticScreen(String pkg, String cls) {
        String p = pkg != null ? pkg.toLowerCase(Locale.ROOT) : "";
        String c = cls != null ? cls.toLowerCase(Locale.ROOT) : "";
        if (p.contains("bin.mt.plus") || p.contains("mt.plus")) {
            if (c.contains("texteditor") || c.contains("editor")) return "MT Manager Code/Text Editor (use screen_vision + code_files!)";
            if (c.contains("dex")) return "MT Manager DEX/Smali Editor";
            if (c.contains("arsc")) return "MT Manager ARSC Editor";
            if (c.contains("xml")) return "MT Manager XML Editor";
            if (c.contains("apk") || c.contains("archive")) return "MT Manager APK Archive/Viewer";
            return "MT Manager Dual-Panel File Manager";
        }
        if (p.contains("besome.sketch") || p.contains("sketchware")) {
            if (c.contains("design")) return "Sketchware Pro Design/View/Event/Component Editor";
            if (c.contains("logic")) return "Sketchware Pro Block Logic Editor";
            if (c.contains("viewsource") || c.contains("source")) return "Sketchware Pro Source Code Viewer";
            if (c.contains("managejava") || c.contains("java")) return "Sketchware Pro Java Manager";
            if (c.contains("library")) return "Sketchware Pro Library Manager";
            if (c.contains("compile") || c.contains("build")) return "Sketchware Pro Compiler / Log";
            return "Sketchware Pro Projects List";
        }
        if (p.contains("whatsapp")) {
            if (c.contains("conversation")) return "WhatsApp Chat Screen";
            if (c.contains("settings")) return "WhatsApp Settings";
            if (c.contains("homeactivity") || c.contains("main")) return "WhatsApp Home (Chats/Updates/Communities/Calls)";
            return "WhatsApp Screen";
        }
        if (p.contains("chrome")) {
            if (c.contains("settings")) return "Chrome Settings";
            return "Chrome Browser (Address bar top, Tabs/Menu top-right)";
        }
        if (p.contains("youtube.music")) return "YouTube Music";
        if (p.contains("youtube")) {
            if (c.contains("search")) return "YouTube Search";
            if (c.contains("watch") || c.contains("player")) return "YouTube Video Player";
            return "YouTube Home/Feed";
        }
        if (p.contains("settings")) return "Android System Settings";
        if (p.contains("googlequicksearchbox")) return "Google Search / Discover";
        if (p.contains("gm")) return "Gmail";
        if (p.contains("maps")) return "Google Maps";
        if (p.contains("vending")) return "Google Play Store";
        return "";
    }

    private void collectSemanticNodes(AccessibilityNodeInfo node, JSONArray out, int maxNodes,
                                      int depth, int parentIdx, boolean includeUnlabeled) {
        if (node == null || out.length() >= maxNodes || depth > 28) return;
        int myIdx = parentIdx;
        try {
            String t = node.getText() != null ? node.getText().toString().trim() : "";
            String d = node.getContentDescription() != null ? node.getContentDescription().toString().trim() : "";
            String h = (Build.VERSION.SDK_INT >= 26 && node.getHintText() != null)
                    ? node.getHintText().toString().trim() : "";
            String rawId = node.getViewIdResourceName() != null ? node.getViewIdResourceName() : "";
            String shortId = rawId.contains(":id/") ? rawId.substring(rawId.indexOf(":id/") + 4) : rawId;
            String cls = node.getClassName() != null ? node.getClassName().toString() : "";
            String shortCls = cls.contains(".") ? cls.substring(cls.lastIndexOf(".") + 1) : cls;

            boolean clickable = node.isClickable();
            boolean longClickable = node.isLongClickable();
            boolean editable = node.isEditable();
            boolean scrollable = node.isScrollable();
            boolean checkable = node.isCheckable();

            boolean useful = !t.isEmpty() || !d.isEmpty() || !h.isEmpty() || editable
                    || (clickable && !shortId.isEmpty() && isMeaningfulId(shortId))
                    || (includeUnlabeled && (clickable || longClickable || scrollable));

            if (useful && node.isVisibleToUser()) {
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                if (!r.isEmpty() && r.width() > 4 && r.height() > 4) {
                    JSONObject o = new JSONObject();
                    myIdx = out.length();
                    o.put("i", myIdx);
                    if (parentIdx >= 0) o.put("p", parentIdx);
                    o.put("d", depth);
                    o.put("type", shortCls);
                    if (!t.isEmpty()) o.put("text", t.length() > 300 ? t.substring(0, 300) : t);
                    if (!d.isEmpty() && !d.equals(t)) o.put("desc", d.length() > 200 ? d.substring(0, 200) : d);
                    if (!h.isEmpty()) o.put("hint", h);
                    if (!shortId.isEmpty() && shortId.length() <= 48) o.put("id", shortId);
                    if (clickable) o.put("clickable", true);
                    if (longClickable) o.put("long_clickable", true);
                    if (editable) o.put("editable", true);
                    if (scrollable) o.put("scrollable", true);
                    if (checkable) o.put("checked", node.isChecked());
                    if (node.isFocused()) o.put("focused", true);
                    if (node.isSelected()) o.put("selected", true);
                    if (Build.VERSION.SDK_INT >= 30 && node.getStateDescription() != null) {
                        o.put("state", node.getStateDescription().toString());
                    }
                    o.put("bounds", "[" + r.left + "," + r.top + "," + r.right + "," + r.bottom + "]");
                    o.put("cx", r.centerX());
                    o.put("cy", r.centerY());
                    out.put(o);
                }
            }

            int count = node.getChildCount();
            for (int i = 0; i < count && out.length() < maxNodes; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    collectSemanticNodes(child, out, maxNodes, depth + 1, myIdx, includeUnlabeled);
                }
            }
        } catch (Exception ignored) {}
    }

    private boolean isMeaningfulId(String id) {
        String low = id.toLowerCase(Locale.ROOT);
        return low.contains("search") || low.contains("send") || low.contains("menu")
                || low.contains("tab") || low.contains("url") || low.contains("btn")
                || low.contains("button") || low.contains("close") || low.contains("clear")
                || low.contains("play") || low.contains("pause") || low.contains("next")
                || low.contains("prev") || low.contains("back") || low.contains("more")
                || low.contains("fab") || low.contains("entry") || low.contains("switch")
                || low.contains("settings") || low.contains("call") || low.contains("video")
                || low.contains("attach") || low.contains("camera") || low.contains("mic")
                || low.contains("run") || low.contains("save") || low.contains("undo")
                || low.contains("redo") || low.contains("add") || low.contains("edit")
                || low.contains("copy") || low.contains("paste") || low.contains("delete")
                || low.contains("clone") || low.contains("icon") || low.contains("action")
                || low.contains("ok") || low.contains("cancel") || low.contains("create");
    }

    // =========================================================================
    // SMART ALIAS CLICKING + BEFORE/AFTER VERIFICATION REPORT
    // =========================================================================
    private String clickNodeSmartWithReport(String query, boolean longClick) {
        String beforePkg = lastPackageName;
        String beforeCls = lastClassName;
        recordManualActionOrigin(query);
        AccessibilityNodeInfo hit = findBestScoredNode(query);
        if (hit == null) {
            return "Not found on screen: " + query + " (try read_screen with include_unlabeled=true or screen_vision capture_now)";
        }
        String matchedLabel = describeNodeShort(hit);
        Rect b = new Rect();
        hit.getBoundsInScreen(b);
        boolean ok = triggerClickOnNode(hit, longClick);
        if (!ok) {
            return "Found '" + matchedLabel + "' at (" + b.centerX() + "," + b.centerY() + ") but click failed.";
        }
        return (longClick ? "Long-clicked: " : "Clicked: ") + matchedLabel
                + " @(" + b.centerX() + "," + b.centerY() + ") bounds=[" + b.left + "," + b.top + "," + b.right + "," + b.bottom + "]"
                + " | prev=" + beforePkg + "/" + shortName(beforeCls);
    }

    private String shortName(String cls) {
        if (cls == null) return "";
        int i = cls.lastIndexOf('.');
        return i >= 0 && i + 1 < cls.length() ? cls.substring(i + 1) : cls;
    }

    private String describeNodeShort(AccessibilityNodeInfo n) {
        if (n == null) return "";
        if (n.getText() != null && n.getText().length() > 0) return n.getText().toString().trim();
        if (n.getContentDescription() != null && n.getContentDescription().length() > 0) return n.getContentDescription().toString().trim();
        if (n.getViewIdResourceName() != null) return n.getViewIdResourceName();
        return n.getClassName() != null ? n.getClassName().toString() : "node";
    }

    private AccessibilityNodeInfo findBestScoredNode(String query) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        List<String> candidates = expandQueryAliases(query);
        AccessibilityNodeInfo best = null;
        int bestScore = 0;

        // Collect all visible interactive candidates across active window
        for (String cand : candidates) {
            best = pickHigherScore(root, cand, best, new int[]{bestScore});
            if (best != null) {
                bestScore = scoreNodeMatch(best, cand);
                if (bestScore >= 1000) return best;
            }
        }
        return best;
    }

    private AccessibilityNodeInfo pickHigherScore(AccessibilityNodeInfo node, String lowerQuery,
                                                  AccessibilityNodeInfo currentBest, int[] currentScoreRef) {
        if (node == null) return currentBest;
        int s = scoreNodeMatch(node, lowerQuery);
        if (s > currentScoreRef[0] && node.isVisibleToUser()) {
            currentBest = node;
            currentScoreRef[0] = s;
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            currentBest = pickHigherScore(node.getChild(i), lowerQuery, currentBest, currentScoreRef);
        }
        return currentBest;
    }

    private int scoreNodeMatch(AccessibilityNodeInfo node, String lowerQuery) {
        if (node == null || lowerQuery == null || lowerQuery.isEmpty()) return 0;
        String ts = node.getText() != null ? node.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
        String ds = node.getContentDescription() != null ? node.getContentDescription().toString().trim().toLowerCase(Locale.ROOT) : "";
        String hs = (Build.VERSION.SDK_INT >= 26 && node.getHintText() != null)
                ? node.getHintText().toString().trim().toLowerCase(Locale.ROOT) : "";
        String rawId = node.getViewIdResourceName() != null ? node.getViewIdResourceName().toLowerCase(Locale.ROOT) : "";
        String shortId = rawId.contains(":id/") ? rawId.substring(rawId.indexOf(":id/") + 4) : rawId;

        int score = 0;
        if (ts.equals(lowerQuery) || ds.equals(lowerQuery)) score = 1000;
        else if (shortId.equals(lowerQuery)) score = 920;
        else if (hs.equals(lowerQuery)) score = 880;
        else if (ts.contains(lowerQuery) || ds.contains(lowerQuery)) score = 600;
        else if (shortId.contains(lowerQuery) || hs.contains(lowerQuery)) score = 450;

        if (score > 0 && node.isClickable()) score += 80;
        if (score > 0 && node.isEnabled()) score += 20;
        return score;
    }

    private boolean clickNodeSmart(String query, boolean longClick) {
        AccessibilityNodeInfo hit = findBestScoredNode(query);
        return hit != null && triggerClickOnNode(hit, longClick);
    }

    private List<String> expandQueryAliases(String raw) {
        List<String> list = new ArrayList<String>();
        String q = raw != null ? raw.trim().toLowerCase(Locale.ROOT) : "";
        if (q.isEmpty()) return list;
        list.add(q);

        if (q.contains("search") || q.contains("সার্চ") || q.contains("খোঁজ") || q.contains("খোজ")) {
            list.add("search"); list.add("search_button"); list.add("search_icon");
            list.add("menu_search"); list.add("url_bar"); list.add("search_box");
            list.add("search_src_text"); list.add("search_bar"); list.add("খুঁজুন");
        } else if (q.contains("send") || q.contains("পাঠাও") || q.contains("সেন্ড")) {
            list.add("send"); list.add("send_message"); list.add("পাঠান");
        } else if (q.contains("more") || q.contains("menu") || q.contains("three dot") || q.contains("মেনু") || q.contains("থ্রি ডট")) {
            list.add("more options"); list.add("menu_button"); list.add("menuitem_overflow");
            list.add("more"); list.add("menu"); list.add("overflow");
        } else if (q.contains("settings") || q.contains("সেটিং")) {
            list.add("settings"); list.add("সেটিংস"); list.add("menuitem_settings");
        } else if (q.contains("tab") || q.contains("ট্যাব")) {
            list.add("tab_switcher_button"); list.add("switch or close tabs"); list.add("tabs"); list.add("new tab");
        } else if (q.contains("new tab") || q.contains("নতুন ট্যাব")) {
            list.add("new tab"); list.add("new_tab_button");
        } else if (q.contains("clear all") || q.contains("সব মুছ") || q.contains("ক্লিয়ার")) {
            list.add("clear all"); list.add("close all"); list.add("dismiss all");
            list.add("clear_all"); list.add("dismiss_text"); list.add("সব মুছুন"); list.add("সব বন্ধ করুন");
        } else if (q.contains("back") || q.contains("পিছনে") || q.contains("ব্যাক")) {
            list.add("navigate up"); list.add("back"); list.add("collapse");
        } else if (q.contains("run") || q.contains("build") || q.contains("রান")) {
            list.add("run"); list.add("btn_execute"); list.add("compile"); list.add("build");
        } else if (q.contains("save") || q.contains("সেভ")) {
            list.add("save"); list.add("btn_save"); list.add("menu_save");
        } else if (q.contains("create") || q.contains("new project") || q.contains("নতুন প্রজেক্ট")) {
            list.add("create app"); list.add("create"); list.add("fab"); list.add("add");
        } else if (q.contains("clone") || q.contains("duplicate") || q.contains("ক্লোন") || q.contains("ডুপ্লিকেট")) {
            list.add("clone"); list.add("apk clone"); list.add("copy"); list.add("function");
        } else if (q.contains("play") || q.contains("চালাও")) {
            list.add("play"); list.add("play video"); list.add("resume");
        } else if (q.contains("pause") || q.contains("পজ")) {
            list.add("pause"); list.add("pause video");
        } else if (q.contains("next") || q.contains("পরের") || q.contains("চেঞ্জ")) {
            list.add("next"); list.add("next video"); list.add("skip");
        } else if (q.contains("prev") || q.contains("আগের")) {
            list.add("previous"); list.add("previous video");
        } else if (q.contains("fullscreen") || q.contains("ফুল স্ক্রিন")) {
            list.add("enter fullscreen"); list.add("fullscreen");
        } else if (q.contains("attach") || q.contains("অ্যাটাচ") || q.contains("ফাইল")) {
            list.add("attach"); list.add("input_attach_button");
        } else if (q.contains("camera") || q.contains("ক্যামেরা")) {
            list.add("camera"); list.add("camera_btn");
        } else if (q.contains("call") || q.contains("কল")) {
            list.add("voice call"); list.add("audio call"); list.add("menuitem_call"); list.add("call");
        } else if (q.contains("video call") || q.contains("ভিডিও কল")) {
            list.add("video call"); list.add("menuitem_video_call");
        } else if (q.contains("status") || q.contains("updates") || q.contains("স্ট্যাটাস")) {
            list.add("updates"); list.add("status");
        } else if (q.contains("chats") || q.contains("চ্যাট")) {
            list.add("chats");
        } else if (q.contains("shorts") || q.contains("শর্টস")) {
            list.add("shorts");
        } else if (q.contains("subscriptions") || q.contains("সাবস্ক্রিপশন")) {
            list.add("subscriptions");
        } else if (q.contains("history") || q.contains("হিস্ট্রি")) {
            list.add("history");
        } else if (q.contains("download") || q.contains("ডাউনলোড")) {
            list.add("downloads"); list.add("download");
        } else if (q.contains("incognito") || q.contains("ইনকগনিটো")) {
            list.add("new incognito tab"); list.add("incognito");
        } else if (q.contains("address") || q.contains("url") || q.contains("ওয়েবসাইট")) {
            list.add("url_bar"); list.add("search or type url"); list.add("search_box_text");
        }
        return list;
    }

    private boolean triggerClickOnNode(AccessibilityNodeInfo target, boolean longClick) {
        AccessibilityNodeInfo cur = target;
        int depth = 0;
        while (cur != null && depth < 6) {
            if (longClick ? cur.isLongClickable() : cur.isClickable()) {
                if (cur.performAction(longClick ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
            }
            cur = cur.getParent();
            depth++;
        }
        if (Build.VERSION.SDK_INT >= 24) {
            Rect r = new Rect();
            target.getBoundsInScreen(r);
            if (!r.isEmpty()) {
                return dispatchTap(r.centerX(), r.centerY());
            }
        }
        return target.performAction(longClick ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK);
    }

    // =========================================================================
    // RELIABLE TYPING, EDITOR CLIPBOARD ACTIONS & IN-APP SEARCH
    // =========================================================================
    private String selectAllInFocusedInput() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "No active window";
        AccessibilityNodeInfo node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null) node = findFirstEditable(root);
        if (node == null) return "No editable input focused";
        String txt = node.getText() != null ? node.getText().toString() : "";
        Bundle args = new Bundle();
        args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
        args.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, txt.length());
        boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args);
        return ok ? "Selected all text (" + txt.length() + " chars)" : "Select all failed";
    }

    private String copyOrCutFocusedInput(boolean cut) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "No active window";
        AccessibilityNodeInfo node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null) node = findFirstEditable(root);
        if (node == null) return "No editable input focused";
        boolean ok = node.performAction(cut ? AccessibilityNodeInfo.ACTION_CUT : AccessibilityNodeInfo.ACTION_COPY);
        return ok ? (cut ? "Cut to clipboard" : "Copied to clipboard") : "Copy/Cut failed";
    }

    private String pasteClipboardIntoInput(String fieldHint, String optionalNewClip) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "No active window";
        if (!TextUtils.isEmpty(optionalNewClip)) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("liya_paste", optionalNewClip));
        }
        AccessibilityNodeInfo target = !TextUtils.isEmpty(fieldHint)
                ? findEditableByHint(root, fieldHint.toLowerCase(Locale.ROOT)) : null;
        if (target == null) target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (target == null) target = findFirstEditable(root);
        if (target == null) return "No editable input found for paste.";
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        return ok ? "Pasted clipboard content" : "Paste failed";
    }

    private boolean typeTextIntoNode(String fieldHint, String text, boolean submitAfter) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo target = null;

        if (!TextUtils.isEmpty(fieldHint)) {
            target = findEditableByHint(root, fieldHint.trim().toLowerCase(Locale.ROOT));
        }
        if (target == null) {
            target = findKnownInputField(root);
        }
        if (target == null) {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        }
        if (target == null) {
            target = findFirstEditable(root);
        }
        if (target == null) return false;

        target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);

        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);

        if (!ok) {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("liya_input", text));
                    target.performAction(AccessibilityNodeInfo.ACTION_PASTE);
                    ok = true;
                }
            } catch (Exception ignored) {}
        }

        if (ok && submitAfter) {
            final AccessibilityNodeInfo submitNode = target;
            mainHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    triggerImeEnter(submitNode);
                }
            }, 350L);
        }
        return ok;
    }

    private AccessibilityNodeInfo findKnownInputField(AccessibilityNodeInfo root) {
        String[] knownIds = new String[]{
                "com.whatsapp:id/entry",
                "com.whatsapp.w4b:id/entry",
                "com.whatsapp:id/search_input",
                "com.whatsapp:id/search_src_text",
                "com.android.chrome:id/url_bar",
                "com.android.chrome:id/search_box_text",
                "com.google.android.youtube:id/search_edit_text",
                "com.google.android.apps.youtube.music:id/search_edit_text",
                "com.android.settings:id/search_src_text",
                "android:id/search_src_text",
                "com.google.android.googlequicksearchbox:id/search_box"
        };
        for (String id : knownIds) {
            List<AccessibilityNodeInfo> list = root.findAccessibilityNodeInfosByViewId(id);
            if (list != null) {
                for (AccessibilityNodeInfo n : list) {
                    if (n != null && n.isVisibleToUser()) return n;
                }
            }
        }
        return null;
    }

    private boolean triggerImeEnter(AccessibilityNodeInfo node) {
        if (Build.VERSION.SDK_INT >= 30 && node != null) {
            try {
                if (node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        if (clickNodeSmart("search", false)) return true;
        if (clickNodeSmart("go", false)) return true;
        if (clickNodeSmart("send", false)) return true;
        return false;
    }

    private boolean pressEnterOrSend() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) focused = findKnownInputField(root);
        return triggerImeEnter(focused);
    }

    private String performInAppSearch(final String query) {
        boolean typed = typeTextIntoNode("", query, true);
        if (typed) {
            return "Searched inside current app for: " + query;
        }
        boolean clickedSearch = clickNodeSmart("search", false);
        if (!clickedSearch) {
            return "Search icon/box not found on this screen. Try read_screen first.";
        }
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                typeTextIntoNode("", query, true);
            }
        }, 700L);
        return "Opened Search and typing: " + query;
    }

    private AccessibilityNodeInfo findEditableByHint(AccessibilityNodeInfo node, String lowerHint) {
        if (node == null) return null;
        if (node.isEditable()) {
            String t = node.getText() != null ? node.getText().toString().toLowerCase(Locale.ROOT) : "";
            String d = node.getContentDescription() != null ? node.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";
            String h = (Build.VERSION.SDK_INT >= 26 && node.getHintText() != null)
                    ? node.getHintText().toString().toLowerCase(Locale.ROOT) : "";
            if (t.contains(lowerHint) || d.contains(lowerHint) || h.contains(lowerHint)) {
                return node;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo res = findEditableByHint(node.getChild(i), lowerHint);
            if (res != null) return res;
        }
        return null;
    }

    private AccessibilityNodeInfo findFirstEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && node.isVisibleToUser()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo res = findFirstEditable(node.getChild(i));
            if (res != null) return res;
        }
        return null;
    }

    // =========================================================================
    // CLEAR ALL NOTIFICATIONS & CLEAR ALL RECENTS
    // =========================================================================
    private String clearAllNotifications() {
        performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean cleared = tryClickClearButton(new String[]{
                        "com.android.systemui:id/dismiss_text",
                        "com.android.systemui:id/clear_all",
                        "com.android.systemui:id/clear_button"
                }, new String[]{"clear all", "clear", "dismiss all", "সব মুছুন", "মুছে ফেলুন", "ক্লিয়ার"});
                if (!cleared) {
                    performSmartScroll("down");
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            tryClickClearButton(new String[]{
                                    "com.android.systemui:id/dismiss_text",
                                    "com.android.systemui:id/clear_all"
                            }, new String[]{"clear all", "clear", "dismiss all", "সব মুছুন"});
                            mainHandler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    performGlobalAction(GLOBAL_ACTION_BACK);
                                }
                            }, 450L);
                        }
                    }, 450L);
                } else {
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            performGlobalAction(GLOBAL_ACTION_BACK);
                        }
                    }, 450L);
                }
            }
        }, 650L);
        return "Notifications clearing in progress.";
    }

    private String clearRecentApps() {
        performGlobalAction(GLOBAL_ACTION_RECENTS);
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean cleared = tryClickClearButton(new String[]{
                        "com.android.launcher3:id/clear_all",
                        "com.sec.android.app.launcher:id/clear_all_button",
                        "com.miui.home:id/clearAnimView",
                        "com.coloros.launcher:id/clear_all",
                        "com.oplus.launcher:id/clear_all",
                        "com.transsion.launcher3:id/clear_all",
                        "com.vivo.launcher:id/clear_all"
                }, new String[]{"clear all", "close all", "clear", "সব বন্ধ করুন", "সব মুছুন", "ক্লিয়ার"});
                if (!cleared) {
                    performSmartScroll("left");
                    mainHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            boolean retry = tryClickClearButton(new String[]{},
                                    new String[]{"clear all", "close all", "সব বন্ধ করুন", "সব মুছুন"});
                            if (!retry) performGlobalAction(GLOBAL_ACTION_HOME);
                        }
                    }, 500L);
                }
            }
        }, 700L);
        return "Recent apps clearing in progress.";
    }

    private boolean tryClickClearButton(String[] viewIds, String[] labels) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        for (String id : viewIds) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
            if (nodes != null) {
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null && n.isVisibleToUser()) {
                        if (triggerClickOnNode(n, false)) return true;
                    }
                }
            }
        }
        for (String lbl : labels) {
            AccessibilityNodeInfo hit = findBestScoredNode(lbl);
            if (hit != null && triggerClickOnNode(hit, false)) return true;
        }
        return false;
    }

    // =========================================================================
    // SCROLL / TAP / SWIPE
    // =========================================================================
    private boolean performSmartScroll(String direction) {
        if (Build.VERSION.SDK_INT >= 24) {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            float w = dm.widthPixels;
            float h = dm.heightPixels;
            float x1 = w * 0.5f, y1 = h * 0.72f, x2 = w * 0.5f, y2 = h * 0.28f;
            if ("up".equals(direction)) {
                y1 = h * 0.30f; y2 = h * 0.75f;
            } else if ("left".equals(direction)) {
                x1 = w * 0.22f; x2 = w * 0.78f; y1 = h * 0.5f; y2 = h * 0.5f;
            } else if ("right".equals(direction)) {
                x1 = w * 0.78f; x2 = w * 0.22f; y1 = h * 0.5f; y2 = h * 0.5f;
            }
            return dispatchSwipe(x1, y1, x2, y2, 320);
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo scrollable = findScrollableNode(root);
        if (scrollable == null) return false;
        int action = "up".equals(direction) ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
        return scrollable.performAction(action);
    }

    private AccessibilityNodeInfo findScrollableNode(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isScrollable()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo res = findScrollableNode(node.getChild(i));
            if (res != null) return res;
        }
        return null;
    }

    private boolean dispatchTap(float x, float y) {
        if (Build.VERSION.SDK_INT < 24) return false;
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, 70);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    private boolean dispatchSwipe(float x1, float y1, float x2, float y2, long durationMs) {
        if (Build.VERSION.SDK_INT < 24) return false;
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return dispatchGesture(gesture, null, null);
    }

    // =========================================================================
    // WHATSAPP AUTO-SEND
    // =========================================================================
    public static void scheduleAutoSendWhatsApp() {
        final int[] attempts = new int[]{0};
        final Runnable poll = new Runnable() {
            @Override
            public void run() {
                LiyaAccessibilityService svc = activeRef.get();
                if (svc == null) return;
                attempts[0]++;
                boolean clicked = svc.tryClickWhatsAppSendButton();
                if (!clicked && attempts[0] < 10) {
                    mainHandler.postDelayed(this, 450L);
                }
            }
        };
        mainHandler.postDelayed(poll, 1100L);
    }

    private boolean tryClickWhatsAppSendButton() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        String[] sendIds = new String[]{
                "com.whatsapp:id/send",
                "com.whatsapp.w4b:id/send"
        };
        for (String id : sendIds) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
            if (nodes != null) {
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null && n.isVisibleToUser() && n.isClickable()) {
                        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    }
                }
            }
        }
        return clickNodeSmart("send", false);
    }

    // =========================================================================
    // QUICK SETTINGS AUTO-TOGGLE
    // =========================================================================
    public static String toggleQuickSettingsTile(Context ctx, final String feature, final String desiredAction) {
        final LiyaAccessibilityService svc = activeRef.get();
        if (svc == null) return null;

        final List<String> keywords = buildTileKeywords(feature);
        if (keywords.isEmpty()) return null;

        final String want = desiredAction != null ? desiredAction.trim().toLowerCase(Locale.ROOT) : "toggle";

        try {
            svc.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
            mainHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    boolean toggled = svc.findAndClickTile(keywords, want);
                    if (!toggled && Build.VERSION.SDK_INT >= 24) {
                        svc.performSmartScroll("right");
                        mainHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                svc.findAndClickTile(keywords, want);
                                mainHandler.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        svc.performGlobalAction(GLOBAL_ACTION_BACK);
                                    }
                                }, 550L);
                            }
                        }, 450L);
                    } else {
                        mainHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                svc.performGlobalAction(GLOBAL_ACTION_BACK);
                            }
                        }, 550L);
                    }
                }
            }, 650L);
            return "Toggling Quick Settings tile: " + feature + " (" + want + ")";
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> buildTileKeywords(String raw) {
        List<String> list = new ArrayList<String>();
        String f = raw != null ? raw.toLowerCase(Locale.ROOT) : "";
        if (f.contains("wifi") || f.contains("wi-fi") || f.contains("ওয়াইফাই")) {
            list.add("wi-fi"); list.add("wifi"); list.add("internet");
        } else if (f.contains("data") || f.contains("mobile") || f.contains("ডেটা") || f.contains("নেট")) {
            list.add("mobile data"); list.add("cellular"); list.add("internet"); list.add("data");
        } else if (f.contains("bluetooth") || f.contains("ব্লুটুথ")) {
            list.add("bluetooth");
        } else if (f.contains("location") || f.contains("gps") || f.contains("লোকেশন")) {
            list.add("location"); list.add("gps");
        } else if (f.contains("airplane") || f.contains("flight") || f.contains("ফ্লাইট")) {
            list.add("airplane"); list.add("flight");
        } else if (f.contains("hotspot") || f.contains("হটস্পট")) {
            list.add("hotspot");
        }
        return list;
    }

    private boolean findAndClickTile(List<String> keywords, String desiredAction) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo tile = findTileRecursive(root, keywords);
        if (tile == null) return false;

        boolean isOn = detectTileCheckedState(tile);
        boolean wantOn = "on".equals(desiredAction) || "enable".equals(desiredAction) || "true".equals(desiredAction);
        boolean wantOff = "off".equals(desiredAction) || "disable".equals(desiredAction) || "false".equals(desiredAction);

        if ((wantOn && isOn) || (wantOff && !isOn)) {
            return true;
        }
        return triggerClickOnNode(tile, false);
    }

    private AccessibilityNodeInfo findTileRecursive(AccessibilityNodeInfo node, List<String> keywords) {
        if (node == null) return null;
        String desc = node.getContentDescription() != null ? node.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";
        String text = node.getText() != null ? node.getText().toString().toLowerCase(Locale.ROOT) : "";
        for (String kw : keywords) {
            if ((desc.contains(kw) || text.contains(kw)) && node.isVisibleToUser()) {
                return node;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo hit = findTileRecursive(node.getChild(i), keywords);
            if (hit != null) return hit;
        }
        return null;
    }

    private boolean detectTileCheckedState(AccessibilityNodeInfo node) {
        if (node.isChecked()) return true;
        String desc = node.getContentDescription() != null ? node.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";
        if (Build.VERSION.SDK_INT >= 30 && node.getStateDescription() != null) {
            String sd = node.getStateDescription().toString().toLowerCase(Locale.ROOT);
            if (sd.contains("on") || sd.contains("connected") || sd.contains("চালু")) return true;
            if (sd.contains("off") || sd.contains("disconnected") || sd.contains("বন্ধ")) return false;
        }
        return desc.contains(", on") || desc.contains(" on.") || desc.endsWith(" on");
    }

    // =========================================================================
    // MEMORIZED UI GUIDE (Delegates to LiyaUiMemoryStore with MT Manager & Sketchware Pro)
    // =========================================================================
    public static String getMemorizedAppUiGuide(String query) {
        return LiyaUiMemoryStore.getBuiltInAppUiGuide(query);
    }
}
