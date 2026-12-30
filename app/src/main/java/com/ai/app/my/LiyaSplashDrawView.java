package com.ai.app.my;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Upgraded high-detail soft-shaded anime character canvas for Liya Baby.
 * Features sculpted face shading, layered glossy hair with side locks & properly raised bangs,
 * expressive multi-gradient eyes with eyelashes, brows & triple catchlights, plush cat-ear hoodie,
 * crystal crown, waving hand with heart wand, twinkling sparkles & smooth "Liya Baby" handwriting.
 * Auto-adapts to system Light (Day) & Dark (Night) Mode.
 * Drop-in replacement for LiyaSplashDrawView.java — Sketchware Pro Java 7/8 compatible (zero lambdas).
 */
public class LiyaSplashDrawView extends View {

    private static final String TITLE_TEXT = "Liya Baby";

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF oval = new RectF();
    private final Path path = new Path();
    private final Path auxPath = new Path();

    private float writeProgress = 0f;
    private float floatPhase = 0f;
    private ValueAnimator writeAnim;
    private ValueAnimator loopAnim;
    private boolean darkMode = true;
    private Runnable onWriteComplete;
    private boolean notifiedComplete = false;

    private final float[][] stars = new float[][]{
            {0.09f, 0.13f, 2.7f, 0.2f},
            {0.87f, 0.12f, 3.1f, 1.1f},
            {0.16f, 0.34f, 2.1f, 2.0f},
            {0.83f, 0.30f, 2.5f, 2.9f},
            {0.08f, 0.61f, 2.3f, 0.7f},
            {0.92f, 0.56f, 2.9f, 1.8f},
            {0.23f, 0.79f, 1.9f, 3.4f},
            {0.77f, 0.77f, 2.3f, 4.1f},
            {0.50f, 0.07f, 2.5f, 5.0f},
            {0.31f, 0.19f, 1.8f, 2.4f},
            {0.69f, 0.17f, 2.0f, 3.9f}
    };

    public LiyaSplashDrawView(Context context) {
        super(context);
        init();
    }

    public LiyaSplashDrawView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LiyaSplashDrawView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        updateThemeMode();
        ringPaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.LEFT);

        textGlowPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textGlowPaint.setTextAlign(Paint.Align.LEFT);
        textGlowPaint.setStyle(Paint.Style.STROKE);
        textGlowPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void updateThemeMode() {
        try {
            int mask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            darkMode = (mask == Configuration.UI_MODE_NIGHT_YES);
        } catch (Throwable ignored) {
            darkMode = true;
        }
        invalidate();
    }

    public boolean isDarkMode() {
        return darkMode;
    }

    public void setOnWriteCompleteListener(Runnable listener) {
        this.onWriteComplete = listener;
    }

    public void startIntroAnimation() {
        stopAnimations();
        notifiedComplete = false;
        writeProgress = 0f;

        loopAnim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        loopAnim.setDuration(3600L);
        loopAnim.setRepeatCount(ValueAnimator.INFINITE);
        loopAnim.setInterpolator(new LinearInterpolator());
        loopAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                floatPhase = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        loopAnim.start();

        writeAnim = ValueAnimator.ofFloat(0f, 1f);
        writeAnim.setStartDelay(280L);
        writeAnim.setDuration(1900L);
        writeAnim.setInterpolator(new DecelerateInterpolator(1.1f));
        writeAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                writeProgress = (Float) animation.getAnimatedValue();
                if (writeProgress >= 0.99f && !notifiedComplete) {
                    notifiedComplete = true;
                    if (onWriteComplete != null) {
                        onWriteComplete.run();
                    }
                }
                invalidate();
            }
        });
        writeAnim.start();
    }

    public void stopAnimations() {
        if (writeAnim != null) {
            writeAnim.cancel();
            writeAnim = null;
        }
        if (loopAnim != null) {
            loopAnim.cancel();
            loopAnim = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimations();
        super.onDetachedFromWindow();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float bob = (float) Math.sin(floatPhase) * dp(5f);
        float charCy = h * 0.405f + bob;
        float scale = Math.min(w, h) / 360f;
        float u = Math.max(0.68f, Math.min(1.38f, scale));

        // 1. Soft breathing multi-color aura halo
        float auraR = 136f * u + (float) Math.sin(floatPhase * 2f) * dp(5f);
        bgGlowPaint.setShader(new RadialGradient(
                cx, charCy, auraR,
                new int[]{
                        darkMode ? Color.argb(145, 129, 140, 248) : Color.argb(105, 129, 140, 248),
                        darkMode ? Color.argb(80, 236, 72, 153) : Color.argb(60, 244, 114, 182),
                        darkMode ? Color.argb(30, 56, 189, 248) : Color.argb(25, 56, 189, 248),
                        Color.TRANSPARENT
                },
                new float[]{0f, 0.46f, 0.78f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, charCy, auraR, bgGlowPaint);

        // 2. Crisp concentric glowing portal rings
        ringPaint.setStrokeWidth(dp(2.0f));
        ringPaint.setShader(new LinearGradient(
                cx - 102f * u, charCy - 102f * u, cx + 102f * u, charCy + 102f * u,
                new int[]{Color.parseColor("#60A5FA"), Color.parseColor("#A78BFA"), Color.parseColor("#F472B6")},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, charCy, 99f * u, ringPaint);
        ringPaint.setShader(null);
        ringPaint.setStrokeWidth(dp(1.0f));
        ringPaint.setColor(darkMode ? Color.argb(75, 249, 168, 212) : Color.argb(85, 219, 39, 119));
        canvas.drawCircle(cx, charCy, 116f * u + (float) Math.cos(floatPhase) * dp(2.5f), ringPaint);

        // 3. Twinkling floating stars & mini sparkles
        for (int i = 0; i < stars.length; i++) {
            float sx = stars[i][0] * w;
            float sy = stars[i][1] * h + (float) Math.sin(floatPhase + stars[i][3]) * dp(4f);
            float twinkle = 0.42f + 0.58f * (float) Math.abs(Math.sin(floatPhase * 1.4f + stars[i][3]));
            float r = dp(stars[i][2]) * twinkle;
            paint.setShader(null);
            paint.setColor(i % 2 == 0
                    ? Color.argb((int) (225 * twinkle), 147, 197, 253)
                    : Color.argb((int) (215 * twinkle), 249, 168, 212));
            drawSparkle(canvas, sx, sy, r * 2.1f, paint);
        }

        // 4. Upgraded realistic soft-shaded anime girl
        drawLiaPortrait(canvas, cx, charCy, u);

        // 5. Animated glowing "Liya Baby" handwritten title
        float textSize = Math.max(dp(34f), Math.min(dp(48f), w * 0.125f));
        textPaint.setTextSize(textSize);
        textGlowPaint.setTextSize(textSize);
        textGlowPaint.setStrokeWidth(dp(5f));

        float totalTextW = textPaint.measureText(TITLE_TEXT);
        float textStartX = cx - totalTextW * 0.5f;
        float textBaseY = h * 0.805f;
        float clipRight = textStartX + totalTextW * Math.min(1f, writeProgress * 1.04f);

        LinearGradient titleGrad = new LinearGradient(
                textStartX, textBaseY - textSize,
                textStartX + totalTextW, textBaseY,
                darkMode
                        ? new int[]{Color.parseColor("#FFFFFF"), Color.parseColor("#93C5FD"), Color.parseColor("#F9A8D4"), Color.parseColor("#F472B6")}
                        : new int[]{Color.parseColor("#1D4ED8"), Color.parseColor("#6366F1"), Color.parseColor("#DB2777"), Color.parseColor("#EC4899")},
                new float[]{0f, 0.38f, 0.72f, 1f},
                Shader.TileMode.CLAMP);

        canvas.save();
        canvas.clipRect(textStartX - dp(10f), textBaseY - textSize * 1.35f, clipRight, textBaseY + dp(18f));
        textGlowPaint.setColor(darkMode ? Color.argb(95, 96, 165, 250) : Color.argb(55, 219, 39, 119));
        canvas.drawText(TITLE_TEXT, textStartX, textBaseY, textGlowPaint);
        textPaint.setShader(titleGrad);
        canvas.drawText(TITLE_TEXT, textStartX, textBaseY, textPaint);
        canvas.restore();

        // Sleek tapered underline flourish
        float lineP = Math.max(0f, Math.min(1f, (writeProgress - 0.44f) / 0.56f));
        if (lineP > 0f) {
            strokePaint.setStrokeWidth(dp(3.0f));
            strokePaint.setShader(titleGrad);
            float lineY = textBaseY + dp(10f);
            canvas.drawLine(textStartX + dp(6f), lineY, textStartX + dp(6f) + (totalTextW - dp(12f)) * lineP, lineY, strokePaint);
            strokePaint.setShader(null);
        }

        // Active glowing wand beam while writing "Liya Baby"
        if (writeProgress > 0.01f && writeProgress < 0.99f) {
            float penX = clipRight;
            float penY = textBaseY - textSize * 0.36f + (float) Math.sin(writeProgress * Math.PI * 10f) * dp(5f);

            float wandTipX = cx + 62f * u;
            float wandTipY = charCy + 16f * u + (float) Math.sin(floatPhase * 2.1f) * 4f * u;
            strokePaint.setStrokeWidth(dp(1.8f));
            strokePaint.setColor(darkMode ? Color.argb(135, 147, 197, 253) : Color.argb(120, 124, 58, 237));
            canvas.drawLine(wandTipX, wandTipY, penX, penY, strokePaint);

            bgGlowPaint.setShader(new RadialGradient(
                    penX, penY, dp(19f),
                    new int[]{Color.WHITE, Color.argb(185, 244, 114, 182), Color.TRANSPARENT},
                    new float[]{0f, 0.36f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(penX, penY, dp(19f), bgGlowPaint);
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            drawSparkle(canvas, penX, penY, dp(9f), paint);
        }

        // Floating glowing heart once title finishes writing
        if (writeProgress > 0.84f) {
            float ha = (writeProgress - 0.84f) / 0.16f;
            float hx = textStartX + totalTextW + dp(12f);
            float hy = textBaseY - textSize * 0.72f + (float) Math.sin(floatPhase * 2f) * dp(4f);
            paint.setShader(null);
            paint.setColor(Color.argb((int) (245 * ha), 255, 105, 180));
            drawHeart(canvas, hx, hy, dp(8.5f) * (0.82f + 0.22f * ha), paint);
        }
    }

    private void drawLiaPortrait(Canvas canvas, float cx, float cy, float u) {
        float wave = (float) Math.sin(floatPhase * 2.1f) * 5.5f * u;

        // Soft ambient rim shadow behind character
        paint.setShader(null);
        paint.setColor(darkMode ? Color.argb(85, 0, 0, 0) : Color.argb(42, 71, 85, 105));
        oval.set(cx - 56f * u, cy + 78f * u, cx + 56f * u, cy + 92f * u);
        canvas.drawOval(oval, paint);

        // --- 1. Outer Cat-Ear Hoodie Back Silhouette & Ears ---
        LinearGradient hoodGrad = new LinearGradient(
                cx - 60f * u, cy - 78f * u, cx + 60f * u, cy + 48f * u,
                new int[]{Color.parseColor("#C4B5FD"), Color.parseColor("#9B87F5"), Color.parseColor("#7C5AE6")},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        paint.setShader(hoodGrad);

        // Left cat ear (curved organic shape)
        path.reset();
        path.moveTo(cx - 50f * u, cy - 26f * u);
        path.quadTo(cx - 62f * u, cy - 68f * u, cx - 50f * u, cy - 82f * u);
        path.quadTo(cx - 32f * u, cy - 78f * u, cx - 14f * u, cy - 52f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Right cat ear
        path.reset();
        path.moveTo(cx + 50f * u, cy - 26f * u);
        path.quadTo(cx + 62f * u, cy - 68f * u, cx + 50f * u, cy - 82f * u);
        path.quadTo(cx + 32f * u, cy - 78f * u, cx + 14f * u, cy - 52f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Soft plush inner pink cat ears
        LinearGradient earInnerGrad = new LinearGradient(
                cx, cy - 74f * u, cx, cy - 38f * u,
                new int[]{Color.parseColor("#FFD6EC"), Color.parseColor("#F9A8D4"), Color.parseColor("#F472B6")},
                null, Shader.TileMode.CLAMP);
        paint.setShader(earInnerGrad);
        path.reset();
        path.moveTo(cx - 43f * u, cy - 36f * u);
        path.quadTo(cx - 51f * u, cy - 62f * u, cx - 44f * u, cy - 71f * u);
        path.quadTo(cx - 31f * u, cy - 67f * u, cx - 22f * u, cy - 49f * u);
        path.close();
        canvas.drawPath(path, paint);
        path.reset();
        path.moveTo(cx + 43f * u, cy - 36f * u);
        path.quadTo(cx + 51f * u, cy - 62f * u, cx + 44f * u, cy - 71f * u);
        path.quadTo(cx + 31f * u, cy - 67f * u, cx + 22f * u, cy - 49f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Rounded outer hood
        paint.setShader(hoodGrad);
        oval.set(cx - 60f * u, cy - 60f * u, cx + 60f * u, cy + 44f * u);
        canvas.drawOval(oval, paint);

        // Inner dark hood depth shadow around hair
        paint.setShader(new RadialGradient(
                cx, cy - 8f * u, 56f * u,
                new int[]{Color.parseColor("#2E1F4F"), Color.parseColor("#5B459E"), Color.parseColor("#7C63C9")},
                new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        oval.set(cx - 51f * u, cy - 48f * u, cx + 51f * u, cy + 40f * u);
        canvas.drawOval(oval, paint);

        // --- 2. Back Flowing Dark Chestnut Hair ---
        LinearGradient hairGrad = new LinearGradient(
                cx, cy - 52f * u, cx, cy + 46f * u,
                new int[]{Color.parseColor("#4B314E"), Color.parseColor("#2D1E34"), Color.parseColor("#1D1325")},
                null, Shader.TileMode.CLAMP);
        paint.setShader(hairGrad);
        path.reset();
        path.moveTo(cx - 46f * u, cy - 18f * u);
        path.quadTo(cx - 56f * u, cy + 20f * u, cx - 42f * u, cy + 48f * u);
        path.lineTo(cx + 42f * u, cy + 48f * u);
        path.quadTo(cx + 56f * u, cy + 20f * u, cx + 46f * u, cy - 18f * u);
        path.close();
        canvas.drawPath(path, paint);

        // --- 3. Sculpted Hoodie Torso & Shoulders ---
        LinearGradient torsoGrad = new LinearGradient(
                cx - 52f * u, cy + 30f * u, cx + 52f * u, cy + 88f * u,
                new int[]{Color.parseColor("#B6A2FF"), Color.parseColor("#8B72F2"), Color.parseColor("#6D4FE0")},
                null, Shader.TileMode.CLAMP);
        paint.setShader(torsoGrad);
        path.reset();
        path.moveTo(cx - 24f * u, cy + 34f * u);
        path.cubicTo(cx - 54f * u, cy + 38f * u, cx - 58f * u, cy + 62f * u, cx - 48f * u, cy + 86f * u);
        path.lineTo(cx + 48f * u, cy + 86f * u);
        path.cubicTo(cx + 58f * u, cy + 62f * u, cx + 54f * u, cy + 38f * u, cx + 24f * u, cy + 34f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Hoodie collar rim & soft fold highlight
        paint.setShader(null);
        paint.setColor(Color.parseColor("#DDD6FE"));
        oval.set(cx - 26f * u, cy + 29f * u, cx + 26f * u, cy + 48f * u);
        canvas.drawOval(oval, paint);

        // Subtle satin hoodie drawstrings with pearl tips
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStrokeWidth(dp(2.0f));
        canvas.drawLine(cx - 12f * u, cy + 42f * u, cx - 13f * u, cy + 62f * u, strokePaint);
        canvas.drawLine(cx + 12f * u, cy + 42f * u, cx + 13f * u, cy + 62f * u, strokePaint);
        paint.setColor(Color.parseColor("#F9A8D4"));
        canvas.drawCircle(cx - 13f * u, cy + 63f * u, 2.8f * u, paint);
        canvas.drawCircle(cx + 13f * u, cy + 63f * u, 2.8f * u, paint);

        // Small glowing neck under chin
        paint.setColor(Color.parseColor("#F6C7BE"));
        oval.set(cx - 9f * u, cy + 28f * u, cx + 9f * u, cy + 43f * u);
        canvas.drawRoundRect(oval, 6f * u, 6f * u, paint);

        // --- 4. Delicate Waving Hands + Mini Heart & Magic Wand ---
        // Left arm cuff + soft finger-heart hand
        paint.setShader(torsoGrad);
        oval.set(cx - 64f * u, cy + 38f * u - wave * 0.25f, cx - 34f * u, cy + 64f * u - wave * 0.25f);
        canvas.drawRoundRect(oval, 13f * u, 13f * u, paint);
        paint.setShader(new RadialGradient(
                cx - 50f * u, cy + 38f * u - wave * 0.35f, 14f * u,
                new int[]{Color.parseColor("#FFF0EC"), Color.parseColor("#F9D2C9")},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx - 49f * u, cy + 38f * u - wave * 0.35f, 10.5f * u, paint);
        // Floating rosy heart above left hand
        paint.setShader(null);
        paint.setColor(Color.parseColor("#FF79C6"));
        drawHeart(canvas, cx - 60f * u, cy + 16f * u - wave * 0.45f, 9.5f * u, paint);
        paint.setColor(Color.argb(190, 255, 255, 255));
        canvas.drawCircle(cx - 63f * u, cy + 13f * u - wave * 0.45f, 1.8f * u, paint);

        // Right arm cuff + hand holding heart-tipped sparkle wand
        paint.setShader(torsoGrad);
        oval.set(cx + 34f * u, cy + 32f * u + wave * 0.3f, cx + 64f * u, cy + 58f * u + wave * 0.3f);
        canvas.drawRoundRect(oval, 13f * u, 13f * u, paint);

        float handRx = cx + 52f * u;
        float handRy = cy + 30f * u + wave * 0.35f;
        // Wand stick
        strokePaint.setColor(Color.parseColor("#FDE68A"));
        strokePaint.setStrokeWidth(dp(2.6f));
        canvas.drawLine(handRx, handRy, cx + 64f * u, cy + 12f * u + wave * 0.45f, strokePaint);
        // Wand glowing tip star
        bgGlowPaint.setShader(new RadialGradient(
                cx + 64f * u, cy + 12f * u + wave * 0.45f, 14f * u,
                new int[]{Color.WHITE, Color.argb(160, 244, 114, 182), Color.TRANSPARENT},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx + 64f * u, cy + 12f * u + wave * 0.45f, 14f * u, bgGlowPaint);
        paint.setShader(null);
        paint.setColor(Color.parseColor("#FFF5F9"));
        drawSparkle(canvas, cx + 64f * u, cy + 12f * u + wave * 0.45f, 7.2f * u, paint);

        paint.setShader(new RadialGradient(
                handRx, handRy, 13f * u,
                new int[]{Color.parseColor("#FFF0EC"), Color.parseColor("#F9D2C9")},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(handRx, handRy, 10.5f * u, paint);

        // --- 5. Soft Sculpted Anime Face (Tapered Cheeks & Chin) ---
        RadialGradient skinGrad = new RadialGradient(
                cx, cy - 2f * u, 48f * u,
                new int[]{Color.parseColor("#FFF4F0"), Color.parseColor("#FFE4DC"), Color.parseColor("#F6C9BF")},
                new float[]{0f, 0.70f, 1f}, Shader.TileMode.CLAMP);
        paint.setShader(skinGrad);
        path.reset();
        path.moveTo(cx - 40f * u, cy - 16f * u);
        path.cubicTo(cx - 42f * u, cy - 42f * u, cx + 42f * u, cy - 42f * u, cx + 40f * u, cy - 16f * u);
        path.cubicTo(cx + 41f * u, cy + 14f * u, cx + 22f * u, cy + 32f * u, cx, cy + 34f * u);
        path.cubicTo(cx - 22f * u, cy + 32f * u, cx - 41f * u, cy + 14f * u, cx - 40f * u, cy - 16f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Subtle warm jawline outline
        strokePaint.setColor(Color.argb(65, 180, 105, 105));
        strokePaint.setStrokeWidth(dp(1.1f));
        canvas.drawPath(path, strokePaint);

        // Soft diffused rosy cheeks
        paint.setShader(new RadialGradient(
                cx - 24f * u, cy + 11f * u, 13f * u,
                new int[]{Color.argb(125, 255, 130, 168), Color.TRANSPARENT},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx - 24f * u, cy + 11f * u, 13f * u, paint);
        paint.setShader(new RadialGradient(
                cx + 24f * u, cy + 11f * u, 13f * u,
                new int[]{Color.argb(125, 255, 130, 168), Color.TRANSPARENT},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx + 24f * u, cy + 11f * u, 13f * u, paint);

        // --- 6. Expressive Realistic Anime Eyes (Clearly visible below raised bangs!) ---
        boolean blinking = (floatPhase > 5.78f && floatPhase < 6.08f);
        float eyeY = cy + 1.5f * u;
        float lx = cx - 17f * u;
        float rx = cx + 17f * u;

        // Soft eyebrows above eyes
        strokePaint.setColor(Color.parseColor("#472C42"));
        strokePaint.setStrokeWidth(dp(1.5f));
        auxPath.reset();
        auxPath.moveTo(lx - 9f * u, eyeY - 12f * u);
        auxPath.quadTo(lx, eyeY - 15.5f * u, lx + 8f * u, eyeY - 12.5f * u);
        canvas.drawPath(auxPath, strokePaint);
        auxPath.reset();
        auxPath.moveTo(rx - 8f * u, eyeY - 12.5f * u);
        auxPath.quadTo(rx, eyeY - 15.5f * u, rx + 9f * u, eyeY - 12f * u);
        canvas.drawPath(auxPath, strokePaint);

        if (blinking) {
            strokePaint.setColor(Color.parseColor("#2A1B33"));
            strokePaint.setStrokeWidth(dp(2.5f));
            oval.set(lx - 9f * u, eyeY - 3f * u, lx + 9f * u, eyeY + 7f * u);
            canvas.drawArc(oval, 15f, 150f, false, strokePaint);
            oval.set(rx - 9f * u, eyeY - 3f * u, rx + 9f * u, eyeY + 7f * u);
            canvas.drawArc(oval, 15f, 150f, false, strokePaint);
        } else {
            // Left detailed sparkly anime eye
            drawDetailedEye(canvas, lx, eyeY, u, true);
            // Right cheerful gentle wink OR second luminous eye! (Wink with thick curved lashes looks adorable)
            strokePaint.setColor(Color.parseColor("#2A1B33"));
            strokePaint.setStrokeWidth(dp(2.9f));
            oval.set(rx - 10f * u, eyeY - 6f * u, rx + 10f * u, eyeY + 10f * u);
            canvas.drawArc(oval, 195f, 150f, false, strokePaint);
            // Delicate wing lash on winking eye
            strokePaint.setStrokeWidth(dp(1.8f));
            canvas.drawLine(rx + 8.5f * u, eyeY - 1f * u, rx + 12.5f * u, eyeY - 4f * u, strokePaint);
        }

        // Tiny delicate button nose
        paint.setShader(null);
        paint.setColor(Color.argb(95, 195, 120, 118));
        canvas.drawCircle(cx, cy + 9.5f * u, 1.5f * u, paint);

        // Warm glossy smiling mouth
        path.reset();
        path.moveTo(cx - 8.5f * u, cy + 16.5f * u);
        path.quadTo(cx, cy + 26.5f * u, cx + 8.5f * u, cy + 16.5f * u);
        path.quadTo(cx, cy + 19.0f * u, cx - 8.5f * u, cy + 16.5f * u);
        path.close();
        paint.setShader(new LinearGradient(
                cx, cy + 16f * u, cx, cy + 25f * u,
                new int[]{Color.parseColor("#EC4899"), Color.parseColor("#FB7185")},
                null, Shader.TileMode.CLAMP));
        canvas.drawPath(path, paint);
        paint.setShader(null);
        // Cute tiny inner tongue highlight
        paint.setColor(Color.parseColor("#FDA4AF"));
        oval.set(cx - 4.2f * u, cy + 19.8f * u, cx + 4.2f * u, cy + 23.6f * u);
        canvas.drawOval(oval, paint);

        // --- 7. Properly Raised Feathered Hair Bangs + Side Locks Framing Cheeks ---
        paint.setShader(hairGrad);
        // Left flowing side lock
        path.reset();
        path.moveTo(cx - 38f * u, cy - 28f * u);
        path.quadTo(cx - 48f * u, cy + 8f * u, cx - 35f * u, cy + 36f * u);
        path.quadTo(cx - 31f * u, cy + 12f * u, cx - 30f * u, cy - 20f * u);
        path.close();
        canvas.drawPath(path, paint);
        // Right flowing side lock
        path.reset();
        path.moveTo(cx + 38f * u, cy - 28f * u);
        path.quadTo(cx + 48f * u, cy + 8f * u, cx + 35f * u, cy + 36f * u);
        path.quadTo(cx + 31f * u, cy + 12f * u, cx + 30f * u, cy - 20f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Feathered bangs sculpted cleanly ABOVE eyes (y <= cy - 13u so both eyes stay 100% bright & clear!)
        path.reset();
        path.moveTo(cx - 42f * u, cy - 18f * u);
        path.quadTo(cx - 40f * u, cy - 48f * u, cx, cy - 49f * u);
        path.quadTo(cx + 40f * u, cy - 48f * u, cx + 42f * u, cy - 18f * u);
        path.quadTo(cx + 30f * u, cy - 26f * u, cx + 22f * u, cy - 16f * u);
        path.quadTo(cx + 12f * u, cy - 29f * u, cx + 3f * u, cy - 15f * u);
        path.quadTo(cx - 9f * u, cy - 28f * u, cx - 20f * u, cy - 16f * u);
        path.quadTo(cx - 31f * u, cy - 26f * u, cx - 42f * u, cy - 18f * u);
        path.close();
        canvas.drawPath(path, paint);

        // Soft glossy anime hair highlight arcs
        strokePaint.setColor(Color.argb(120, 216, 180, 254));
        strokePaint.setStrokeWidth(dp(2.2f));
        oval.set(cx - 28f * u, cy - 36f * u, cx - 6f * u, cy - 24f * u);
        canvas.drawArc(oval, 195f, 115f, false, strokePaint);
        oval.set(cx + 6f * u, cy - 36f * u, cx + 28f * u, cy - 24f * u);
        canvas.drawArc(oval, 225f, 115f, false, strokePaint);

        // --- 8. Glowing Crystal Crown / Tiara ---
        paint.setShader(new LinearGradient(
                cx - 18f * u, cy - 82f * u, cx + 18f * u, cy - 55f * u,
                new int[]{Color.parseColor("#FDE047"), Color.parseColor("#F472B6"), Color.parseColor("#C084FC")},
                null, Shader.TileMode.CLAMP));
        path.reset();
        path.moveTo(cx - 17f * u, cy - 55f * u);
        path.lineTo(cx - 21f * u, cy - 72f * u);
        path.lineTo(cx - 7f * u, cy - 63f * u);
        path.lineTo(cx, cy - 80f * u);
        path.lineTo(cx + 7f * u, cy - 63f * u);
        path.lineTo(cx + 21f * u, cy - 72f * u);
        path.lineTo(cx + 17f * u, cy - 55f * u);
        path.close();
        canvas.drawPath(path, paint);
        paint.setShader(null);
        // Tiny crown jewel pearls
        paint.setColor(Color.WHITE);
        canvas.drawCircle(cx, cy - 81f * u, 2.5f * u, paint);
        canvas.drawCircle(cx - 21f * u, cy - 73f * u, 1.9f * u, paint);
        canvas.drawCircle(cx + 21f * u, cy - 73f * u, 1.9f * u, paint);
        paint.setColor(Color.parseColor("#60A5FA"));
        canvas.drawCircle(cx, cy - 62f * u, 2.8f * u, paint);
    }

    private void drawDetailedEye(Canvas canvas, float ex, float ey, float u, boolean isLeft) {
        // White sclera
        paint.setShader(null);
        paint.setColor(Color.WHITE);
        oval.set(ex - 10.5f * u, ey - 10.5f * u, ex + 10.5f * u, ey + 10.5f * u);
        canvas.drawOval(oval, paint);

        // Multi-stop jewel iris gradient (deep indigo -> violet -> luminous rose-cyan)
        paint.setShader(new LinearGradient(
                ex, ey - 8.5f * u, ex, ey + 9.5f * u,
                new int[]{Color.parseColor("#1E1B4B"), Color.parseColor("#5B21B6"), Color.parseColor("#C084FC"), Color.parseColor("#F9A8D4")},
                new float[]{0f, 0.42f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        oval.set(ex - 8.2f * u, ey - 8.5f * u, ex + 8.2f * u, ey + 9.2f * u);
        canvas.drawOval(oval, paint);

        // Deep pupil
        paint.setShader(null);
        paint.setColor(Color.parseColor("#130C24"));
        oval.set(ex - 4.0f * u, ey - 3.6f * u, ex + 4.0f * u, ey + 4.8f * u);
        canvas.drawOval(oval, paint);

        // Lower soft luminous reflection crescent
        paint.setColor(Color.argb(175, 255, 210, 240));
        oval.set(ex - 4.5f * u, ey + 3.8f * u, ex + 4.5f * u, ey + 7.5f * u);
        canvas.drawOval(oval, paint);

        // Triple crisp white catchlights
        paint.setColor(Color.WHITE);
        canvas.drawCircle(ex - 3.6f * u, ey - 4.0f * u, 3.1f * u, paint);
        canvas.drawCircle(ex + 3.4f * u, ey + 2.2f * u, 1.5f * u, paint);
        canvas.drawCircle(ex + 2.2f * u, ey - 4.6f * u, 1.1f * u, paint);

        // Thick sculpted upper lash line with subtle outer wing
        strokePaint.setColor(Color.parseColor("#24152D"));
        strokePaint.setStrokeWidth(dp(2.9f));
        oval.set(ex - 11f * u, ey - 11.2f * u, ex + 11f * u, ey + 8f * u);
        canvas.drawArc(oval, 192f, 156f, false, strokePaint);

        strokePaint.setStrokeWidth(dp(1.6f));
        float wingDir = isLeft ? -1f : 1f;
        canvas.drawLine(ex + wingDir * 9.5f * u, ey - 4.0f * u, ex + wingDir * 13.5f * u, ey - 7.0f * u, strokePaint);
        // Subtle soft lower lash shadow
        strokePaint.setColor(Color.argb(95, 70, 42, 72));
        strokePaint.setStrokeWidth(dp(1.0f));
        oval.set(ex - 7f * u, ey + 4f * u, ex + 7f * u, ey + 10f * u);
        canvas.drawArc(oval, 25f, 130f, false, strokePaint);
    }

    private void drawSparkle(Canvas canvas, float x, float y, float size, Paint p) {
        auxPath.reset();
        auxPath.moveTo(x, y - size);
        auxPath.quadTo(x + size * 0.2f, y - size * 0.2f, x + size, y);
        auxPath.quadTo(x + size * 0.2f, y + size * 0.2f, x, y + size);
        auxPath.quadTo(x - size * 0.2f, y + size * 0.2f, x - size, y);
        auxPath.quadTo(x - size * 0.2f, y - size * 0.2f, x, y - size);
        auxPath.close();
        canvas.drawPath(auxPath, p);
    }

    private void drawHeart(Canvas canvas, float cx, float cy, float s, Paint p) {
        auxPath.reset();
        auxPath.moveTo(cx, cy + s * 0.55f);
        auxPath.cubicTo(cx - s * 1.15f, cy - s * 0.15f, cx - s * 0.65f, cy - s * 1.05f, cx, cy - s * 0.35f);
        auxPath.cubicTo(cx + s * 0.65f, cy - s * 1.05f, cx + s * 1.15f, cy - s * 0.15f, cx, cy + s * 0.55f);
        auxPath.close();
        canvas.drawPath(auxPath, p);
    }
}
