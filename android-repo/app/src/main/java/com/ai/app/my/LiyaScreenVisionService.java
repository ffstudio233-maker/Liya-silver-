package com.ai.app.my;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;

/**
 * Live Screen Share Service (MediaProjection -> VirtualDisplay -> ImageReader -> JPEG Base64).
 *
 * Works alongside AccessibilityService.takeScreenshot() (zero-popup instant capture on API 30+).
 * Streams periodic visual frames directly to Gemini Live so Liya can literally see custom
 * editors (MT Manager, Sketchware Pro canvas/blocks), icons, layouts, and compile error dialogs.
 * Sketchware Pro compatible (Java 7/8, zero lambdas).
 */
public class LiyaScreenVisionService extends Service {

    public interface FrameListener {
        void onVisionFrame(String base64Jpeg, int width, int height, String source);
    }

    public static final String ACTION_START = "com.ai.app.my.ACTION_VISION_START";
    public static final String ACTION_STOP = "com.ai.app.my.ACTION_VISION_STOP";
    public static final String ACTION_SET_INTERVAL = "com.ai.app.my.ACTION_VISION_INTERVAL";

    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_INTERVAL_MS = "interval_ms";

    private static final String CHANNEL_ID = "liya_screen_vision_channel";
    private static final int NOTIF_ID = 4205;
    private static final int FG_TYPE_MEDIA_PROJECTION = 32; // ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION

    private static WeakReference<LiyaScreenVisionService> activeRef = new WeakReference<LiyaScreenVisionService>(null);
    private static volatile FrameListener globalFrameListener = null;
    private static volatile String lastFrameBase64 = "";
    private static volatile long lastFrameTimestampMs = 0L;
    private static volatile int captureIntervalMs = 2500;
    private static volatile int targetMaxWidth = 720;
    private static volatile int jpegQuality = 62;
    private static volatile boolean streamingEnabled = false;

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread bgThread;
    private Handler bgHandler;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private long lastSentMs = 0L;
    private int capWidth = 720;
    private int capHeight = 1280;
    private int capDpi = 240;

    public static void setFrameListener(FrameListener listener) {
        globalFrameListener = listener;
    }

    public static void deliverExternalFrame(String base64Jpeg, int w, int h, String source) {
        if (base64Jpeg == null || base64Jpeg.isEmpty()) return;
        lastFrameBase64 = base64Jpeg;
        lastFrameTimestampMs = System.currentTimeMillis();
        FrameListener fl = globalFrameListener;
        if (fl != null) {
            try {
                fl.onVisionFrame(base64Jpeg, w, h, source);
            } catch (Exception ignored) {}
        }
    }

    public static boolean isLiveShareRunning() {
        LiyaScreenVisionService svc = activeRef.get();
        return svc != null && svc.mediaProjection != null && streamingEnabled;
    }

    public static String getLastFrameBase64() {
        return lastFrameBase64;
    }

    public static long getLastFrameTimestampMs() {
        return lastFrameTimestampMs;
    }

    public static void setCaptureIntervalMs(int ms) {
        if (ms < 800) ms = 800;
        if (ms > 15000) ms = 15000;
        captureIntervalMs = ms;
    }

    public static int getCaptureIntervalMs() {
        return captureIntervalMs;
    }

    public static String getStatusJson(Context ctx) {
        try {
            boolean running = isLiveShareRunning();
            boolean a11yOk = LiyaAccessibilityService.isServiceEnabled(ctx);
            boolean canZeroPopup = a11yOk && Build.VERSION.SDK_INT >= 30;
            long ageMs = lastFrameTimestampMs > 0L ? (System.currentTimeMillis() - lastFrameTimestampMs) : -1L;
            return "{\"status\":\"ok\","
                    + "\"live_media_projection\":" + running + ","
                    + "\"instant_screenshot_supported\":" + canZeroPopup + ","
                    + "\"interval_ms\":" + captureIntervalMs + ","
                    + "\"last_frame_age_ms\":" + ageMs + ","
                    + "\"has_cached_frame\":" + (!lastFrameBase64.isEmpty()) + "}";
        } catch (Exception e) {
            return "{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}";
        }
    }

    public static void requestStartLiveShare(Context ctx) {
        if (ctx == null) return;
        try {
            Intent i = new Intent(ctx, ScreenShareRequestActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    public static void stopLiveShare(Context ctx) {
        streamingEnabled = false;
        if (ctx == null) return;
        try {
            Intent i = new Intent(ctx, LiyaScreenVisionService.class);
            i.setAction(ACTION_STOP);
            ctx.startService(i);
        } catch (Exception ignored) {}
    }

    public static String encodeBitmapToBase64Jpeg(Bitmap src, int maxWidth, int quality) {
        if (src == null || src.isRecycled()) return "";
        Bitmap scaled = src;
        boolean createdScaled = false;
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            if (maxWidth > 0 && w > maxWidth && h > 0) {
                float ratio = (float) maxWidth / (float) w;
                int nw = maxWidth;
                int nh = Math.max(1, Math.round(h * ratio));
                scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
                createdScaled = (scaled != src);
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos);
            return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        } finally {
            if (createdScaled && scaled != null && !scaled.isRecycled()) {
                try { scaled.recycle(); } catch (Exception ignored) {}
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        activeRef = new WeakReference<LiyaScreenVisionService>(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        activeRef = new WeakReference<LiyaScreenVisionService>(this);

        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            teardownProjection();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SET_INTERVAL.equals(action)) {
            setCaptureIntervalMs(intent.getIntExtra(EXTRA_INTERVAL_MS, captureIntervalMs));
            return START_STICKY;
        }
        if (ACTION_START.equals(action)) {
            int code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
            Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
            if (code == Activity.RESULT_OK && data != null) {
                ensureForegroundProjection();
                startProjection(code, data);
            } else {
                stopSelf();
            }
        }
        return START_NOT_STICKY;
    }

    private void ensureForegroundProjection() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "Liya Screen Vision", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Streams screen frames to Liya Baby when Screen Share is active.");
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            b.setContentTitle("Liya Baby • Screen Vision Active")
                    .setContentText("Watching screen for coding & app guidance")
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setOngoing(true);
            Notification notif = b.build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, FG_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception ignored) {
            try {
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(this, CHANNEL_ID)
                        : new Notification.Builder(this);
                b.setContentTitle("Liya Screen Vision").setSmallIcon(R.mipmap.ic_launcher);
                startForeground(NOTIF_ID, b.build());
            } catch (Exception ignored2) {}
        }
    }

    private void startProjection(int resultCode, Intent data) {
        teardownProjection();
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                stopSelf();
                return;
            }
            mediaProjection = mpm.getMediaProjection(resultCode, data);
            if (mediaProjection == null) {
                stopSelf();
                return;
            }

            bgThread = new HandlerThread("LiyaVisionThread");
            bgThread.start();
            bgHandler = new Handler(bgThread.getLooper());

            mediaProjection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            teardownProjection();
                            stopSelf();
                        }
                    });
                }
            }, bgHandler);

            DisplayMetrics dm = new DisplayMetrics();
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            } else {
                dm = getResources().getDisplayMetrics();
            }
            capDpi = dm.densityDpi > 0 ? dm.densityDpi : 240;
            int rawW = dm.widthPixels > 0 ? dm.widthPixels : 720;
            int rawH = dm.heightPixels > 0 ? dm.heightPixels : 1280;
            float scale = rawW > targetMaxWidth ? ((float) targetMaxWidth / (float) rawW) : 1f;
            capWidth = Math.max(360, Math.round(rawW * scale));
            capHeight = Math.max(640, Math.round(rawH * scale));

            imageReader = ImageReader.newInstance(capWidth, capHeight, PixelFormat.RGBA_8888, 2);
            imageReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    handleIncomingImage(reader);
                }
            }, bgHandler);

            virtualDisplay = mediaProjection.createVirtualDisplay(
                    "LiyaScreenVision",
                    capWidth,
                    capHeight,
                    capDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(),
                    null,
                    bgHandler
            );
            streamingEnabled = true;
            lastSentMs = 0L;
        } catch (Exception e) {
            teardownProjection();
            stopSelf();
        }
    }

    private void handleIncomingImage(ImageReader reader) {
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
            long now = System.currentTimeMillis();
            if (!streamingEnabled || (now - lastSentMs) < captureIntervalMs) {
                return;
            }
            Image.Plane[] planes = image.getPlanes();
            if (planes == null || planes.length == 0) return;

            int width = image.getWidth();
            int height = image.getHeight();
            ByteBuffer buffer = planes[0].getBuffer();
            int pixelStride = planes[0].getPixelStride();
            int rowStride = planes[0].getRowStride();
            int rowPadding = rowStride - pixelStride * width;

            Bitmap rawBmp = Bitmap.createBitmap(
                    width + Math.max(0, rowPadding / Math.max(1, pixelStride)),
                    height,
                    Bitmap.Config.ARGB_8888
            );
            rawBmp.copyPixelsFromBuffer(buffer);
            Bitmap cropped = (rawBmp.getWidth() != width)
                    ? Bitmap.createBitmap(rawBmp, 0, 0, width, height)
                    : rawBmp;

            String b64 = encodeBitmapToBase64Jpeg(cropped, targetMaxWidth, jpegQuality);
            if (cropped != rawBmp && !cropped.isRecycled()) cropped.recycle();
            if (!rawBmp.isRecycled()) rawBmp.recycle();

            if (!b64.isEmpty()) {
                lastSentMs = now;
                deliverExternalFrame(b64, width, height, "media_projection");
            }
        } catch (Exception ignored) {
        } finally {
            if (image != null) {
                try { image.close(); } catch (Exception ignored) {}
            }
        }
    }

    private void teardownProjection() {
        streamingEnabled = false;
        if (virtualDisplay != null) {
            try { virtualDisplay.release(); } catch (Exception ignored) {}
            virtualDisplay = null;
        }
        if (imageReader != null) {
            try { imageReader.close(); } catch (Exception ignored) {}
            imageReader = null;
        }
        if (mediaProjection != null) {
            try { mediaProjection.stop(); } catch (Exception ignored) {}
            mediaProjection = null;
        }
        if (bgThread != null) {
            try { bgThread.quitSafely(); } catch (Exception ignored) {}
            bgThread = null;
            bgHandler = null;
        }
    }

    @Override
    public void onDestroy() {
        teardownProjection();
        activeRef = new WeakReference<LiyaScreenVisionService>(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
