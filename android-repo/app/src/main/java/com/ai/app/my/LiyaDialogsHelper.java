package com.ai.app.my;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class LiyaDialogsHelper {

    public static final String PREFS_NAME = "liya_baby_prefs";
    public static final String KEY_PHOTO_URL = "last_google_photo_url";
    public static final String KEY_LANG_STYLE = "pref_lang_style";
    public static final String KEY_VOICE_AUTO_REPLY = "pref_voice_auto_reply";
    public static final String KEY_AI_PERSONALITY = "pref_ai_personality";
    public static final String KEY_APPEARANCE_MODE = "pref_appearance_mode";
    public static final String KEY_PENDING_REOPEN_SETTINGS = "pending_reopen_settings";

    private static final HashMap<String, Bitmap> AVATAR_CACHE = new HashMap<String, Bitmap>();
    private static final Handler MAIN_UI = new Handler(Looper.getMainLooper());

    public static class CosmicDialogRef {
        public Dialog dialog;
        public LinearLayout body;
        public TextView primaryBtn;
        public TextView cancelBtn;
    }

    public static class InboxReportItem {
        public String id, senderName, senderEmail, message, category;
        public long timestamp;
        public boolean read;

        public InboxReportItem(String id, String senderName, String senderEmail,
                               String message, String category, long timestamp, boolean read) {
            this.id = id;
            this.senderName = senderName;
            this.senderEmail = senderEmail;
            this.message = message;
            this.category = category;
            this.timestamp = timestamp;
            this.read = read;
        }
    }

    public interface AccountCardListener {
        void onOpenCustomApiKey();
        void onSignOutOrSwitch();
    }

    public interface CustomApiKeyListener {
        void onSaveKey(String key);
        void onSwitchToDefault();
    }

    public interface CallPermissionListener {
        void onInitiateCall(String number);
        void onOpenTelegram();
    }

    public interface InboxListener {
        void onMarkRead(InboxReportItem item);
        void onDeleteReport(InboxReportItem item);
    }

    public interface PromptListener {
        void onPromptSelected(String promptText);
    }

    public interface AttachmentPickerListener {
        void onPickCamera();
        void onPickPhotos();
        void onPickFiles();
    }

    public interface MemoryListener {
        void onDeleteMemory(String node, String key);
        void onSaveNote(String text);
    }

    public interface ModelVoiceListener {
        void onModelSelected(String model);
        void onVoiceSelected(String voice);
    }

    public interface SettingsListener {
        void onOpenNexFileHub();
        void onRequestPermissions();
        void onOpenCustomApiKey();
        void onOpenAccountCard();
        void onContactSayem();
        void onFloatingOrbClick();
        void onClearLocalCache();
    }

    public interface ChatActionListener {
        void onRename(String newTitle);
        void onConfirmDelete();
    }

    public interface UserMsgActionListener {
        void onEditInPrompt(String text);
    }

    public static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    private static void copyTextSafe(Context ctx, String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text != null ? text : ""));
            }
        } catch (Exception ignored) {}
    }

    public static boolean isDarkMode(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String mode = sp.getString(KEY_APPEARANCE_MODE, "system");
            if ("dark".equals(mode)) return true;
            if ("light".equals(mode)) return false;
            int mask = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mask == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void applySavedAppearanceMode(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String mode = sp.getString(KEY_APPEARANCE_MODE, "system");
            int target = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
            if ("dark".equals(mode)) target = AppCompatDelegate.MODE_NIGHT_YES;
            else if ("light".equals(mode)) target = AppCompatDelegate.MODE_NIGHT_NO;
            if (AppCompatDelegate.getDefaultNightMode() != target) {
                AppCompatDelegate.setDefaultNightMode(target);
            }
        } catch (Throwable ignored) {}
    }

    public static String getLangStyleLabel(String code) {
        if ("english".equals(code)) return "English";
        if ("banglish".equals(code)) return "Banglish";
        return "Bangla";
    }

    public static String getPersonalityLabel(String code) {
        if ("professional".equals(code)) return "Professional";
        if ("cute".equals(code)) return "Cute Companion";
        if ("study".equals(code)) return "Study Helper";
        return "Friendly";
    }

    public static String getAppearanceLabel(String code) {
        if ("light".equals(code)) return "Light";
        if ("dark".equals(code)) return "Dark";
        return "System";
    }

    public static String buildPreferencesPromptInstruction(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String lang = sp.getString(KEY_LANG_STYLE, "bangla");
            String persona = sp.getString(KEY_AI_PERSONALITY, "friendly");
            StringBuilder sb = new StringBuilder();
            sb.append("USER PREFERENCES (STRICTLY FOLLOW):\n");
            if ("english".equals(lang)) {
                sb.append("- RESPONSE LANGUAGE: Always reply in natural, clear English unless user explicitly asks to translate.\n");
            } else if ("banglish".equals(lang)) {
                sb.append("- RESPONSE LANGUAGE: Always reply in natural Banglish (Bengali written in English letters, e.g., 'Kemon acho? Ami help korte pari.').\n");
            } else {
                sb.append("- RESPONSE LANGUAGE: Prefer natural, warm Bengali (বাংলা লিপি) for replies.\n");
            }
            if ("professional".equals(persona)) {
                sb.append("- PERSONALITY MODE: Professional — be clear, thorough, structured, and respectful like an executive assistant.\n\n");
            } else if ("cute".equals(persona)) {
                sb.append("- PERSONALITY MODE: Cute Companion — be sweet, playful, caring, expressive, and affectionate like a close friend.\n\n");
            } else if ("study".equals(persona)) {
                sb.append("- PERSONALITY MODE: Study Helper — explain concepts clearly step-by-step like a patient, encouraging tutor with examples.\n\n");
            } else {
                sb.append("- PERSONALITY MODE: Friendly — be warm, natural, helpful, and conversational.\n\n");
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static String getEffectivePhotoUrl(Context ctx) {
        String url = "";
        try {
            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u != null && u.getPhotoUrl() != null) {
                url = u.getPhotoUrl().toString();
            }
        } catch (Throwable ignored) {}
        if (url == null || url.trim().isEmpty()) {
            try {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                url = sp.getString(KEY_PHOTO_URL, "");
            } catch (Throwable ignored) {}
        }
        if (url != null && url.contains("googleusercontent.com") && url.contains("=s96-c")) {
            url = url.replace("=s96-c", "=s256-c");
        }
        return url != null ? url.trim() : "";
    }

    private static Bitmap cropCircleBitmap(Bitmap srcBmp) {
        int size = Math.min(srcBmp.getWidth(), srcBmp.getHeight());
        if (size <= 0) return srcBmp;
        int x = (srcBmp.getWidth() - size) / 2;
        int y = (srcBmp.getHeight() - size) / 2;
        Bitmap squared = Bitmap.createBitmap(srcBmp, x, y, size, size);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(squared, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        float r = size / 2f;
        canvas.drawCircle(r, r, r, paint);
        if (squared != srcBmp) {
            squared.recycle();
        }
        return out;
    }

    public static void applyCircularAvatarToTextView(final TextView tv, final String photoUrl, final String fallbackInitial) {
        if (tv == null) return;
        if (photoUrl == null || photoUrl.trim().isEmpty()) return;
        final String key = photoUrl.trim();
        Bitmap cached = AVATAR_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            tv.setText("");
            tv.setBackground(new BitmapDrawable(tv.getResources(), cached));
            return;
        }
        tv.setTag(key);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap result = null;
                HttpURLConnection conn = null;
                InputStream is = null;
                try {
                    URL u = new URL(key);
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setConnectTimeout(6000);
                    conn.setReadTimeout(6000);
                    conn.setDoInput(true);
                    conn.connect();
                    if (conn.getResponseCode() == 200) {
                        is = conn.getInputStream();
                        Bitmap raw = BitmapFactory.decodeStream(is);
                        if (raw != null) {
                            result = cropCircleBitmap(raw);
                            if (result != raw) raw.recycle();
                            synchronized (AVATAR_CACHE) {
                                AVATAR_CACHE.put(key, result);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { if (is != null) is.close(); } catch (Throwable ignored) {}
                    try { if (conn != null) conn.disconnect(); } catch (Throwable ignored) {}
                }
                final Bitmap finalBmp = result;
                MAIN_UI.post(new Runnable() {
                    @Override
                    public void run() {
                        if (finalBmp != null && !finalBmp.isRecycled() && key.equals(tv.getTag())) {
                            tv.setText("");
                            tv.setBackground(new BitmapDrawable(tv.getResources(), finalBmp));
                        } else if (tv.getText() == null || tv.getText().length() == 0) {
                            tv.setText(fallbackInitial != null && !fallbackInitial.isEmpty() ? fallbackInitial : "U");
                        }
                    }
                });
            }
        }).start();
    }

    public static Dialog buildBottomSheetDialog(Context ctx, View view, boolean cancelable) {
        // Upgraded to sleek centered floating card instead of repetitive bottom sheets
        return buildCenteredCardDialog(ctx, view, cancelable);
    }

    public static Dialog buildCenteredCardDialog(Context ctx, View view, boolean cancelable) {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(view);
        d.setCancelable(cancelable);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
            int cardW = Math.min(screenW - dp(ctx, 32), dp(ctx, 430));
            w.setLayout(cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setDimAmount(0.62f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setWindowAnimations(R.style.CosmicScaleDialogAnim);
        }
        return d;
    }

    public static Dialog buildFullScreenDialog(Context ctx, View view, boolean cancelable) {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(view);
        d.setCancelable(cancelable);
        Window w = d.getWindow();
        if (w != null) {
            boolean dark = isDarkMode(ctx);
            w.setBackgroundDrawable(new ColorDrawable(dark ? Color.parseColor("#050A18") : Color.parseColor("#F4F7FC")));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.TOP);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setWindowAnimations(R.style.CosmicScaleDialogAnim);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                int barColor = dark ? Color.parseColor("#060C1E") : Color.parseColor("#F4F7FC");
                w.setStatusBarColor(barColor);
                w.setNavigationBarColor(dark ? Color.parseColor("#050A18") : Color.parseColor("#F4F7FC"));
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
        }
        return d;
    }

    public static CosmicDialogRef inflateCosmicDialog(Context ctx, int iconRes, String title,
                                                      @Nullable String subtitle,
                                                      @Nullable String infoCardText,
                                                      String cancelLabel) {
        boolean dark = isDarkMode(ctx);
        View root = LayoutInflater.from(ctx).inflate(R.layout.dialog_cosmic_menu, null);

        // Convert inflated bottom-sheet layout into a sleek centered floating glass card (Day/Night synced!)
        if (root instanceof LinearLayout) {
            LinearLayout rootLl = (LinearLayout) root;
            if (rootLl.getChildCount() > 0) {
                View first = rootLl.getChildAt(0);
                if (first.getClass() == View.class) {
                    first.setVisibility(View.GONE); // hide bottom-sheet drag handle
                }
            }
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(Color.parseColor(dark ? "#0B1328" : "#FFFFFF"));
            cardBg.setCornerRadius(dp(ctx, 26));
            cardBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#243C66" : "#D5E0F2"));
            rootLl.setBackground(cardBg);
            rootLl.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 20));
        }

        ImageView ivIcon = root.findViewById(R.id.ivDialogHeaderIcon);
        TextView tvTitle = root.findViewById(R.id.tvDialogTitle);
        TextView tvSub = root.findViewById(R.id.tvDialogSubtitle);
        TextView tvInfo = root.findViewById(R.id.tvDialogInfoCard);
        ScrollView scroll = root.findViewById(R.id.dialogScroll);
        LinearLayout body = root.findViewById(R.id.dialogBodyContainer);
        TextView btnPrimary = root.findViewById(R.id.btnDialogPrimary);
        TextView btnCancel = root.findViewById(R.id.btnDialogCancel);

        // Theme header icon badge, divider, info card & buttons for Day/Night consistency
        if (ivIcon != null) {
            ivIcon.setImageResource(iconRes);
            ivIcon.setColorFilter(Color.parseColor(dark ? "#7CC4FF" : "#2563EB"));
            if (ivIcon.getParent() instanceof FrameLayout) {
                GradientDrawable badgeBg = new GradientDrawable();
                badgeBg.setColor(Color.parseColor(dark ? "#15284A" : "#E0ECFF"));
                badgeBg.setCornerRadius(dp(ctx, 13));
                ((View) ivIcon.getParent()).setBackground(badgeBg);
            }
        }
        tvTitle.setText(title != null ? title : "");
        tvTitle.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));

        if (subtitle != null && !subtitle.trim().isEmpty()) {
            tvSub.setText(subtitle);
            tvSub.setTextColor(Color.parseColor(dark ? "#8EA4C8" : "#64748B"));
            tvSub.setVisibility(View.VISIBLE);
        } else {
            tvSub.setVisibility(View.GONE);
        }

        // Theme thin divider directly inside root if present
        if (root instanceof LinearLayout) {
            LinearLayout rootLl = (LinearLayout) root;
            for (int i = 0; i < rootLl.getChildCount(); i++) {
                View ch = rootLl.getChildAt(i);
                if (ch.getClass() == View.class && ch.getVisibility() == View.VISIBLE) {
                    ch.setBackgroundColor(Color.parseColor(dark ? "#1E3557" : "#E2E8F0"));
                }
            }
        }

        if (infoCardText != null && !infoCardText.trim().isEmpty()) {
            tvInfo.setText(infoCardText);
            tvInfo.setTextColor(Color.parseColor(dark ? "#DCE8FA" : "#334155"));
            GradientDrawable infoBg = new GradientDrawable();
            infoBg.setColor(Color.parseColor(dark ? "#111E3A" : "#F1F5F9"));
            infoBg.setCornerRadius(dp(ctx, 14));
            infoBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#1F355C" : "#DCE5F2"));
            tvInfo.setBackground(infoBg);
            tvInfo.setVisibility(View.VISIBLE);
        } else {
            tvInfo.setVisibility(View.GONE);
        }

        if (btnPrimary != null) {
            GradientDrawable pBg = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    dark
                            ? new int[]{Color.parseColor("#38BDF8"), Color.parseColor("#00F5A0")}
                            : new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
            );
            pBg.setCornerRadius(dp(ctx, 24));
            btnPrimary.setBackground(pBg);
            btnPrimary.setTextColor(dark ? Color.parseColor("#041022") : Color.WHITE);
        }

        btnCancel.setText(cancelLabel != null ? cancelLabel : "Close");
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(Color.parseColor(dark ? "#132240" : "#F1F5F9"));
        cBg.setCornerRadius(dp(ctx, 16));
        cBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#223A63" : "#D8E2F0"));
        btnCancel.setBackground(cBg);
        btnCancel.setTextColor(Color.parseColor(dark ? "#CBD8F0" : "#334155"));

        final int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.54f);
        if (scroll != null) {
            ViewGroup.LayoutParams lp = scroll.getLayoutParams();
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            scroll.setLayoutParams(lp);
            scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                    if (v.getHeight() > maxH) {
                        ViewGroup.LayoutParams p = v.getLayoutParams();
                        if (p.height != maxH) {
                            p.height = maxH;
                            v.setLayoutParams(p);
                        }
                    }
                }
            });
        }

        CosmicDialogRef ref = new CosmicDialogRef();
        ref.dialog = buildCenteredCardDialog(ctx, root, true);
        ref.body = body;
        ref.primaryBtn = btnPrimary;
        ref.cancelBtn = btnCancel;
        return ref;
    }

    public static void addStyledOptionCard(Context ctx, LinearLayout parent, int iconRes, String badgeBgHex,
                                           String title, @Nullable String subtitle, View.OnClickListener listener) {
        boolean dark = isDarkMode(ctx);
        View card = LayoutInflater.from(ctx).inflate(R.layout.item_dialog_option, parent, false);

        // Theme card surface for Day/Night
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor(dark ? "#111E3A" : "#F8FAFC"));
        cardBg.setCornerRadius(dp(ctx, 15));
        cardBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#20365D" : "#E2E8F0"));
        if (Build.VERSION.SDK_INT >= 21) {
            card.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(Color.parseColor("#2438BDF8")), cardBg, null));
        } else {
            card.setBackground(cardBg);
        }

        FrameLayout badge = card.findViewById(R.id.optionIconBadge);
        ImageView iv = card.findViewById(R.id.ivOptionIcon);
        TextView tvTitle = card.findViewById(R.id.tvOptionTitle);
        TextView tvSub = card.findViewById(R.id.tvOptionSubtitle);
        iv.setImageResource(iconRes);
        if (badgeBgHex != null) {
            try {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(dark ? badgeBgHex : "#E0ECFF"));
                bg.setCornerRadius(dp(ctx, 12));
                badge.setBackground(bg);
                if (!dark) iv.setColorFilter(Color.parseColor("#2563EB"));
            } catch (Exception ignored) {}
        }
        tvTitle.setText(title != null ? title : "");
        tvTitle.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            tvSub.setText(subtitle);
            tvSub.setTextColor(Color.parseColor(dark ? "#8EA4C8" : "#64748B"));
            tvSub.setVisibility(View.VISIBLE);
        } else {
            tvSub.setVisibility(View.GONE);
        }
        card.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 8);
        parent.addView(card, lp);
    }

    public static EditText createStyledAuthInput(Context ctx, String hint, int inputType) {
        boolean dark = isDarkMode(ctx);
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setInputType(inputType);
        et.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        et.setHintTextColor(Color.parseColor(dark ? "#6E86AC" : "#94A3B8"));
        et.setTextSize(14.5f);
        et.setSingleLine(true);
        et.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#0F1C38" : "#F8FAFC"));
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#284472" : "#CBD5E1"));
        et.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 10);
        et.setLayoutParams(lp);
        return et;
    }

    public static void addSectionHeader(Context ctx, LinearLayout parent, String title) {
        boolean dark = isDarkMode(ctx);
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextColor(Color.parseColor(dark ? "#00F5A0" : "#2563EB"));
        tv.setTextSize(11.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(ctx, 2), dp(ctx, 8), 0, dp(ctx, 6));
        parent.addView(tv);
    }

    public static void addMutedEmptyHint(Context ctx, LinearLayout parent, String msg) {
        boolean dark = isDarkMode(ctx);
        TextView tv = new TextView(ctx);
        tv.setText(msg);
        tv.setTextColor(Color.parseColor(dark ? "#7C93B8" : "#64748B"));
        tv.setTextSize(12.5f);
        tv.setPadding(dp(ctx, 4), 0, 0, dp(ctx, 8));
        parent.addView(tv);
    }

    public static void showAccountCardSheet(Context ctx, String fullName, String firstName,
                                            String email, boolean isSayem, boolean customEnabled,
                                            final AccountCardListener listener) {
        boolean dark = isDarkMode(ctx);
        View root = LayoutInflater.from(ctx).inflate(R.layout.dialog_account_card, null);
        ImageView btnClose = root.findViewById(R.id.btnCardClose);
        TextView tvAvatar = root.findViewById(R.id.tvCardAvatar);
        TextView tvName = root.findViewById(R.id.tvCardName);
        TextView tvEmail = root.findViewById(R.id.tvCardEmail);
        TextView btnApi = root.findViewById(R.id.btnCardAction1);
        TextView btnSwitch = root.findViewById(R.id.btnCardAction2);
        TextView btnSignOut = root.findViewById(R.id.btnCardAction3);

        String safeFirst = firstName != null ? firstName.trim() : "";
        String safeFull = fullName != null ? fullName.trim() : "";
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor(isSayem ? "#7E22CE" : "#2563EB"));
        tvAvatar.setBackground(circle);
        String acctInitial = safeFirst.isEmpty() ? "U" : safeFirst.substring(0, 1).toUpperCase(Locale.ROOT);
        tvAvatar.setText(acctInitial);
        applyCircularAvatarToTextView(tvAvatar, getEffectivePhotoUrl(ctx), acctInitial);

        tvName.setText(safeFull.isEmpty() ? "Friend" : safeFull);
        tvName.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#1F1F1F"));
        tvEmail.setText(email != null ? email : "");
        tvEmail.setTextColor(Color.parseColor(dark ? "#8EA4C8" : "#444746"));

        // Theme header title & footer caption inside dialog_account_card
        if (root instanceof LinearLayout) {
            LinearLayout rll = (LinearLayout) root;
            if (rll.getChildCount() > 0 && rll.getChildAt(0) instanceof ViewGroup) {
                ViewGroup topRel = (ViewGroup) rll.getChildAt(0);
                for (int i = 0; i < topRel.getChildCount(); i++) {
                    View c = topRel.getChildAt(i);
                    if (c instanceof TextView) {
                        ((TextView) c).setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#1F1F1F"));
                    }
                }
            }
            if (rll.getChildCount() > 0) {
                View last = rll.getChildAt(rll.getChildCount() - 1);
                if (last instanceof TextView) {
                    ((TextView) last).setTextColor(Color.parseColor(dark ? "#6E86AC" : "#64748B"));
                }
            }
        }
        if (btnClose != null) {
            btnClose.setColorFilter(Color.parseColor(dark ? "#94A3B8" : "#475569"));
        }

        GradientDrawable pillBg1 = new GradientDrawable();
        pillBg1.setColor(Color.parseColor(dark ? "#132242" : "#F8FAFC"));
        pillBg1.setCornerRadius(dp(ctx, 24));
        pillBg1.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#26406E" : "#CBD5E1"));

        GradientDrawable pillBg2 = new GradientDrawable();
        pillBg2.setColor(Color.parseColor(dark ? "#132242" : "#F8FAFC"));
        pillBg2.setCornerRadius(dp(ctx, 24));
        pillBg2.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#26406E" : "#CBD5E1"));

        GradientDrawable pillBg3 = new GradientDrawable();
        pillBg3.setColor(Color.parseColor(dark ? "#2C1622" : "#FFF1F2"));
        pillBg3.setCornerRadius(dp(ctx, 24));
        pillBg3.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#5E253D" : "#FECDD3"));

        btnApi.setText(customEnabled ? "My API Key (Active)" : "Use My Own API Key");
        btnApi.setBackground(pillBg1);
        btnApi.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#1F1F1F"));

        btnSwitch.setText("Switch account");
        btnSwitch.setBackground(pillBg2);
        btnSwitch.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#1F1F1F"));

        btnSignOut.setText("Sign out");
        btnSignOut.setBackground(pillBg3);
        btnSignOut.setTextColor(Color.parseColor(dark ? "#FB7185" : "#BE123C"));

        GradientDrawable acctBg = new GradientDrawable();
        acctBg.setColor(Color.parseColor(dark ? "#0B1328" : "#FFFFFF"));
        acctBg.setCornerRadius(dp(ctx, 28));
        acctBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#243C66" : "#D5E0F2"));
        root.setBackground(acctBg);
        root.setPadding(dp(ctx, 22), dp(ctx, 20), dp(ctx, 22), dp(ctx, 22));

        final Dialog sheet = buildCenteredCardDialog(ctx, root, true);
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sheet.dismiss(); }
        });
        btnApi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sheet.dismiss();
                if (listener != null) listener.onOpenCustomApiKey();
            }
        });
        View.OnClickListener signOutClick = new View.OnClickListener() {
            @Override public void onClick(View v) {
                sheet.dismiss();
                if (listener != null) listener.onSignOutOrSwitch();
            }
        };
        btnSwitch.setOnClickListener(signOutClick);
        btnSignOut.setOnClickListener(signOutClick);
        sheet.show();
    }

    public static void showCustomApiKeySheet(final Context ctx, boolean currentlyUsing,
                                             String savedKey, final CustomApiKeyListener listener) {
        final boolean dark = isDarkMode(ctx);
        String safeKey = savedKey != null ? savedKey : "";
        CosmicDialogRef ref = inflateCosmicDialog(
                ctx, R.drawable.ic_key_pro, "My Gemini API Key",
                "Use your own personal Gemini API Key anytime",
                "Status: " + (currentlyUsing && !safeKey.isEmpty() ? "Custom API Key active" : "Using default app Key"),
                "Cancel"
        );
        final EditText etKey = createStyledAuthInput(ctx, "AIzaSy... (Paste your Gemini API Key)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etKey.setText(safeKey);
        etKey.setSelection(safeKey.length());
        ref.body.addView(etKey);

        final boolean[] visible = new boolean[]{false};
        final TextView btnToggleEye = new TextView(ctx);
        btnToggleEye.setText("Show Key");
        btnToggleEye.setTextSize(12f);
        btnToggleEye.setTypeface(Typeface.DEFAULT_BOLD);
        btnToggleEye.setTextColor(Color.parseColor(dark ? "#7CC4FF" : "#2563EB"));
        btnToggleEye.setPadding(dp(ctx, 4), dp(ctx, 2), dp(ctx, 4), dp(ctx, 10));
        btnToggleEye.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                visible[0] = !visible[0];
                int sel = etKey.getSelectionStart();
                if (visible[0]) {
                    etKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                    btnToggleEye.setText("Hide Key");
                } else {
                    etKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    btnToggleEye.setText("Show Key");
                }
                if (sel >= 0 && sel <= etKey.length()) etKey.setSelection(sel);
            }
        });
        ref.body.addView(btnToggleEye);

        final Dialog dialog = ref.dialog;
        ref.primaryBtn.setVisibility(View.VISIBLE);
        ref.primaryBtn.setText("Save & Enable My Key");
        ref.primaryBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String k = etKey.getText().toString().trim();
                if (k.length() < 15) {
                    Toast.makeText(ctx, "Please enter a valid Gemini API Key", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (listener != null) listener.onSaveKey(k);
                dialog.dismiss();
            }
        });
        if (currentlyUsing) {
            addStyledOptionCard(ctx, ref.body, R.drawable.ic_power_pro, "#2E151C",
                    "Switch Back to App Default Key", "Use the app's default API Key", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (listener != null) listener.onSwitchToDefault();
                            dialog.dismiss();
                        }
                    });
        }
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showCallPermissionSheet(Context ctx, String rawNumber, String rawLabel,
                                               String ownerPhone, String ownerTelegram,
                                               final CallPermissionListener listener) {
        final String targetNumber = (rawNumber != null && !rawNumber.trim().isEmpty()) ? rawNumber.trim() : ownerPhone;
        final String displayLabel = (rawLabel != null && !rawLabel.trim().isEmpty()) ? rawLabel.trim() : targetNumber;
        final boolean isSayemTarget = (ownerPhone != null && ownerPhone.equals(targetNumber))
                || displayLabel.toLowerCase(Locale.ROOT).contains("sayem");

        CosmicDialogRef ref = inflateCosmicDialog(
                ctx, R.drawable.ic_phone_pro,
                isSayemTarget ? "Call Sayem?" : "Place Phone Call?",
                displayLabel + " • " + targetNumber,
                isSayemTarget
                        ? "You can call Md Sayem Islam directly or reach out on Telegram (" + ownerTelegram + ")."
                        : "Are you sure you want to call " + targetNumber + "?",
                "Cancel"
        );
        final Dialog dialog = ref.dialog;
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_phone_pro, "#102822",
                "Yes, Call (" + targetNumber + ")", "Starts a direct phone call", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        if (listener != null) listener.onInitiateCall(targetNumber);
                    }
                });

        if (isSayemTarget) {
            addStyledOptionCard(ctx, ref.body, R.drawable.ic_spark_pro, "#102438",
                    "Message on Telegram (" + ownerTelegram + ")", "Opens Telegram chat directly",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dialog.dismiss();
                            if (listener != null) listener.onOpenTelegram();
                        }
                    });
        }
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showSayemInboxSheet(final Context ctx, List<InboxReportItem> reports, final InboxListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(
                ctx, R.drawable.ic_inbox_pro, "User Inbox for Sayem",
                reports.size() + " message(s) / app request(s)",
                null, "Close"
        );
        final Dialog dialog = ref.dialog;
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM • hh:mm a", Locale.getDefault());
        if (reports.isEmpty()) {
            addMutedEmptyHint(ctx, ref.body, "No messages left for Sayem yet.");
        } else {
            for (final InboxReportItem r : reports) {
                String timeStr = r.timestamp > 0 ? sdf.format(new Date(r.timestamp)) : "";
                String statePrefix = r.read ? "Read" : "● NEW";
                String snippet = r.message != null && r.message.length() > 48 ? r.message.substring(0, 48) + "..." : (r.message != null ? r.message : "");
                String title = (r.senderName != null && !r.senderName.isEmpty() ? r.senderName : "User") + ": " + snippet;
                String sub = statePrefix + (timeStr.isEmpty() ? "" : " • " + timeStr) + (r.senderEmail != null && !r.senderEmail.isEmpty() ? "\n" + r.senderEmail : "");
                addStyledOptionCard(ctx, ref.body, R.drawable.ic_user_pro, r.read ? "#172742" : "#10324D",
                        title, sub,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                dialog.dismiss();
                                showInboxDetailSheet(ctx, r, listener);
                            }
                        });
            }
        }
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showInboxDetailSheet(final Context ctx, final InboxReportItem r, final InboxListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_inbox_pro, r.senderName, r.senderEmail, r.message, "Close");
        final Dialog d = ref.dialog;
        if (!r.read && listener != null) listener.onMarkRead(r);

        addStyledOptionCard(ctx, ref.body, R.drawable.ic_spark_pro, "#102438",
                "Copy Message & Email", "Copy to clipboard", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        copyTextSafe(ctx, "Inbox", r.senderName + " (" + r.senderEmail + "): " + r.message);
                        Toast.makeText(ctx, "Copied!", Toast.LENGTH_SHORT).show();
                    }
                });
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_trash_pro, "#2E151C",
                "Delete Report", "Remove from inbox", new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        d.dismiss();
                        if (listener != null) listener.onDeleteReport(r);
                        Toast.makeText(ctx, "Deleted", Toast.LENGTH_SHORT).show();
                    }
                });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        d.show();
    }

    public static void showQuickPromptsDialog(Context ctx, final PromptListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(
                ctx, R.drawable.ic_spark_pro, "Quick Prompts", "Tap to insert prompt into the input box", null, "Close");
        final Dialog dialog = ref.dialog;
        final String[][] presets = new String[][]{
                {"Open NexFile Manager", "Control files, music & videos", "Open NexFile"},
                {"Play Music & Visualizer", "Audio player and effects control", "Open Audio in NexFile and play the next song"},
                {"Build an Android App", "Create a new app with Sayem", "I want to build an Android app with Sayem. Please tell me the details."},
                {"Contact Developer", "Call or Telegram options", "I want to contact Sayem directly."},
                {"Fix Java / XML Code", "Clean code and bug fixes", "Find and fix the issues in this Java/XML code:\n"},
                {"Translate Text", "Natural & professional translation", "Translate the following text cleanly into English:\n"}
        };
        for (final String[] p : presets) {
            addStyledOptionCard(ctx, ref.body, R.drawable.ic_spark_pro, "#14273E", p[0], p[1], new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dialog.dismiss();
                    if (listener != null) listener.onPromptSelected(p[2]);
                }
            });
        }
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showAttachmentPickerDialog(Context ctx, final AttachmentPickerListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(
                ctx, R.drawable.ic_plus, "Attach to Liya Baby", "Attach up to 6 photos or files", null, "Cancel");
        final Dialog dialog = ref.dialog;
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_camera_pro, "#291E12",
                "Camera (Take Photo)", "Capture and send a photo directly", new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onPickCamera(); }
                });
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_gallery_pro, "#102822",
                "Photos (Multi-Select)", "Choose photos from gallery", new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onPickPhotos(); }
                });
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_file_pro, "#102238",
                "Files (Code / TXT / JSON / PDF)", "Analyze documents or code files", new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onPickFiles(); }
                });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showMemoryVaultDialog(final Context ctx, Map<String, String> facts,
                                             Map<String, String> notes, final MemoryListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(
                ctx, R.drawable.ic_brain, "Long-Term Memory Vault", "Tap any card to delete it", null, "Close");
        final Dialog dialog = ref.dialog;

        int fCount = facts != null ? facts.size() : 0;
        addSectionHeader(ctx, ref.body, "FACTS (" + fCount + ")");
        if (facts == null || facts.isEmpty()) addMutedEmptyHint(ctx, ref.body, "No facts saved yet");
        else for (Map.Entry<String, String> entry : facts.entrySet()) {
            addMemoryCard(ctx, ref.body, entry.getValue(), "facts", entry.getKey(), listener);
        }

        int nCount = notes != null ? notes.size() : 0;
        addSectionHeader(ctx, ref.body, "NOTES (" + nCount + ")");
        if (notes == null || notes.isEmpty()) addMutedEmptyHint(ctx, ref.body, "No notes saved yet");
        else for (Map.Entry<String, String> entry : notes.entrySet()) {
            addMemoryCard(ctx, ref.body, entry.getValue(), "notes", entry.getKey(), listener);
        }

        ref.primaryBtn.setVisibility(View.VISIBLE);
        ref.primaryBtn.setText("+ Add Note");
        ref.primaryBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                showAddNoteDialog(ctx, listener);
            }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    private static void addMemoryCard(final Context ctx, final LinearLayout parent, final String text,
                                      final String node, final String key, final MemoryListener listener) {
        boolean dark = isDarkMode(ctx);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#111E3A" : "#F8FAFC"));
        bg.setCornerRadius(dp(ctx, 14));
        bg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#20365D" : "#E2E8F0"));
        row.setBackground(bg);
        row.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 10), dp(ctx, 12));

        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        tv.setTextSize(13.5f);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout delBtn = new FrameLayout(ctx);
        GradientDrawable delBg = new GradientDrawable();
        delBg.setColor(Color.parseColor(dark ? "#2E1520" : "#FFE4E6"));
        delBg.setCornerRadius(dp(ctx, 10));
        delBtn.setBackground(delBg);
        ImageView ivDel = new ImageView(ctx);
        ivDel.setImageResource(R.drawable.ic_trash_pro);
        ivDel.setColorFilter(Color.parseColor(dark ? "#FB7185" : "#E11D48"));
        delBtn.addView(ivDel, new FrameLayout.LayoutParams(dp(ctx, 17), dp(ctx, 17), Gravity.CENTER));
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CosmicDialogRef confirm = inflateCosmicDialog(ctx, R.drawable.ic_trash_pro, "Delete Memory?",
                        "This cannot be undone", text, "Cancel");
                final Dialog cd = confirm.dialog;
                confirm.primaryBtn.setVisibility(View.VISIBLE);
                confirm.primaryBtn.setText("Delete");
                confirm.primaryBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View vv) {
                        if (listener != null) listener.onDeleteMemory(node, key);
                        cd.dismiss();
                    }
                });
                confirm.cancelBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View vv) { cd.dismiss(); }
                });
                cd.show();
            }
        });
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(ctx, 34), dp(ctx, 34));
        dLp.leftMargin = dp(ctx, 10);
        row.addView(delBtn, dLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 8);
        parent.addView(row, lp);
    }

    public static void showAddNoteDialog(Context ctx, final MemoryListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_edit_pro, "Save to Memory", "Write something for Liya Baby to remember", null, "Cancel");
        final EditText et = createStyledAuthInput(ctx, "Write fact or note...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setSingleLine(false);
        et.setMaxLines(4);
        ref.body.addView(et);
        ref.primaryBtn.setVisibility(View.VISIBLE);
        ref.primaryBtn.setText("Save Note");
        final Dialog dialog = ref.dialog;
        ref.primaryBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String val = et.getText().toString().trim();
                if (!val.isEmpty() && listener != null) {
                    listener.onSaveNote(val);
                    dialog.dismiss();
                }
            }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showCustomizeSheet(final Context ctx, final List<String> availableModels,
                                          final String activeModel, final String liveVoiceName,
                                          final ModelVoiceListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_sliders, "Customize Model & Voice", "Choose your chat model and live voice", null, "Close");
        final Dialog dialog = ref.dialog;
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_spark_pro, "#102822", "Chat Model", "Current: " + activeModel, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                showModelPickerDialog(ctx, availableModels, activeModel, listener);
            }
        });
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_waveform, "#11243E", "Live Voice", "Current: " + liveVoiceName, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                showVoicePickerDialog(ctx, liveVoiceName, listener);
            }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showModelPickerDialog(Context ctx, List<String> models, String activeModel, final ModelVoiceListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_spark_pro, "Select Chat Model", "Choose your preferred Gemini model", null, "Cancel");
        final Dialog dialog = ref.dialog;
        if (models != null) {
            for (final String clean : models) {
                if (clean == null || clean.isEmpty()) continue;
                boolean selected = clean.equals(activeModel);
                addStyledOptionCard(ctx, ref.body, R.drawable.ic_spark_pro, selected ? "#0F3328" : "#111F35",
                        clean, selected ? "Active Model" : "Tap to switch", new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                if (listener != null) listener.onModelSelected(clean);
                                dialog.dismiss();
                            }
                        });
            }
        }
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showVoicePickerDialog(Context ctx, String liveVoiceName, final ModelVoiceListener listener) {
        final String[] voices = new String[]{
                "Vindemiatrix", "Sulafat", "Aoede", "Leda", "Achernar"
        };
        final String[] voiceDescs = new String[]{
                "Gentle, calm & sweet (Default)",
                "Warm, heartfelt & comforting",
                "Breezy, natural & effortless",
                "Youthful & lively",
                "Soft & mild"
        };
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_waveform, "Select Live Voice", "Saved permanently until you change it", null, "Cancel");
        final Dialog dialog = ref.dialog;
        for (int vi = 0; vi < voices.length; vi++) {
            final String vName = voices[vi];
            boolean selected = vName.equals(liveVoiceName);
            addStyledOptionCard(ctx, ref.body, R.drawable.ic_waveform, selected ? "#0F3328" : "#111F35",
                    vName + (selected ? " (Active)" : ""), voiceDescs[vi], new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (listener != null) listener.onVoiceSelected(vName);
                            dialog.dismiss();
                        }
                    });
        }
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static ImageView createCircularAvatarView(Context ctx, int drawableResId, int sizeDp, int borderColor) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int sizePx = Math.max(1, Math.round(sizeDp * d));
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        try {
            android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeResource(ctx.getResources(), drawableResId);
            if (src != null) {
                int minEdge = Math.min(src.getWidth(), src.getHeight());
                int sx = (src.getWidth() - minEdge) / 2;
                int sy = (src.getHeight() - minEdge) / 2;
                android.graphics.Bitmap sq = android.graphics.Bitmap.createBitmap(src, sx, sy, minEdge, minEdge);
                android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(sq, sizePx, sizePx, true);
                android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas canvas = new android.graphics.Canvas(out);
                android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                paint.setShader(new android.graphics.BitmapShader(scaled, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
                float r = sizePx / 2f;
                float stroke = Math.max(2f, 2f * d);
                canvas.drawCircle(r, r, r - stroke, paint);
                android.graphics.Paint borderPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                borderPaint.setStyle(android.graphics.Paint.Style.STROKE);
                borderPaint.setStrokeWidth(stroke);
                borderPaint.setColor(borderColor);
                canvas.drawCircle(r, r, r - (stroke / 2f), borderPaint);
                iv.setImageBitmap(out);
            }
        } catch (Throwable ignored) {}
        return iv;
    }

    public static void showStyledAlert(final Context ctx, String badgeText, String title, String message, String accentHex) {
        if (ctx == null) return;
        try {
            final boolean dark = isDarkMode(ctx);
            final Dialog dialog = new Dialog(ctx);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }
            float d = ctx.getResources().getDisplayMetrics().density;
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(Math.round(24 * d), Math.round(24 * d), Math.round(24 * d), Math.round(22 * d));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor(dark ? "#0D172E" : "#FFFFFF"));
            bg.setCornerRadius(22 * d);
            bg.setStroke(Math.round(1 * d), Color.parseColor(dark ? "#24375C" : "#CBD5E1"));
            card.setBackground(bg);

            int accentColor = Color.parseColor(accentHex != null ? accentHex : "#3B82F6");

            if (badgeText != null && !badgeText.trim().isEmpty()) {
                TextView badge = new TextView(ctx);
                badge.setText(badgeText.trim().toUpperCase(Locale.ROOT));
                badge.setTextSize(10f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(accentColor);
                badge.setPadding(Math.round(12 * d), Math.round(4 * d), Math.round(12 * d), Math.round(4 * d));
                GradientDrawable bBg = new GradientDrawable();
                bBg.setColor(Color.parseColor(dark ? "#172441" : "#EFF6FF"));
                bBg.setCornerRadius(20 * d);
                bBg.setStroke(Math.round(1 * d), accentColor);
                badge.setBackground(bBg);
                card.addView(badge);
            }

            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(title != null ? title : "Notice");
            tvTitle.setTextSize(18f);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            tvTitle.setGravity(Gravity.CENTER);
            tvTitle.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = Math.round(14 * d);
            card.addView(tvTitle, tLp);

            TextView tvMsg = new TextView(ctx);
            tvMsg.setText(message != null ? message : "");
            tvMsg.setTextSize(13.8f);
            tvMsg.setGravity(Gravity.CENTER);
            tvMsg.setLineSpacing(Math.round(3 * d), 1.15f);
            tvMsg.setTextColor(Color.parseColor(dark ? "#9BB2D8" : "#475569"));
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = Math.round(10 * d);
            card.addView(tvMsg, mLp);

            TextView btnOk = new TextView(ctx);
            btnOk.setText("Got It");
            btnOk.setTextSize(14f);
            btnOk.setTypeface(Typeface.DEFAULT_BOLD);
            btnOk.setGravity(Gravity.CENTER);
            btnOk.setTextColor(Color.WHITE);
            btnOk.setPadding(Math.round(20 * d), Math.round(12 * d), Math.round(20 * d), Math.round(12 * d));
            GradientDrawable oBg = new GradientDrawable();
            oBg.setColor(accentColor);
            oBg.setCornerRadius(14 * d);
            btnOk.setBackground(oBg);
            btnOk.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dialog.dismiss(); }
            });
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.topMargin = Math.round(20 * d);
            card.addView(btnOk, bLp);

            dialog.setContentView(card);
            if (dialog.getWindow() != null) {
                int w = Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.88f);
                dialog.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            dialog.show();
        } catch (Throwable ignored) {
            Toast.makeText(ctx, message != null ? message : title, Toast.LENGTH_LONG).show();
        }
    }

    public static void showSettingsDialog(final Context ctx, String infoText, String ownerPhone, String ownerTelegram,
                                          boolean hasOverlayPerm, int cachedCount, String cachedReadableSize,
                                          final SettingsListener listener) {
        // Parse Name, Email, Model & Voice cleanly (preserves existing SplashActivity signature)
        String userName = "Liya User";
        String userEmail = "";
        String modelName = "";
        String voiceName = "";
        String parsedRole = "";
        if (infoText != null) {
            String[] lines = infoText.split("\\n");
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.startsWith("Name:")) {
                    String n = line.substring(5).trim();
                    if (!n.isEmpty()) userName = n;
                } else if (line.startsWith("Account:")) {
                    userEmail = line.substring(8).trim();
                } else if (line.startsWith("Role:")) {
                    parsedRole = line.substring(5).trim();
                } else if (line.startsWith("Model:")) {
                    String rest = line.substring(6).trim();
                    int dotIdx = rest.indexOf("•");
                    if (dotIdx >= 0) {
                        modelName = rest.substring(0, dotIdx).trim();
                        String right = rest.substring(dotIdx + 1).trim();
                        if (right.startsWith("Voice:")) voiceName = right.substring(6).trim();
                        else voiceName = right;
                    } else {
                        modelName = rest;
                    }
                }
            }
        }
        String initial = userName.isEmpty() ? "U" : userName.substring(0, 1).toUpperCase(Locale.ROOT);
        String normalizedEmail = userEmail.trim().toLowerCase(Locale.ROOT);
        boolean isOwner = !parsedRole.isEmpty()
                ? "OWNER".equalsIgnoreCase(parsedRole)
                : "tsayem439@gmail.com".equals(normalizedEmail);

        final boolean dark = isDarkMode(ctx);
        String cBgTop     = dark ? "#060C1E" : "#F4F7FC";
        String cBgBot     = dark ? "#040814" : "#EBF1FA";
        String cHeaderBg  = dark ? "#081024" : "#FFFFFF";
        String cHeaderLine= dark ? "#18294A" : "#E2E8F0";
        String cCard      = dark ? "#0D1730" : "#FFFFFF";
        String cCardStroke= dark ? "#1D3156" : "#DCE5F2";
        String cDiv       = dark ? "#162646" : "#EDF2F7";
        String cTextPri   = dark ? "#F8FAFC" : "#0F172A";
        String cTextSec   = dark ? "#8EA4C8" : "#64748B";
        String cTextMuted = dark ? "#5B7196" : "#94A3B8";
        String cHeroStart = dark ? "#122146" : "#EFF4FF";
        String cHeroEnd   = dark ? "#0C152C" : "#FFFFFF";
        String cChipBg    = dark ? "#081024" : "#F1F5F9";
        String cChipStr   = dark ? "#223861" : "#D8E2F0";

        // Full-Screen Settings Root (NOT a bottom sheet!)
        LinearLayout screen = new LinearLayout(ctx);
        screen.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable screenBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor(cBgTop), Color.parseColor(cBgBot)}
        );
        screen.setBackground(screenBg);

        final Dialog dialog = buildFullScreenDialog(ctx, screen, true);

        // --- STICKY PREMIUM TOP HEADER BAR ---
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Color.parseColor(cHeaderBg));
        header.setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14));

        FrameLayout btnBack = new FrameLayout(ctx);
        btnBack.setBackground(makePressDrawable(ctx, dark ? "#132242" : "#F1F5F9", cCardStroke, dp(ctx, 12), true));
        ImageView ivBack = new ImageView(ctx);
        ivBack.setImageResource(R.drawable.ic_back_modern);
        ivBack.setColorFilter(Color.parseColor(cTextPri));
        btnBack.addView(ivBack, new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER));
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
        backLp.rightMargin = dp(ctx, 12);
        header.addView(btnBack, backLp);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("Settings");
        tvTitle.setTextColor(Color.parseColor(cTextPri));
        tvTitle.setTextSize(19.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText("Liya Baby Control Center");
        tvSub.setTextColor(Color.parseColor(cTextSec));
        tvSub.setTextSize(11.5f);
        titleCol.addView(tvSub);
        header.addView(titleCol);

        screen.addView(header);

        View headerDiv = new View(ctx);
        headerDiv.setBackgroundColor(Color.parseColor(cHeaderLine));
        screen.addView(headerDiv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)));

        // --- SCROLLABLE SETTINGS BODY ---
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        screen.addView(scroll, scrollLp);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(ctx, 16), dp(ctx, 18), dp(ctx, 16), dp(ctx, 28));
        scroll.addView(content);

        // 1. PREMIUM PROFILE HERO CARD
        LinearLayout hero = new LinearLayout(ctx);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor(cHeroStart), Color.parseColor(cHeroEnd)}
        );
        heroBg.setCornerRadius(dp(ctx, 24));
        heroBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#284578" : "#CBD8F0"));
        if (Build.VERSION.SDK_INT >= 21) {
            hero.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(Color.parseColor("#2438BDF8")), heroBg, null));
        } else {
            hero.setBackground(heroBg);
        }
        hero.setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 14));
        hero.setClickable(true);
        hero.setFocusable(true);
        hero.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onOpenAccountCard(); }
        });

        LinearLayout heroTop = new LinearLayout(ctx);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        // Avatar with luminous outer ring
        FrameLayout avRing = new FrameLayout(ctx);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(Color.TRANSPARENT);
        ringBg.setStroke(dp(ctx, 2), Color.parseColor(isOwner ? "#38BDF8" : "#818CF8"));
        avRing.setBackground(ringBg);
        avRing.setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3));

        TextView avatar = new TextView(ctx);
        avatar.setText(initial);
        avatar.setTextColor(Color.WHITE);
        avatar.setTextSize(20f);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable avatarBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                isOwner
                        ? new int[]{Color.parseColor("#0EA5E9"), Color.parseColor("#7C3AED")}
                        : new int[]{Color.parseColor("#6366F1"), Color.parseColor("#EC4899")}
        );
        avatarBg.setShape(GradientDrawable.OVAL);
        avatar.setBackground(avatarBg);
        applyCircularAvatarToTextView(avatar, getEffectivePhotoUrl(ctx), initial);
        avRing.addView(avatar, new FrameLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48), Gravity.CENTER));
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(ctx, 56), dp(ctx, 56));
        avLp.rightMargin = dp(ctx, 13);
        heroTop.addView(avRing, avLp);

        LinearLayout nameCol = new LinearLayout(ctx);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        nameCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout nameRow = new LinearLayout(ctx);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvName = new TextView(ctx);
        tvName.setText(userName);
        tvName.setTextColor(Color.parseColor(cTextPri));
        tvName.setTextSize(17f);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setSingleLine(true);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(tvName);

        if (isOwner) {
            TextView ownerTag = new TextView(ctx);
            ownerTag.setText("OWNER");
            ownerTag.setTextColor(Color.parseColor(dark ? "#38BDF8" : "#0284C7"));
            ownerTag.setTextSize(9f);
            ownerTag.setTypeface(Typeface.DEFAULT_BOLD);
            ownerTag.setPadding(dp(ctx, 7), dp(ctx, 2), dp(ctx, 7), dp(ctx, 2));
            GradientDrawable tagBg = new GradientDrawable();
            tagBg.setColor(Color.parseColor(dark ? "#132E4D" : "#E0F2FE"));
            tagBg.setCornerRadius(dp(ctx, 6));
            ownerTag.setBackground(tagBg);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.leftMargin = dp(ctx, 8);
            nameRow.addView(ownerTag, tLp);
        }
        nameCol.addView(nameRow);

        if (!userEmail.isEmpty()) {
            TextView tvEmail = new TextView(ctx);
            tvEmail.setText(userEmail);
            tvEmail.setTextColor(Color.parseColor(cTextSec));
            tvEmail.setTextSize(12.2f);
            tvEmail.setSingleLine(true);
            tvEmail.setEllipsize(TextUtils.TruncateAt.END);
            nameCol.addView(tvEmail);
        }
        heroTop.addView(nameCol);

        ImageView heroChev = new ImageView(ctx);
        heroChev.setImageResource(R.drawable.ic_chevron_right);
        heroChev.setColorFilter(Color.parseColor(cTextMuted));
        heroTop.addView(heroChev, new LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)));
        hero.addView(heroTop);

        if (!modelName.isEmpty() || !voiceName.isEmpty()) {
            View heroDiv = new View(ctx);
            heroDiv.setBackgroundColor(Color.parseColor(cDiv));
            LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
            hdLp.topMargin = dp(ctx, 14);
            hdLp.bottomMargin = dp(ctx, 12);
            hero.addView(heroDiv, hdLp);

            LinearLayout chipsRow = new LinearLayout(ctx);
            chipsRow.setOrientation(LinearLayout.HORIZONTAL);
            if (!modelName.isEmpty()) {
                LinearLayout mc = buildSettingsStatTile(ctx, "MODEL", modelName, "#38BDF8", cChipBg, cChipStr, cTextPri);
                chipsRow.addView(mc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            if (!voiceName.isEmpty()) {
                if (!modelName.isEmpty()) {
                    chipsRow.addView(new View(ctx), new LinearLayout.LayoutParams(dp(ctx, 10), 1));
                }
                LinearLayout vc = buildSettingsStatTile(ctx, "VOICE", voiceName, "#C084FC", cChipBg, cChipStr, cTextPri);
                chipsRow.addView(vc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            hero.addView(chipsRow);
        }

        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(ctx, 20);
        content.addView(hero, heroLp);

        // 2. SECTION: PREFERENCES (Language, Voice Auto-Reply, AI Personality, Appearance)
        final SharedPreferences spPrefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        final String curLang = spPrefs.getString(KEY_LANG_STYLE, "bangla");
        final boolean voiceAutoReply = spPrefs.getBoolean(KEY_VOICE_AUTO_REPLY, false);
        final String curPersona = spPrefs.getString(KEY_AI_PERSONALITY, "friendly");
        final String curAppear = spPrefs.getString(KEY_APPEARANCE_MODE, "system");
        final String fInfo = infoText;
        final String fPhone = ownerPhone;
        final String fTg = ownerTelegram;
        final boolean fOverlay = hasOverlayPerm;
        final int fCacheCount = cachedCount;
        final String fCacheSize = cachedReadableSize;

        addSettingsSectionHeader(ctx, content, "PREFERENCES", cTextSec);
        LinearLayout grpPrefs = createSettingsGroup(ctx, cCard, cCardStroke);

        addSettingsGroupRow(ctx, grpPrefs, R.drawable.ic_brain, dark ? "#162A4C" : "#DBEAFE", dark ? "#60A5FA" : "#2563EB",
                "Language & Voice Style",
                "Choose Liya Baby's reply language",
                getLangStyleLabel(curLang), false, true, dark, cTextPri, cTextSec, cDiv, cTextMuted,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showOptionPickerDialog(ctx, R.drawable.ic_brain,
                                "Language & Voice Style",
                                "Select preferred reply language",
                                new String[]{"bangla", "english", "banglish"},
                                new String[]{"Bangla", "English", "Banglish"},
                                new String[]{"Natural Bengali replies in Bangla script", "Natural & clear English replies", "Bengali written in English letters"},
                                curLang,
                                new OptionSelectListener() {
                                    @Override public void onSelected(String value) {
                                        spPrefs.edit().putString(KEY_LANG_STYLE, value).apply();
                                        dialog.dismiss();
                                        showSettingsDialog(ctx, fInfo, fPhone, fTg, fOverlay, fCacheCount, fCacheSize, listener);
                                    }
                                });
                    }
                });

        final boolean[] voiceAutoState = new boolean[]{voiceAutoReply};
        final View[] voiceRowRefs = new View[3]; // [0]=subtitle TextView, [1]=track FrameLayout, [2]=thumb View
        addSettingsSwitchRowLive(ctx, grpPrefs, R.drawable.ic_headset, dark ? "#132D42" : "#CFFAFE", dark ? "#22D3EE" : "#0891B2",
                "Voice Auto-Reply",
                voiceAutoReply ? "Reads AI replies aloud automatically" : "Tap to auto-speak text replies",
                voiceAutoReply, true, dark, cTextPri, cTextSec, cDiv, voiceRowRefs,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean next = !voiceAutoState[0];
                        voiceAutoState[0] = next;
                        spPrefs.edit().putBoolean(KEY_VOICE_AUTO_REPLY, next).apply();
                        if (voiceRowRefs[0] instanceof TextView) {
                            ((TextView) voiceRowRefs[0]).setText(next ? "Reads AI replies aloud automatically" : "Tap to auto-speak text replies");
                        }
                        if (voiceRowRefs[1] instanceof FrameLayout) {
                            GradientDrawable tb = new GradientDrawable();
                            tb.setCornerRadius(dp(ctx, 14));
                            if (next) {
                                tb.setColor(Color.parseColor("#10B981"));
                            } else {
                                tb.setColor(Color.parseColor(dark ? "#1E2D4B" : "#CBD5E1"));
                                tb.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#2E446E" : "#94A3B8"));
                            }
                            voiceRowRefs[1].setBackground(tb);
                        }
                        if (voiceRowRefs[2] != null) {
                            FrameLayout.LayoutParams thLp = new FrameLayout.LayoutParams(
                                    dp(ctx, 18), dp(ctx, 18),
                                    next ? (Gravity.END | Gravity.CENTER_VERTICAL) : (Gravity.START | Gravity.CENTER_VERTICAL));
                            voiceRowRefs[2].setLayoutParams(thLp);
                        }
                    }
                });

        addSettingsGroupRow(ctx, grpPrefs, R.drawable.ic_spark_pro, dark ? "#281D48" : "#EDE9FE", dark ? "#C084FC" : "#7C3AED",
                "AI Personality Mode",
                "Adjust how Liya Baby talks to you",
                getPersonalityLabel(curPersona), false, true, dark, cTextPri, cTextSec, cDiv, cTextMuted,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showOptionPickerDialog(ctx, R.drawable.ic_spark_pro,
                                "AI Personality Mode",
                                "Pick Liya Baby's conversation style",
                                new String[]{"friendly", "professional", "cute", "study"},
                                new String[]{"Friendly", "Professional", "Cute Companion", "Study Helper"},
                                new String[]{"Warm, natural & everyday helpful friend", "Concise, structured & formal assistant", "Sweet, playful & caring companion", "Step-by-step tutor with clear examples"},
                                curPersona,
                                new OptionSelectListener() {
                                    @Override public void onSelected(String value) {
                                        spPrefs.edit().putString(KEY_AI_PERSONALITY, value).apply();
                                        dialog.dismiss();
                                        showSettingsDialog(ctx, fInfo, fPhone, fTg, fOverlay, fCacheCount, fCacheSize, listener);
                                    }
                                });
                    }
                });

        addSettingsGroupRow(ctx, grpPrefs, dark ? R.drawable.ic_mode_dark : R.drawable.ic_mode_auto, dark ? "#1C2942" : "#FEF3C7", dark ? "#FBBF24" : "#D97706",
                "Appearance",
                "System default, Light, or Dark theme",
                getAppearanceLabel(curAppear), false, false, dark, cTextPri, cTextSec, cDiv, cTextMuted,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        showOptionPickerDialog(ctx, R.drawable.ic_mode_auto,
                                "Appearance",
                                "Override app display theme",
                                new String[]{"system", "light", "dark"},
                                new String[]{"System Default", "Light Mode", "Dark Mode"},
                                new String[]{"Follow phone theme automatically", "Clean bright daytime interface", "Sleek low-light obsidian interface"},
                                curAppear,
                                new OptionSelectListener() {
                                    @Override public void onSelected(String value) {
                                        boolean changed = !value.equals(curAppear);
                                        spPrefs.edit()
                                                .putString(KEY_APPEARANCE_MODE, value)
                                                .putBoolean(KEY_PENDING_REOPEN_SETTINGS, changed)
                                                .apply();
                                        dialog.dismiss();
                                        if (changed) {
                                            applySavedAppearanceMode(ctx);
                                        }
                                        // If mode didn't trigger Activity recreate (e.g. same effective theme), reopen right away
                                        MAIN_UI.postDelayed(new Runnable() {
                                            @Override public void run() {
                                                if (spPrefs.getBoolean(KEY_PENDING_REOPEN_SETTINGS, false)) {
                                                    spPrefs.edit().putBoolean(KEY_PENDING_REOPEN_SETTINGS, false).apply();
                                                    try {
                                                        showSettingsDialog(ctx, fInfo, fPhone, fTg, fOverlay, fCacheCount, fCacheSize, listener);
                                                    } catch (Throwable ignored) {}
                                                }
                                            }
                                        }, 260L);
                                    }
                                });
                    }
                });

        content.addView(grpPrefs);

        // 3. SECTION: PHONE & LIVE CONTROL (with sleek visual pill TOGGLE SWITCHES!)
        boolean accEnabled = false;
        boolean notifEnabled = false;
        try { accEnabled = LiyaAccessibilityService.isServiceEnabled(ctx); } catch (Exception ignored) {}
        try { notifEnabled = LiyaNotificationListenerService.isServiceEnabled(ctx); } catch (Exception ignored) {}

        addSettingsSectionHeader(ctx, content, "PHONE & LIVE CONTROL", cTextSec);
        LinearLayout grpControl = createSettingsGroup(ctx, cCard, cCardStroke);
        addSettingsSwitchRow(ctx, grpControl, R.drawable.ic_sliders, dark ? "#122B46" : "#E0F2FE", dark ? "#38BDF8" : "#0284C7",
                "Accessibility Full Control",
                accEnabled ? "Screen tap, scroll & auto-send active" : "Tap to enable hands-free control",
                accEnabled, true, dark, cTextPri, cTextSec, cDiv,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        LiyaAccessibilityService.openAccessibilitySettings(ctx);
                    }
                });
        addSettingsSwitchRow(ctx, grpControl, R.drawable.ic_inbox_pro, dark ? "#132D42" : "#CFFAFE", dark ? "#22D3EE" : "#0891B2",
                "Notification Reader & Reply",
                notifEnabled ? "Reading & direct reply enabled" : "Tap to enable Notification Access",
                notifEnabled, true, dark, cTextPri, cTextSec, cDiv,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        LiyaNotificationListenerService.openNotificationListenerSettings(ctx);
                    }
                });
        addSettingsSwitchRow(ctx, grpControl, R.drawable.ic_orb_pro, dark ? "#103228" : "#D1FAE5", dark ? "#34D399" : "#059669",
                "Live Background Orb",
                hasOverlayPerm ? "Floats over apps during Live mode" : "Tap to enable Draw Over Apps",
                hasOverlayPerm, false, dark, cTextPri, cTextSec, cDiv,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onFloatingOrbClick(); }
                });
        content.addView(grpControl);

        // 3. SECTION: GENERAL & SUPPORT (duplicates & NexFile/Permissions clutter removed)
        addSettingsSectionHeader(ctx, content, "GENERAL & SUPPORT", cTextSec);
        LinearLayout grpGeneral = createSettingsGroup(ctx, cCard, cCardStroke);
        addSettingsGroupRow(ctx, grpGeneral, R.drawable.ic_key_pro, dark ? "#10302A" : "#CCFBF1", dark ? "#2DD4BF" : "#0D9488",
                "My Gemini API Key",
                "Use or update your personal API key",
                null, false, true, dark, cTextPri, cTextSec, cDiv, cTextMuted,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onOpenCustomApiKey(); }
                });
        addSettingsGroupRow(ctx, grpGeneral, R.drawable.ic_trash_pro, dark ? "#321A26" : "#FFE4E6", dark ? "#FB7185" : "#E11D48",
                "Local Image Cache",
                cachedCount + " cached file(s) • Tap to clear",
                cachedReadableSize, false, true, dark, cTextPri, cTextSec, cDiv, cTextMuted,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onClearLocalCache(); }
                });
        addSettingsGroupRow(ctx, grpGeneral, R.drawable.ic_phone_pro, dark ? "#112C38" : "#E0F2FE", dark ? "#38BDF8" : "#0284C7",
                "Contact Developer",
                ownerPhone + " • " + ownerTelegram,
                null, false, false, dark, cTextPri, cTextSec, cDiv, cTextMuted,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { dialog.dismiss(); if (listener != null) listener.onContactSayem(); }
                });
        content.addView(grpGeneral);

        // Clean minimal footer
        TextView footer = new TextView(ctx);
        footer.setText("Liya Baby v1.0");
        footer.setTextColor(Color.parseColor(cTextMuted));
        footer.setTextSize(11.2f);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(ctx, 18);
        fLp.bottomMargin = dp(ctx, 8);
        content.addView(footer, fLp);

        dialog.show();
    }

    private interface OptionSelectListener {
        void onSelected(String value);
    }

    private static void showOptionPickerDialog(Context ctx, int iconRes, String title, String subtitle,
                                               final String[] values, String[] labels, String[] descs,
                                               String currentVal, final OptionSelectListener onSelect) {
        final boolean dark = isDarkMode(ctx);
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor(dark ? "#0B1328" : "#FFFFFF"));
        cardBg.setCornerRadius(dp(ctx, 26));
        cardBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#243C66" : "#D5E0F2"));
        card.setBackground(cardBg);
        card.setPadding(dp(ctx, 18), dp(ctx, 18), dp(ctx, 18), dp(ctx, 16));

        final Dialog d = buildCenteredCardDialog(ctx, card, true);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(dp(ctx, 2), 0, dp(ctx, 2), dp(ctx, 14));

        FrameLayout ib = new FrameLayout(ctx);
        GradientDrawable ibBg = new GradientDrawable();
        ibBg.setColor(Color.parseColor(dark ? "#162A4C" : "#E0F2FE"));
        ibBg.setCornerRadius(dp(ctx, 12));
        ib.setBackground(ibBg);
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.parseColor(dark ? "#60A5FA" : "#2563EB"));
        ib.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
        ibLp.rightMargin = dp(ctx, 12);
        hdr.addView(ib, ibLp);

        LinearLayout tc = new LinearLayout(ctx);
        tc.setOrientation(LinearLayout.VERTICAL);
        TextView tvT = new TextView(ctx);
        tvT.setText(title);
        tvT.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        tvT.setTextSize(17f);
        tvT.setTypeface(Typeface.DEFAULT_BOLD);
        tc.addView(tvT);

        TextView tvS = new TextView(ctx);
        tvS.setText(subtitle);
        tvS.setTextColor(Color.parseColor(dark ? "#8EA4C8" : "#64748B"));
        tvS.setTextSize(12f);
        tc.addView(tvS);
        hdr.addView(tc);
        card.addView(hdr);

        for (int i = 0; i < values.length; i++) {
            final String val = values[i];
            final boolean selected = val.equals(currentVal);
            LinearLayout opt = new LinearLayout(ctx);
            opt.setOrientation(LinearLayout.HORIZONTAL);
            opt.setGravity(Gravity.CENTER_VERTICAL);
            opt.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
            GradientDrawable optBg = new GradientDrawable();
            if (selected) {
                optBg.setColor(Color.parseColor(dark ? "#132B52" : "#EFF6FF"));
                optBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#38BDF8" : "#2563EB"));
            } else {
                optBg.setColor(Color.parseColor(dark ? "#0F1B36" : "#F8FAFC"));
                optBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#1E3156" : "#E2E8F0"));
            }
            optBg.setCornerRadius(dp(ctx, 15));
            opt.setBackground(optBg);
            opt.setClickable(true);
            opt.setFocusable(true);
            opt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    d.dismiss();
                    if (onSelect != null) onSelect.onSelected(val);
                }
            });

            LinearLayout oCol = new LinearLayout(ctx);
            oCol.setOrientation(LinearLayout.VERTICAL);
            oCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvLbl = new TextView(ctx);
            tvLbl.setText(labels[i]);
            tvLbl.setTextColor(Color.parseColor(selected ? (dark ? "#38BDF8" : "#1D4ED8") : (dark ? "#F1F5F9" : "#0F172A")));
            tvLbl.setTextSize(14.5f);
            tvLbl.setTypeface(Typeface.DEFAULT_BOLD);
            oCol.addView(tvLbl);

            if (descs != null && i < descs.length && descs[i] != null) {
                TextView tvD = new TextView(ctx);
                tvD.setText(descs[i]);
                tvD.setTextColor(Color.parseColor(dark ? "#8EA4C8" : "#64748B"));
                tvD.setTextSize(11.5f);
                oCol.addView(tvD);
            }
            opt.addView(oCol);

            ImageView chk = new ImageView(ctx);
            chk.setImageResource(selected ? R.drawable.ic_check_circle : R.drawable.ic_uncheck_circle);
            chk.setColorFilter(Color.parseColor(selected ? (dark ? "#38BDF8" : "#2563EB") : (dark ? "#475569" : "#CBD5E1")));
            opt.addView(chk, new LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)));

            LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            oLp.bottomMargin = dp(ctx, 8);
            card.addView(opt, oLp);
        }

        TextView btnCancel = new TextView(ctx);
        btnCancel.setText("Cancel");
        btnCancel.setTextColor(Color.parseColor(dark ? "#9BB2D8" : "#475569"));
        btnCancel.setTextSize(13.8f);
        btnCancel.setTypeface(Typeface.DEFAULT_BOLD);
        btnCancel.setGravity(Gravity.CENTER);
        btnCancel.setPadding(0, dp(ctx, 11), 0, dp(ctx, 11));
        GradientDrawable cancelBg = new GradientDrawable();
        cancelBg.setColor(Color.parseColor(dark ? "#111E3A" : "#F1F5F9"));
        cancelBg.setCornerRadius(dp(ctx, 13));
        btnCancel.setBackground(cancelBg);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = dp(ctx, 4);
        card.addView(btnCancel, cLp);

        d.show();
    }

    private static LinearLayout buildSettingsStatTile(Context ctx, String label, String value,
                                                      String accentHex, String bgHex, String strokeHex, String valueColorHex) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(ctx, 12), dp(ctx, 9), dp(ctx, 12), dp(ctx, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(ctx, 13));
        bg.setStroke(dp(ctx, 1), Color.parseColor(strokeHex));
        tile.setBackground(bg);

        TextView tvL = new TextView(ctx);
        tvL.setText(label);
        tvL.setTextColor(Color.parseColor(accentHex));
        tvL.setTextSize(9.5f);
        tvL.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 21) tvL.setLetterSpacing(0.08f);
        tile.addView(tvL);

        TextView tvV = new TextView(ctx);
        tvV.setText(value);
        tvV.setTextColor(Color.parseColor(valueColorHex));
        tvV.setTextSize(12.2f);
        tvV.setTypeface(Typeface.DEFAULT_BOLD);
        tvV.setSingleLine(true);
        tvV.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.topMargin = dp(ctx, 2);
        tile.addView(tvV, vLp);

        return tile;
    }

    private static void addSettingsSectionHeader(Context ctx, LinearLayout parent, String text, String colorHex) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(colorHex));
        tv.setTextSize(10.8f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 21) tv.setLetterSpacing(0.09f);
        tv.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 8));
        parent.addView(tv);
    }

    private static LinearLayout createSettingsGroup(Context ctx, String bgHex, String strokeHex) {
        LinearLayout group = new LinearLayout(ctx);
        group.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(ctx, 20));
        bg.setStroke(dp(ctx, 1), Color.parseColor(strokeHex));
        group.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 18);
        group.setLayoutParams(lp);
        return group;
    }

    private static void addSettingsSwitchRowLive(Context ctx, LinearLayout group,
                                                 int iconRes, String iconBgHex, String iconTintHex,
                                                 String title, String subtitle,
                                                 boolean isOn, boolean showDivider,
                                                 boolean dark, String textPriHex, String textSecHex, String divHex,
                                                 View[] outRefs,
                                                 View.OnClickListener clickListener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 14), dp(ctx, 13));
        row.setClickable(true);
        row.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 21) {
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(Color.parseColor("#2038BDF8")), null, null));
        }
        row.setOnClickListener(clickListener);

        FrameLayout iconBox = new FrameLayout(ctx);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(Color.parseColor(iconBgHex));
        iconBg.setCornerRadius(dp(ctx, 12));
        iconBox.setBackground(iconBg);
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.parseColor(iconTintHex));
        iconBox.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        ibLp.rightMargin = dp(ctx, 13);
        row.addView(iconBox, ibLp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor(textPriHex));
        tvTitle.setTextSize(14.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor(textSecHex));
        tvSub.setTextSize(11.8f);
        tvSub.setMaxLines(2);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(ctx, 2);
        textCol.addView(tvSub, sLp);
        row.addView(textCol);

        FrameLayout track = new FrameLayout(ctx);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(dp(ctx, 14));
        if (isOn) {
            trackBg.setColor(Color.parseColor("#10B981"));
        } else {
            trackBg.setColor(Color.parseColor(dark ? "#1E2D4B" : "#CBD5E1"));
            trackBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#2E446E" : "#94A3B8"));
        }
        track.setBackground(trackBg);
        track.setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3));

        View thumb = new View(ctx);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setShape(GradientDrawable.OVAL);
        thumbBg.setColor(Color.WHITE);
        thumb.setBackground(thumbBg);
        FrameLayout.LayoutParams thLp = new FrameLayout.LayoutParams(
                dp(ctx, 18), dp(ctx, 18),
                isOn ? (Gravity.END | Gravity.CENTER_VERTICAL) : (Gravity.START | Gravity.CENTER_VERTICAL));
        track.addView(thumb, thLp);

        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 24));
        trLp.leftMargin = dp(ctx, 10);
        row.addView(track, trLp);

        group.addView(row);
        if (outRefs != null && outRefs.length >= 3) {
            outRefs[0] = tvSub;
            outRefs[1] = track;
            outRefs[2] = thumb;
        }

        if (showDivider) {
            View div = new View(ctx);
            div.setBackgroundColor(Color.parseColor(divHex));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
            dLp.leftMargin = dp(ctx, 65);
            group.addView(div, dLp);
        }
    }

    private static void addSettingsSwitchRow(Context ctx, LinearLayout group,
                                             int iconRes, String iconBgHex, String iconTintHex,
                                             String title, String subtitle,
                                             boolean isOn, boolean showDivider,
                                             boolean dark, String textPriHex, String textSecHex, String divHex,
                                             View.OnClickListener clickListener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 14), dp(ctx, 13));
        row.setClickable(true);
        row.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 21) {
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(Color.parseColor("#2038BDF8")), null, null));
        }
        row.setOnClickListener(clickListener);

        FrameLayout iconBox = new FrameLayout(ctx);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(Color.parseColor(iconBgHex));
        iconBg.setCornerRadius(dp(ctx, 12));
        iconBox.setBackground(iconBg);
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.parseColor(iconTintHex));
        iconBox.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        ibLp.rightMargin = dp(ctx, 13);
        row.addView(iconBox, ibLp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor(textPriHex));
        tvTitle.setTextSize(14.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor(textSecHex));
        tvSub.setTextSize(11.8f);
        tvSub.setMaxLines(2);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(ctx, 2);
        textCol.addView(tvSub, sLp);
        row.addView(textCol);

        // Sleek iOS/Material-style pill toggle switch
        FrameLayout track = new FrameLayout(ctx);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(dp(ctx, 14));
        if (isOn) {
            trackBg.setColor(Color.parseColor("#10B981"));
        } else {
            trackBg.setColor(Color.parseColor(dark ? "#1E2D4B" : "#CBD5E1"));
            trackBg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#2E446E" : "#94A3B8"));
        }
        track.setBackground(trackBg);
        track.setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3));

        View thumb = new View(ctx);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setShape(GradientDrawable.OVAL);
        thumbBg.setColor(Color.WHITE);
        thumb.setBackground(thumbBg);
        FrameLayout.LayoutParams thLp = new FrameLayout.LayoutParams(
                dp(ctx, 18), dp(ctx, 18),
                isOn ? (Gravity.END | Gravity.CENTER_VERTICAL) : (Gravity.START | Gravity.CENTER_VERTICAL));
        track.addView(thumb, thLp);

        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 24));
        trLp.leftMargin = dp(ctx, 10);
        row.addView(track, trLp);

        group.addView(row);

        if (showDivider) {
            View div = new View(ctx);
            div.setBackgroundColor(Color.parseColor(divHex));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
            dLp.leftMargin = dp(ctx, 65);
            group.addView(div, dLp);
        }
    }

    private static void addSettingsGroupRow(Context ctx, LinearLayout group,
                                            int iconRes, String iconBgHex, String iconTintHex,
                                            String title, String subtitle,
                                            @Nullable String trailingBadge, boolean badgePositive,
                                            boolean showDivider,
                                            boolean dark, String textPriHex, String textSecHex, String divHex, String chevHex,
                                            View.OnClickListener clickListener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 13), dp(ctx, 13));
        row.setClickable(true);
        row.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 21) {
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(Color.parseColor("#2038BDF8")), null, null));
        }
        row.setOnClickListener(clickListener);

        FrameLayout iconBox = new FrameLayout(ctx);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(Color.parseColor(iconBgHex));
        iconBg.setCornerRadius(dp(ctx, 12));
        iconBox.setBackground(iconBg);
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.parseColor(iconTintHex));
        iconBox.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER));
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        ibLp.rightMargin = dp(ctx, 13);
        row.addView(iconBox, ibLp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor(textPriHex));
        tvTitle.setTextSize(14.5f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(ctx);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor(textSecHex));
        tvSub.setTextSize(11.8f);
        tvSub.setMaxLines(2);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(ctx, 2);
        textCol.addView(tvSub, sLp);
        row.addView(textCol);

        if (trailingBadge != null && !trailingBadge.isEmpty()) {
            TextView badge = new TextView(ctx);
            badge.setText(trailingBadge);
            badge.setTextSize(10.5f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setColor(Color.parseColor(dark ? "#162646" : "#F1F5F9"));
            bBg.setCornerRadius(dp(ctx, 8));
            badge.setBackground(bBg);
            badge.setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.leftMargin = dp(ctx, 6);
            row.addView(badge, bLp);
        }

        ImageView chev = new ImageView(ctx);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(Color.parseColor(chevHex));
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16));
        chLp.leftMargin = dp(ctx, 6);
        row.addView(chev, chLp);

        group.addView(row);

        if (showDivider) {
            View div = new View(ctx);
            div.setBackgroundColor(Color.parseColor(divHex));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
            dLp.leftMargin = dp(ctx, 65);
            group.addView(div, dLp);
        }
    }

    private static android.graphics.drawable.Drawable makePressDrawable(Context ctx, String fillHex, String strokeHex, int radiusPx, boolean hasStroke) {
        GradientDrawable base = new GradientDrawable();
        base.setColor(Color.parseColor(fillHex));
        base.setCornerRadius(radiusPx);
        if (hasStroke) base.setStroke(dp(ctx, 1), Color.parseColor(strokeHex));
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#2638BDF8")), base, null);
        }
        return base;
    }

    public static void showChatOptionsDialog(final Context ctx, final String title, int msgCount, final ChatActionListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_edit_pro, title, msgCount + " messages", null, "Cancel");
        final Dialog dialog = ref.dialog;
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_edit_pro, "#102438", "Rename Chat", "Change conversation title", new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); showRenameChatDialog(ctx, title, listener); }
        });
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_trash_pro, "#2B141A", "Delete Chat", "Delete permanently", new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); confirmDeleteChat(ctx, title, listener); }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showRenameChatDialog(Context ctx, String oldTitle, final ChatActionListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_edit_pro, "Rename Chat", "Enter a new title for this chat", null, "Cancel");
        final EditText et = createStyledAuthInput(ctx, "Chat title...", InputType.TYPE_CLASS_TEXT);
        et.setText(oldTitle);
        ref.body.addView(et);
        ref.primaryBtn.setVisibility(View.VISIBLE);
        ref.primaryBtn.setText("Save Name");
        final Dialog dialog = ref.dialog;
        ref.primaryBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = et.getText().toString().trim();
                if (!n.isEmpty() && listener != null) {
                    listener.onRename(n);
                    dialog.dismiss();
                }
            }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void confirmDeleteChat(Context ctx, String title, final ChatActionListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_trash_pro, "Delete Chat?", "This conversation will be permanently deleted", "\"" + title + "\"", "Cancel");
        final Dialog dialog = ref.dialog;
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_trash_pro, "#33141B", "Yes, Delete", "Chat history and cached images will be removed", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                if (listener != null) listener.onConfirmDelete();
            }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showUserMessageOptionsDialog(final Context ctx, final String msgText, final UserMsgActionListener listener) {
        CosmicDialogRef ref = inflateCosmicDialog(ctx, R.drawable.ic_edit_pro, "Message Actions", "Copy or edit this message", msgText, "Cancel");
        final Dialog dialog = ref.dialog;
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_spark_pro, "#102438", "Copy Message", "Copy to clipboard", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                copyTextSafe(ctx, "LiyaBaby", msgText);
                Toast.makeText(ctx, "Copied!", Toast.LENGTH_SHORT).show();
            }
        });
        addStyledOptionCard(ctx, ref.body, R.drawable.ic_edit_pro, "#102822", "Edit in Prompt Box", "Edit and resend", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                if (listener != null) listener.onEditInPrompt(msgText);
            }
        });
        ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        dialog.show();
    }

    public static void showAllFilesAccessDialog(Context ctx, final Runnable onGrant) {
        CosmicDialogRef ref = inflateCosmicDialog(
                ctx,
                R.drawable.ic_folder_modern,
                "All Files Access Required",
                "Grant storage permission for File Manager, Media & Safe Folder",
                "Please allow All Files Access on the next screen so file browsing, downloads, rename, delete, and media features work properly.",
                "Later"
        );
        final Dialog dlg = ref.dialog;
        if (ref.cancelBtn != null) {
            ref.cancelBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dlg.dismiss(); }
            });
        }
        if (ref.primaryBtn != null) {
            ref.primaryBtn.setVisibility(View.VISIBLE);
            ref.primaryBtn.setText("Allow");
            ref.primaryBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dlg.dismiss();
                    if (onGrant != null) onGrant.run();
                }
            });
        }
        dlg.show();
    }
}
