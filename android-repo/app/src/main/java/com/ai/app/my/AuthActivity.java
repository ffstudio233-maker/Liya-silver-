package com.ai.app.my;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.auth.UserProfileChangeRequest;

/**
 * Real Native Google Sign-In Only (ChatGPT / Gemini style) for Liya Baby (com.ai.app.my).
 * Uses play-services-auth:20.7.0 + Firebase Auth GoogleAuthProvider (assistant-8975e).
 * - First Google login automatically creates account with real Google Display Name & Photo.
 * - Existing Google account accesses existing account seamlessly.
 * - Zero signup form, zero password fields, zero Guest mode.
 * - Auto-synced Light (Day) & Dark (Night) Mode following phone system.
 * - Sketchware Pro compatible (Java 7/8, zero lambdas).
 */
public class AuthActivity extends AppCompatActivity {

    private static final int REQ_GOOGLE_SIGN_IN = 9001;
    private static final String WEB_CLIENT_ID =
            "306512119302-aub7eqjqof127gmg0dagpk1kuqkoikcc.apps.googleusercontent.com";

    private static final String PREFS_NAME = "liya_baby_prefs";
    private static final String KEY_LAST_DISPLAY_NAME = "last_google_display_name";
    private static final String KEY_LAST_PHOTO_URL = "last_google_photo_url";

    private FirebaseAuth mAuth;
    private GoogleSignInClient mGoogleSignInClient;
    private SharedPreferences prefs;

    private FrameLayout authRoot;
    private ImageView ivAuthWave;
    private LiyaSplashDrawView authMascotView;
    private LinearLayout authActionPanel;
    private LinearLayout btnContinueGoogle;
    private View authLineLeft, authLineRight, authBtnSep;
    private TextView tvAuthSubtitle, tvAuthWelcome, tvContinueGoogle, tvGoogleArrow, tvAuthHint, tvAuthFooter, tvAuthError;
    private ProgressBar authProgressBar;
    private boolean isSigningIn = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        LiyaCrashHelper.install(this);
        LiyaDialogsHelper.applySavedAppearanceMode(this);

        super.onCreate(savedInstanceState);
        if (getSupportActionBar() != null) getSupportActionBar().hide();

        try {
            LiyaCrashHelper.ensureFirebaseInitialized(this);
            mAuth = FirebaseAuth.getInstance();
            prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

            // Already signed in? Jump straight to Liya Baby home (SplashActivity)
            if (mAuth.getCurrentUser() != null) {
                goToMainApp();
                return;
            }

            // Configure native Google Sign-In (real Google OAuth ID Token -> Firebase Auth)
            try {
                GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestIdToken(WEB_CLIENT_ID)
                        .requestEmail()
                        .requestProfile()
                        .build();
                mGoogleSignInClient = GoogleSignIn.getClient(this, gso);
            } catch (Throwable gEx) {
                LiyaCrashHelper.saveCrash(this, "GoogleSignIn init error:\n" + LiyaCrashHelper.stackTraceToString(gEx));
            }

            setContentView(R.layout.activity_auth);
            bindViews();
            applyTheme();
            playEntranceAnimation();

            btnContinueGoogle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!isSigningIn) {
                        if (mGoogleSignInClient == null) {
                            showError("Google Sign-In unavailable on this device. Please update Google Play Services.");
                            return;
                        }
                        launchRealGoogleSignIn();
                    }
                }
            });
        } catch (Throwable t) {
            String trace = LiyaCrashHelper.stackTraceToString(t);
            LiyaCrashHelper.saveCrash(this, "AuthActivity.onCreate error:\n" + trace);
            LiyaCrashHelper.showErrorScreen(this, "Login Screen Error", trace, null);
        }
    }

    private void bindViews() {
        authRoot = findViewById(R.id.authRoot);
        ivAuthWave = findViewById(R.id.ivAuthWave);
        authMascotView = findViewById(R.id.authMascotView);
        authActionPanel = findViewById(R.id.authActionPanel);
        btnContinueGoogle = findViewById(R.id.btnContinueGoogle);
        authLineLeft = findViewById(R.id.authLineLeft);
        authLineRight = findViewById(R.id.authLineRight);
        authBtnSep = findViewById(R.id.authBtnSep);
        tvAuthSubtitle = findViewById(R.id.tvAuthSubtitle);
        tvAuthWelcome = findViewById(R.id.tvAuthWelcome);
        tvContinueGoogle = findViewById(R.id.tvContinueGoogle);
        tvGoogleArrow = findViewById(R.id.tvGoogleArrow);
        tvAuthHint = findViewById(R.id.tvAuthHint);
        tvAuthFooter = findViewById(R.id.tvAuthFooter);
        tvAuthError = findViewById(R.id.tvAuthError);
        authProgressBar = findViewById(R.id.authProgressBar);
    }

    private void playEntranceAnimation() {
        if (authMascotView != null) {
            authMascotView.startIntroAnimation();
        }
        if (authActionPanel != null) {
            authActionPanel.setTranslationY(dp(36));
            authActionPanel.setAlpha(0f);
            ObjectAnimator ty = ObjectAnimator.ofFloat(authActionPanel, "translationY", dp(36), 0f);
            ObjectAnimator al = ObjectAnimator.ofFloat(authActionPanel, "alpha", 0f, 1f);
            AnimatorSet set = new AnimatorSet();
            set.playTogether(ty, al);
            set.setStartDelay(220L);
            set.setDuration(620L);
            set.setInterpolator(new DecelerateInterpolator(1.6f));
            set.start();
        }
    }

    private boolean isDarkMode() {
        try {
            int mask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mask == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private void applyTheme() {
        boolean dark = isDarkMode();
        if (authMascotView != null) {
            authMascotView.updateThemeMode();
        }

        GradientDrawable bg;
        if (dark) {
            bg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.parseColor("#04081A"),
                            Color.parseColor("#0A133B"),
                            Color.parseColor("#111B54"),
                            Color.parseColor("#070B21")
                    });
            tvAuthSubtitle.setTextColor(Color.WHITE);
            tvAuthWelcome.setTextColor(Color.parseColor("#D4E2FF"));
            tvAuthHint.setTextColor(Color.parseColor("#9BB2D8"));
            tvAuthFooter.setTextColor(Color.parseColor("#EAF0FF"));
            tvAuthError.setTextColor(Color.parseColor("#FF7FA3"));
            authLineLeft.setBackgroundColor(Color.parseColor("#665DA9FF"));
            authLineRight.setBackgroundColor(Color.parseColor("#66FF79C6"));
            ivAuthWave.setAlpha(0.95f);

            btnContinueGoogle.setBackground(makeRipplePill(
                    Color.parseColor("#FFFFFF"),
                    Color.parseColor("#88A8D8FF"),
                    dp(2), dp(30)));
            tvContinueGoogle.setTextColor(Color.parseColor("#0F172A"));
            authBtnSep.setBackgroundColor(Color.parseColor("#D5DCE8"));
            tvGoogleArrow.setTextColor(Color.parseColor("#2563EB"));
        } else {
            bg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{
                            Color.parseColor("#EEF2FF"),
                            Color.parseColor("#F8FAFF"),
                            Color.parseColor("#FDF2F8"),
                            Color.parseColor("#EFF6FF")
                    });
            tvAuthSubtitle.setTextColor(Color.parseColor("#172554"));
            tvAuthWelcome.setTextColor(Color.parseColor("#475569"));
            tvAuthHint.setTextColor(Color.parseColor("#64748B"));
            tvAuthFooter.setTextColor(Color.parseColor("#334155"));
            tvAuthError.setTextColor(Color.parseColor("#C62828"));
            authLineLeft.setBackgroundColor(Color.parseColor("#93C5FD"));
            authLineRight.setBackgroundColor(Color.parseColor("#F9A8D4"));
            ivAuthWave.setAlpha(0.55f);

            btnContinueGoogle.setBackground(makeRipplePill(
                    Color.parseColor("#FFFFFF"),
                    Color.parseColor("#CBD5E1"),
                    dp(1), dp(30)));
            tvContinueGoogle.setTextColor(Color.parseColor("#0F172A"));
            authBtnSep.setBackgroundColor(Color.parseColor("#E2E8F0"));
            tvGoogleArrow.setTextColor(Color.parseColor("#2563EB"));
        }
        authRoot.setBackground(bg);

        if (authProgressBar != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            authProgressBar.setIndeterminateTintList(ColorStateList.valueOf(
                    dark ? Color.parseColor("#FF79C6") : Color.parseColor("#2563EB")));
        }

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
        if (authRoot != null) {
            applyTheme();
        }
    }

    /**
     * Opens the official native Google Sign-In picker (same experience as ChatGPT / Gemini).
     * Signs out cached GoogleSignInClient session first so user can always choose any Google account.
     */
    private void launchRealGoogleSignIn() {
        hideError();
        setLoading(true);
        mGoogleSignInClient.signOut().addOnCompleteListener(this, new OnCompleteListener<Void>() {
            @Override
            public void onComplete(@NonNull Task<Void> task) {
                try {
                    Intent signInIntent = mGoogleSignInClient.getSignInIntent();
                    startActivityForResult(signInIntent, REQ_GOOGLE_SIGN_IN);
                } catch (Exception e) {
                    setLoading(false);
                    showError("Could not open Google Sign-In. Please check Google Play Services.");
                }
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_GOOGLE_SIGN_IN) return;

        Task<GoogleSignInAccount> task = GoogleSignIn.getSignedInAccountFromIntent(data);
        try {
            GoogleSignInAccount account = task.getResult(ApiException.class);
            if (account == null || account.getIdToken() == null || account.getIdToken().isEmpty()) {
                setLoading(false);
                showError("Google ID token missing. Check Web Client ID & SHA-1 in Firebase.");
                return;
            }
            firebaseAuthWithGoogle(account);
        } catch (ApiException e) {
            setLoading(false);
            int code = e.getStatusCode();
            if (code == 12501) {
                // User dismissed / cancelled picker — keep UI quiet like ChatGPT / Gemini
                hideError();
            } else if (code == 10) {
                showError("Google Sign-In error 10: Add your APK signing SHA-1 (my_release_key) in Firebase Console (assistant-8975e).");
            } else if (code == 7) {
                showError("Network error. Please check your internet connection.");
            } else {
                showError("Google Sign-In failed (code " + code + "). Please try again.");
            }
        }
    }

    /**
     * Exchanges the real Google ID Token for a Firebase Auth session.
     * - New Google account = auto account creation
     * - Existing Google account = seamless existing account access
     */
    private void firebaseAuthWithGoogle(final GoogleSignInAccount googleAcc) {
        AuthCredential credential = GoogleAuthProvider.getCredential(googleAcc.getIdToken(), null);
        mAuth.signInWithCredential(credential).addOnCompleteListener(this, new OnCompleteListener<AuthResult>() {
            @Override
            public void onComplete(@NonNull Task<AuthResult> task) {
                if (task.isSuccessful() && mAuth.getCurrentUser() != null) {
                    saveUserAndEnter(mAuth.getCurrentUser(), googleAcc);
                } else {
                    setLoading(false);
                    Exception ex = task.getException();
                    showError(ex != null && ex.getMessage() != null
                            ? ex.getMessage()
                            : "Firebase authentication failed. Please try again.");
                }
            }
        });
    }

    private void saveUserAndEnter(FirebaseUser user, GoogleSignInAccount googleAcc) {
        String displayName = "";
        if (googleAcc != null && googleAcc.getDisplayName() != null && !googleAcc.getDisplayName().trim().isEmpty()) {
            displayName = googleAcc.getDisplayName().trim();
        } else if (user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()) {
            displayName = user.getDisplayName().trim();
        } else if (user.getEmail() != null && user.getEmail().contains("@")) {
            displayName = user.getEmail().substring(0, user.getEmail().indexOf('@'));
        } else {
            displayName = "Friend";
        }

        // Keep Firebase profile Display Name synced
        if (user.getDisplayName() == null || user.getDisplayName().trim().isEmpty()) {
            try {
                UserProfileChangeRequest req = new UserProfileChangeRequest.Builder()
                        .setDisplayName(displayName)
                        .build();
                user.updateProfile(req);
            } catch (Exception ignored) {}
        }

        String photoUrl = "";
        if (googleAcc != null && googleAcc.getPhotoUrl() != null) {
            photoUrl = googleAcc.getPhotoUrl().toString();
        } else if (user.getPhotoUrl() != null) {
            photoUrl = user.getPhotoUrl().toString();
        }

        SharedPreferences.Editor ed = prefs.edit();
        ed.putString(KEY_LAST_DISPLAY_NAME, displayName);
        if (!photoUrl.isEmpty()) {
            ed.putString(KEY_LAST_PHOTO_URL, photoUrl);
        }
        if (user.getUid() != null && !user.getUid().isEmpty()) {
            ed.putString("custom_name_" + user.getUid(), displayName);
        }
        ed.apply();

        setLoading(false);
        Toast.makeText(this, "Welcome, " + displayName + "!", Toast.LENGTH_SHORT).show();
        goToMainApp();
    }

    private void goToMainApp() {
        Intent intent = new Intent(AuthActivity.this, SplashActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    private void setLoading(boolean loading) {
        isSigningIn = loading;
        if (authProgressBar != null) authProgressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (btnContinueGoogle != null) {
            btnContinueGoogle.setEnabled(!loading);
            btnContinueGoogle.setAlpha(loading ? 0.65f : 1f);
        }
        if (tvContinueGoogle != null) {
            tvContinueGoogle.setText(loading ? "Signing in..." : "Continue with Google");
        }
    }

    private void showError(String msg) {
        if (tvAuthError != null) {
            tvAuthError.setText(msg);
            tvAuthError.setVisibility(View.VISIBLE);
        }
    }

    private void hideError() {
        if (tvAuthError != null) {
            tvAuthError.setVisibility(View.GONE);
        }
    }

    private android.graphics.drawable.Drawable makeRipplePill(int fill, int stroke, int strokePx, float radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fill);
        content.setCornerRadius(radiusPx);
        if (strokePx > 0 && stroke != 0) content.setStroke(strokePx, stroke);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(radiusPx);
            return new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#222563EB")), content, mask);
        }
        return content;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        if (authMascotView != null) {
            authMascotView.stopAnimations();
        }
        super.onDestroy();
    }
}
