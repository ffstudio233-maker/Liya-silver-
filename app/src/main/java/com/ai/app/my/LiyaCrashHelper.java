package com.ai.app.my;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * Ensures Firebase initializes safely on all devices and captures any unexpected
 * runtime crash so the exact error can be viewed and copied directly on-screen.
 */
public final class LiyaCrashHelper {

    private static final String CRASH_FILE = "last_crash_trace.txt";
    private static boolean handlerInstalled = false;

    private LiyaCrashHelper() {}

    public static void install(final Context context) {
        if (handlerInstalled || context == null) return;
        handlerInstalled = true;
        final Context appCtx = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    saveCrash(appCtx, "Thread: " + (t != null ? t.getName() : "?") + "\n" + stackTraceToString(e));
                } catch (Throwable ignored) {}
                if (prev != null) {
                    prev.uncaughtException(t, e);
                }
            }
        });
    }

    public static boolean ensureFirebaseInitialized(Context context) {
        if (context == null) return false;
        try {
            if (!FirebaseApp.getApps(context).isEmpty()) {
                return true;
            }
        } catch (Throwable ignored) {}

        try {
            FirebaseApp app = FirebaseApp.initializeApp(context);
            if (app != null) return true;
        } catch (Throwable ignored) {}

        try {
            FirebaseOptions opts = new FirebaseOptions.Builder()
                    .setProjectId("assistant-8975e")
                    .setApplicationId("1:306512119302:android:f12f2bc69a463a7d372587")
                    .setApiKey("AIzaSyCBQ6CxqvvG1alky96YQtV7icxwLbqTSkk")
                    .setDatabaseUrl("https://assistant-8975e-default-rtdb.firebaseio.com")
                    .setStorageBucket("assistant-8975e.firebasestorage.app")
                    .setGcmSenderId("306512119302")
                    .build();
            FirebaseApp.initializeApp(context.getApplicationContext(), opts);
            return !FirebaseApp.getApps(context).isEmpty();
        } catch (Throwable t) {
            saveCrash(context, "Firebase init error:\n" + stackTraceToString(t));
            return false;
        }
    }

    public static String stackTraceToString(Throwable t) {
        if (t == null) return "Unknown error";
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        String s = sw.toString();
        if (s.length() > 8000) s = s.substring(0, 8000);
        return s;
    }

    public static void saveCrash(Context context, String text) {
        if (context == null || text == null) return;
        FileOutputStream fos = null;
        try {
            File f = new File(context.getFilesDir(), CRASH_FILE);
            fos = new FileOutputStream(f);
            String header = "Liya Baby Crash Report\n"
                    + "Model: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                    + "Android: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")\n"
                    + "Pkg: " + context.getPackageName() + "\n\n";
            fos.write((header + text).getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static String readSavedCrash(Context context) {
        if (context == null) return null;
        BufferedReader br = null;
        try {
            File f = new File(context.getFilesDir(), CRASH_FILE);
            if (!f.exists() || f.length() == 0) return null;
            StringBuilder sb = new StringBuilder();
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            String out = sb.toString().trim();
            return out.isEmpty() ? null : out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static void clearSavedCrash(Context context) {
        if (context == null) return;
        try {
            File f = new File(context.getFilesDir(), CRASH_FILE);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {}
    }

    public static void showErrorScreen(final Activity activity, final String title, final String errorText,
                                       final Runnable onContinue) {
        if (activity == null || activity.isFinishing()) return;
        float d = activity.getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B1020"));
        root.setPadding(Math.round(18 * d), Math.round(42 * d), Math.round(18 * d), Math.round(24 * d));

        TextView tvTitle = new TextView(activity);
        tvTitle.setText(title != null ? title : "App Error Details");
        tvTitle.setTextColor(Color.parseColor("#FF7FA3"));
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(tvTitle);

        TextView tvSub = new TextView(activity);
        tvSub.setText("Tap Copy Error below and send the details so we can fix it:");
        tvSub.setTextColor(Color.parseColor("#CBD5E1"));
        tvSub.setTextSize(13f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Math.round(6 * d);
        subLp.bottomMargin = Math.round(12 * d);
        root.addView(tvSub, subLp);

        ScrollView sv = new ScrollView(activity);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(Color.parseColor("#111A30"));
        boxBg.setCornerRadius(14 * d);
        boxBg.setStroke(Math.round(1 * d), Color.parseColor("#2A3B63"));
        sv.setBackground(boxBg);
        sv.setPadding(Math.round(12 * d), Math.round(12 * d), Math.round(12 * d), Math.round(12 * d));

        TextView tvErr = new TextView(activity);
        tvErr.setText(errorText != null ? errorText : "No error details");
        tvErr.setTextColor(Color.parseColor("#E2E8F0"));
        tvErr.setTextSize(11.5f);
        tvErr.setTypeface(Typeface.MONOSPACE);
        tvErr.setTextIsSelectable(true);
        sv.addView(tvErr);

        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(sv, svLp);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Math.round(14 * d);
        root.addView(btnRow, rowLp);

        TextView btnCopy = new TextView(activity);
        btnCopy.setText("Copy Error");
        btnCopy.setTextColor(Color.WHITE);
        btnCopy.setTextSize(14f);
        btnCopy.setTypeface(Typeface.DEFAULT_BOLD);
        btnCopy.setGravity(Gravity.CENTER);
        GradientDrawable copyBg = new GradientDrawable();
        copyBg.setColor(Color.parseColor("#2563EB"));
        copyBg.setCornerRadius(22 * d);
        btnCopy.setBackground(copyBg);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, Math.round(46 * d), 1f);
        cLp.rightMargin = Math.round(8 * d);
        btnRow.addView(btnCopy, cLp);

        TextView btnRetry = new TextView(activity);
        btnRetry.setText(onContinue != null ? "Continue" : "Close");
        btnRetry.setTextColor(Color.parseColor("#E2E8F0"));
        btnRetry.setTextSize(14f);
        btnRetry.setTypeface(Typeface.DEFAULT_BOLD);
        btnRetry.setGravity(Gravity.CENTER);
        GradientDrawable retryBg = new GradientDrawable();
        retryBg.setColor(Color.parseColor("#1E293B"));
        retryBg.setCornerRadius(22 * d);
        retryBg.setStroke(Math.round(1 * d), Color.parseColor("#334155"));
        btnRetry.setBackground(retryBg);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, Math.round(46 * d), 1f);
        btnRow.addView(btnRetry, rLp);

        btnCopy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Liya Error", errorText != null ? errorText : ""));
                        Toast.makeText(activity, "Error copied!", Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable ignored) {}
            }
        });

        btnRetry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearSavedCrash(activity);
                if (onContinue != null) {
                    onContinue.run();
                } else {
                    activity.finish();
                }
            }
        });

        activity.setContentView(root);
    }
}
