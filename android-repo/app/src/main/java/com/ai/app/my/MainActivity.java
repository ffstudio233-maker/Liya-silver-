package com.ai.app.my;

import android.Manifest;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.firebase.auth.FirebaseAuth;
import java.util.ArrayList;
import java.util.List;

/**
 * Animated Liya Baby Splash Screen (activity_splash.xml).
 * - Cute cartoon character writes "Liya Baby" + reveals "Creator Of SAYEM_6T9"
 * - Auto-synced Light (Day) & Dark (Night) Mode following phone system
 * - Requests ALL runtime & special app permissions right here before entering the app
 * - Sketchware Pro compatible (Java 7/8, zero lambdas, self-contained).
 */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_SPLASH_PERMS = 101;
    private static final int REQ_SPECIAL_PERM = 102;

    private RelativeLayout splashRoot;
    private LiyaSplashDrawView splashDrawView;
    private LinearLayout creatorBlock;
    private LinearLayout creatorPill;
    private TextView tvSplashTagline;
    private TextView tvCreatorLabel;
    private TextView tvCreatorName;
    private TextView tvSplashStatus;
    private ProgressBar splashProgressBar;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean navigated = false;
    private boolean permissionsStarted = false;
    private Dialog specialPermDialog;
    private ObjectAnimator pillPulseAnim;

    // Live badge refs inside Special Permissions card
    private TextView badgeOverlay, badgeAllFiles, badgeNotif, badgeAccess;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        LiyaCrashHelper.install(this);
        LiyaDialogsHelper.applySavedAppearanceMode(this);

        super.onCreate(savedInstanceState);
        if (getSupportActionBar() != null) getSupportActionBar().hide();

        String prevCrash = LiyaCrashHelper.readSavedCrash(this);
        if (prevCrash != null) {
            LiyaCrashHelper.showErrorScreen(this, "Previous Crash Detected", prevCrash, new Runnable() {
                @Override
                public void run() {
                    recreate();
                }
            });
            return;
        }

        setContentView(R.layout.activity_splash);

        splashRoot = findViewById(R.id.splashRoot);
        splashDrawView = findViewById(R.id.liyaSplashDrawView);
        creatorBlock = findViewById(R.id.splashCreatorBlock);
        creatorPill = findViewById(R.id.splashCreatorPill);
        tvSplashTagline = findViewById(R.id.tvSplashTagline);
        tvCreatorLabel = findViewById(R.id.tvCreatorLabel);
        tvCreatorName = findViewById(R.id.tvCreatorName);
        tvSplashStatus = findViewById(R.id.tvSplashStatus);
        splashProgressBar = findViewById(R.id.splashProgressBar);

        applySplashTheme();

        splashDrawView.setOnWriteCompleteListener(new Runnable() {
            @Override
            public void run() {
                revealCreatorBadgeAndShimmer();
            }
        });
        splashDrawView.startIntroAnimation();

        // Fallback ensure creator badge appears even if frame timing varies
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (creatorBlock != null && creatorBlock.getAlpha() < 0.5f) {
                    revealCreatorBadgeAndShimmer();
                }
            }
        }, 2500L);

        // Begin requesting ALL app permissions cleanly after the writing animation finishes
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!permissionsStarted && !isFinishing() && !isDestroyed()) {
                    permissionsStarted = true;
                    checkAndRequestAllRuntimePermissions();
                }
            }
        }, 2750L);
    }

    private boolean isDarkMode() {
        return LiyaDialogsHelper.isDarkMode(this);
    }

    private void applySplashTheme() {
        boolean dark = isDarkMode();
        if (splashDrawView != null) splashDrawView.updateThemeMode();

        GradientDrawable bg;
        if (dark) {
            bg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.parseColor("#04081A"),
                            Color.parseColor("#0A133B"),
                            Color.parseColor("#131A4E"),
                            Color.parseColor("#070B21")
                    });
        } else {
            bg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.parseColor("#EEF2FF"),
                            Color.parseColor("#F8FAFF"),
                            Color.parseColor("#FDF2F8"),
                            Color.parseColor("#EFF6FF")
                    });
        }
        if (splashRoot != null) splashRoot.setBackground(bg);

        if (tvSplashTagline != null) {
            tvSplashTagline.setTextColor(dark ? Color.parseColor("#CBD9F8") : Color.parseColor("#475569"));
        }
        if (tvCreatorLabel != null) {
            tvCreatorLabel.setTextColor(dark ? Color.parseColor("#B8C9EB") : Color.parseColor("#475569"));
        }
        if (tvCreatorName != null) {
            tvCreatorName.setTextColor(dark ? Color.parseColor("#FF8FD4") : Color.parseColor("#DB2777"));
        }
        if (creatorPill != null) {
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setColor(dark ? Color.parseColor("#192356") : Color.parseColor("#FFFFFF"));
            pillBg.setCornerRadius(dp(24));
            pillBg.setStroke(dp(1), dark ? Color.parseColor("#55FF79C6") : Color.parseColor("#F9A8D4"));
            creatorPill.setBackground(pillBg);
        }
        if (tvSplashStatus != null) {
            tvSplashStatus.setTextColor(dark ? Color.parseColor("#9BB2D8") : Color.parseColor("#64748B"));
        }
        if (splashProgressBar != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            splashProgressBar.setIndeterminateTintList(ColorStateList.valueOf(
                    dark ? Color.parseColor("#FF79C6") : Color.parseColor("#6366F1")));
        }

        // System status & navigation bars matching Day/Night
        Window w = getWindow();
        if (w != null) {
            try {
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                int top = dark ? Color.parseColor("#04081A") : Color.parseColor("#EEF2FF");
                int bot = dark ? Color.parseColor("#070B21") : Color.parseColor("#EFF6FF");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    w.setStatusBarColor(top);
                    w.setNavigationBarColor(bot);
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    View decor = w.getDecorView();
                    int flags = decor.getSystemUiVisibility();
                    if (!dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        if (!dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                        else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                    decor.setSystemUiVisibility(flags);
                }
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applySplashTheme();
    }

    private void revealCreatorBadgeAndShimmer() {
        if (creatorBlock == null) return;
        creatorBlock.setTranslationY(dp(22));
        creatorBlock.setScaleX(0.88f);
        creatorBlock.setScaleY(0.88f);

        ObjectAnimator alpha = ObjectAnimator.ofFloat(creatorBlock, "alpha", 0f, 1f);
        ObjectAnimator ty = ObjectAnimator.ofFloat(creatorBlock, "translationY", dp(22), 0f);
        ObjectAnimator sx = ObjectAnimator.ofFloat(creatorBlock, "scaleX", 0.88f, 1f);
        ObjectAnimator sy = ObjectAnimator.ofFloat(creatorBlock, "scaleY", 0.88f, 1f);

        AnimatorSet set = new AnimatorSet();
        set.playTogether(alpha, ty, sx, sy);
        set.setDuration(650L);
        set.setInterpolator(new OvershootInterpolator(1.25f));
        set.start();

        if (creatorPill != null && pillPulseAnim == null) {
            pillPulseAnim = ObjectAnimator.ofFloat(creatorPill, "alpha", 1f, 0.82f);
            pillPulseAnim.setDuration(1100L);
            pillPulseAnim.setRepeatMode(ValueAnimator.REVERSE);
            pillPulseAnim.setRepeatCount(ValueAnimator.INFINITE);
            pillPulseAnim.setInterpolator(new DecelerateInterpolator());
            pillPulseAnim.start();
        }
    }

    /**
     * Collects & requests ALL runtime permissions used across Liya Baby & NexFile right here.
     */
    private void checkAndRequestAllRuntimePermissions() {
        List<String> candidates = new ArrayList<String>();
        candidates.add(Manifest.permission.RECORD_AUDIO);
        candidates.add(Manifest.permission.CAMERA);
        candidates.add(Manifest.permission.GET_ACCOUNTS);
        candidates.add(Manifest.permission.CALL_PHONE);
        candidates.add(Manifest.permission.READ_PHONE_STATE);
        candidates.add(Manifest.permission.READ_CONTACTS);
        candidates.add(Manifest.permission.WRITE_CONTACTS);
        candidates.add(Manifest.permission.READ_CALL_LOG);
        candidates.add(Manifest.permission.READ_SMS);
        candidates.add(Manifest.permission.SEND_SMS);
        candidates.add(Manifest.permission.ACCESS_FINE_LOCATION);

        if (Build.VERSION.SDK_INT >= 31) {
            candidates.add("android.permission.BLUETOOTH_CONNECT");
        }
        if (Build.VERSION.SDK_INT >= 33) {
            candidates.add("android.permission.POST_NOTIFICATIONS");
            candidates.add("android.permission.READ_MEDIA_IMAGES");
            candidates.add("android.permission.READ_MEDIA_VIDEO");
            candidates.add("android.permission.READ_MEDIA_AUDIO");
            candidates.add("android.permission.NEARBY_WIFI_DEVICES");
        } else {
            candidates.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT <= 29) {
                candidates.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }

        List<String> missing = new ArrayList<String>();
        for (int i = 0; i < candidates.size(); i++) {
            String perm = candidates.get(i);
            try {
                if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                    missing.add(perm);
                }
            } catch (Throwable ignored) {}
        }

        if (!missing.isEmpty()) {
            tvSplashStatus.setText("Requesting required permissions...");
            ActivityCompat.requestPermissions(this, missing.toArray(new String[0]), REQ_SPLASH_PERMS);
        } else {
            checkSpecialPermissionsOrProceed();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SPLASH_PERMS) {
            checkSpecialPermissionsOrProceed();
        }
    }

    private boolean hasOverlayPerm() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
    }

    private boolean hasAllFilesPerm() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    private boolean hasNotificationListenerPerm() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            if (TextUtils.isEmpty(flat)) return false;
            String[] names = flat.split(":");
            for (int i = 0; i < names.length; i++) {
                ComponentName cn = ComponentName.unflattenFromString(names[i]);
                if (cn != null && getPackageName().equals(cn.getPackageName())) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean hasAccessibilityPerm() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(enabled)) return false;
            return enabled.contains(getPackageName() + "/");
        } catch (Throwable ignored) {}
        return false;
    }

    private void checkSpecialPermissionsOrProceed() {
        if (hasOverlayPerm() && hasAllFilesPerm()) {
            proceedNext();
        } else {
            showAllSpecialPermissionsDialog();
        }
    }

    /**
     * Sleek centered animated Special Permissions Hub card (Light & Dark synced).
     */
    private void showAllSpecialPermissionsDialog() {
        if (isFinishing() || isDestroyed()) return;
        if (specialPermDialog != null && specialPermDialog.isShowing()) {
            refreshSpecialPermBadges();
            return;
        }

        boolean dark = isDarkMode();
        int surface = dark ? Color.parseColor("#0D1730") : Color.parseColor("#FFFFFF");
        int cardBg = dark ? Color.parseColor("#132244") : Color.parseColor("#F5F8FF");
        int stroke = dark ? Color.parseColor("#263F6E") : Color.parseColor("#D5E0F2");
        int textPri = dark ? Color.parseColor("#F5F9FF") : Color.parseColor("#0F1A2E");
        int textSec = dark ? Color.parseColor("#9DB4D6") : Color.parseColor("#4D5E7C");
        int primaryBg = dark ? Color.parseColor("#5DA9FF") : Color.parseColor("#2563EB");
        int primaryTxt = dark ? Color.parseColor("#040B1A") : Color.WHITE;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(surface);
        rootBg.setCornerRadius(dp(26));
        rootBg.setStroke(dp(1), stroke);
        root.setBackground(rootBg);
        root.setPadding(dp(20), dp(22), dp(20), dp(18));

        TextView title = new TextView(this);
        title.setText("App Permissions");
        title.setTextColor(textPri);
        title.setTextSize(19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Enable these permissions so Liya Baby can work properly:");
        sub.setTextColor(textSec);
        sub.setTextSize(12.8f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(14);
        root.addView(sub, subLp);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);

        badgeOverlay = addSpecialPermRow(list, cardBg, stroke, textPri, textSec,
                "Floating Orb (Overlay)", "Keep the floating orb active outside the app",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openOverlaySettings(); }
                });

        badgeAllFiles = addSpecialPermRow(list, cardBg, stroke, textPri, textSec,
                "All Files Access", "Access files and local media when needed",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openAllFilesSettings(); }
                });

        badgeNotif = addSpecialPermRow(list, cardBg, stroke, textPri, textSec,
                "Notification Access (Optional)", "Read and reply to notifications by voice",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openSafeSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS); }
                });

        badgeAccess = addSpecialPermRow(list, cardBg, stroke, textPri, textSec,
                "Accessibility Control (Optional)", "Allow hands-free screen navigation by voice",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openSafeSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS); }
                });

        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView btnContinue = new TextView(this);
        btnContinue.setText("Continue to Liya Baby");
        btnContinue.setTextColor(primaryTxt);
        btnContinue.setTextSize(14.5f);
        btnContinue.setTypeface(Typeface.DEFAULT_BOLD);
        btnContinue.setGravity(Gravity.CENTER);
        btnContinue.setClickable(true);
        btnContinue.setFocusable(true);
        btnContinue.setBackground(makeRippleRoundRect(primaryBg, 0, 0, dp(24)));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        cLp.topMargin = dp(14);
        root.addView(btnContinue, cLp);

        specialPermDialog = new Dialog(this);
        specialPermDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        specialPermDialog.setContentView(root);
        specialPermDialog.setCancelable(false);
        Window w = specialPermDialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.round(getResources().getDisplayMetrics().widthPixels * 0.90f);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setWindowAnimations(R.style.CosmicScaleDialogAnim);
        }

        btnContinue.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                specialPermDialog.dismiss();
                proceedNext();
            }
        });

        refreshSpecialPermBadges();
        specialPermDialog.show();
    }

    private TextView addSpecialPermRow(LinearLayout parent, int cardBg, int stroke, int textPri, int textSec,
                                       String title, String subtitle, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(11), dp(12), dp(11));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(makeRippleRoundRect(cardBg, stroke, dp(1), dp(15)));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(9);
        row.setLayoutParams(rlp);
        row.setOnClickListener(onClick);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvT = new TextView(this);
        tvT.setText(title);
        tvT.setTextColor(textPri);
        tvT.setTextSize(13.8f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(tvT);

        TextView tvS = new TextView(this);
        tvS.setText(subtitle);
        tvS.setTextColor(textSec);
        tvS.setTextSize(11.5f);
        col.addView(tvS);
        row.addView(col);

        TextView badge = new TextView(this);
        badge.setTextSize(11f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.leftMargin = dp(8);
        row.addView(badge, bLp);

        parent.addView(row);
        return badge;
    }

    private void refreshSpecialPermBadges() {
        updateBadge(badgeOverlay, hasOverlayPerm());
        updateBadge(badgeAllFiles, hasAllFilesPerm());
        updateBadge(badgeNotif, hasNotificationListenerPerm());
        updateBadge(badgeAccess, hasAccessibilityPerm());
    }

    private void updateBadge(TextView badge, boolean granted) {
        if (badge == null) return;
        boolean dark = isDarkMode();
        badge.setText(granted ? "ON" : "Allow");
        GradientDrawable bg = new GradientDrawable();
        if (granted) {
            badge.setTextColor(dark ? Color.parseColor("#00F5A0") : Color.parseColor("#047857"));
            bg.setColor(dark ? Color.parseColor("#0E3228") : Color.parseColor("#DCFCE7"));
        } else {
            badge.setTextColor(dark ? Color.parseColor("#7CC4FF") : Color.parseColor("#1D4ED8"));
            bg.setColor(dark ? Color.parseColor("#162C54") : Color.parseColor("#DBEAFE"));
        }
        bg.setCornerRadius(dp(10));
        badge.setBackground(bg);
    }

    private void openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, REQ_SPECIAL_PERM);
            } catch (Exception ignored) {}
        }
    }

    private void openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, REQ_SPECIAL_PERM);
            } catch (Exception e) {
                openSafeSettings(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
            }
        }
    }

    private void openSafeSettings(String action) {
        try {
            startActivityForResult(new Intent(action), REQ_SPECIAL_PERM);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (specialPermDialog != null && specialPermDialog.isShowing()) {
            refreshSpecialPermBadges();
            if (hasOverlayPerm() && hasAllFilesPerm()) {
                specialPermDialog.dismiss();
                proceedNext();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SPECIAL_PERM && specialPermDialog != null && specialPermDialog.isShowing()) {
            refreshSpecialPermBadges();
            if (hasOverlayPerm() && hasAllFilesPerm()) {
                specialPermDialog.dismiss();
                proceedNext();
            }
        }
    }

    private void proceedNext() {
        if (navigated) return;
        navigated = true;
        if (tvSplashStatus != null) tvSplashStatus.setText("Getting ready...");
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                try {
                    boolean fbReady = LiyaCrashHelper.ensureFirebaseInitialized(MainActivity.this);
                    boolean loggedIn = false;
                    if (fbReady) {
                        loggedIn = FirebaseAuth.getInstance().getCurrentUser() != null;
                    }
                    Intent next = new Intent(MainActivity.this, loggedIn ? SplashActivity.class : AuthActivity.class);
                    startActivity(next);
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                    finish();
                } catch (Throwable t) {
                    String trace = LiyaCrashHelper.stackTraceToString(t);
                    LiyaCrashHelper.saveCrash(MainActivity.this, "MainActivity.proceedNext error:\n" + trace);
                    LiyaCrashHelper.showErrorScreen(MainActivity.this, "Launch Error", trace, new Runnable() {
                        @Override
                        public void run() {
                            navigated = false;
                            recreate();
                        }
                    });
                }
            }
        }, 420L);
    }

    private android.graphics.drawable.Drawable makeRippleRoundRect(int fill, int stroke, int strokePx, float radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fill);
        content.setCornerRadius(radiusPx);
        if (strokePx > 0 && stroke != 0) content.setStroke(strokePx, stroke);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(radiusPx);
            return new RippleDrawable(ColorStateList.valueOf(
                    isDarkMode() ? Color.parseColor("#335DA9FF") : Color.parseColor("#222563EB")),
                    content, mask);
        }
        return content;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        if (pillPulseAnim != null) {
            pillPulseAnim.cancel();
            pillPulseAnim = null;
        }
        if (splashDrawView != null) {
            splashDrawView.stopAnimations();
        }
        if (specialPermDialog != null && specialPermDialog.isShowing()) {
            try { specialPermDialog.dismiss(); } catch (Exception ignored) {}
        }
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
