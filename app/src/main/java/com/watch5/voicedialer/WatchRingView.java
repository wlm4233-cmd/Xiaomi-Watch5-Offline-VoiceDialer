package com.watch5.voicedialer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Watch 5 AMOLED circular aurora rim (v4 design):
 * - Vivid luminous outer ring + smooth radial inward fade into pure OLED black
 * - LISTENING: bright rotating sky-blue conic ring with voice-reactive pulse
 * - DECODING / SUCCESS: smooth 320ms cross-fade into bright rotating rainbow ring
 * - WARN (retry): soft calm blue ring (no yellow!)
 * - ERROR (emergency blocked): soft coral-red ring
 */
public class WatchRingView extends View {

    public enum Mode {
        LISTENING,
        DECODING,
        SUCCESS,
        WARN,
        ERROR
    }

    private static final int[] BLUE_COLORS = {
            0xFF38BDF8, 0xFF3B82F6, 0xFF0EA5E9, 0xFF60A5FA, 0xFF38BDF8
    };
    private static final int[] RAINBOW_COLORS = {
            0xFF38BDF8, 0xFF818CF8, 0xFFE879F9, 0xFFFB7185, 0xFFFBBF24, 0xFF34D399, 0xFF38BDF8
    };
    private static final int[] ERROR_COLORS = {
            0xFFF87171, 0xFFEF4444, 0xFFFB7185, 0xFFF87171
    };

    private final Paint ringFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rainbowFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Mode mode = Mode.LISTENING;
    private float bloomProgress = 0f;
    private float breathPhase = 0f;
    private float blueAngle = 0f;
    private float rainbowAngle = 0f;
    private float rainbowBlend = 0f; // 0 = blue ring, 1 = rainbow ring
    private float targetAlphaScale = 1f;
    private float currentAlphaScale = 1f;
    private float targetVoiceLevel = 0f;
    private float smoothVoiceLevel = 0f;

    private SweepGradient blueShader;
    private SweepGradient rainbowShader;
    private SweepGradient errorShader;
    private RadialGradient inwardMaskShader;

    private ValueAnimator bloomAnimator;
    private ValueAnimator breathAnimator;
    private ValueAnimator blueSpinAnimator;
    private ValueAnimator rainbowSpinAnimator;
    private ValueAnimator modeBlendAnimator;
    private ValueAnimator alphaScaleAnimator;

    public WatchRingView(Context context) {
        super(context);
        init();
    }

    public WatchRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        ringFillPaint.setStyle(Paint.Style.FILL);
        rainbowFillPaint.setStyle(Paint.Style.FILL);
        maskPaint.setStyle(Paint.Style.FILL);

        bloomAnimator = ValueAnimator.ofFloat(0f, 1f);
        bloomAnimator.setDuration(380);
        bloomAnimator.setInterpolator(new DecelerateInterpolator(2.0f));
        bloomAnimator.addUpdateListener(a -> {
            bloomProgress = (float) a.getAnimatedValue();
            invalidate();
        });

        breathAnimator = ValueAnimator.ofFloat(0f, 1f);
        breathAnimator.setDuration(1900);
        breathAnimator.setRepeatCount(ValueAnimator.INFINITE);
        breathAnimator.setRepeatMode(ValueAnimator.REVERSE);
        breathAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        breathAnimator.addUpdateListener(a -> {
            breathPhase = (float) a.getAnimatedValue();
            smoothVoiceLevel += (targetVoiceLevel - smoothVoiceLevel) * 0.25f;
            targetVoiceLevel *= 0.87f;
            invalidate();
        });

        blueSpinAnimator = ValueAnimator.ofFloat(0f, 360f);
        blueSpinAnimator.setDuration(4200);
        blueSpinAnimator.setRepeatCount(ValueAnimator.INFINITE);
        blueSpinAnimator.setInterpolator(new LinearInterpolator());
        blueSpinAnimator.addUpdateListener(a -> blueAngle = (float) a.getAnimatedValue());

        rainbowSpinAnimator = ValueAnimator.ofFloat(0f, 360f);
        rainbowSpinAnimator.setDuration(2000);
        rainbowSpinAnimator.setRepeatCount(ValueAnimator.INFINITE);
        rainbowSpinAnimator.setInterpolator(new LinearInterpolator());
        rainbowSpinAnimator.addUpdateListener(a -> {
            rainbowAngle = (float) a.getAnimatedValue();
            if (rainbowBlend > 0.01f) {
                invalidate();
            }
        });
    }

    public void setMode(Mode newMode) {
        if (this.mode == newMode) {
            return;
        }
        this.mode = newMode;

        float targetRainbow = (newMode == Mode.DECODING || newMode == Mode.SUCCESS) ? 1f : 0f;
        targetAlphaScale = (newMode == Mode.WARN) ? 0.65f : 1.0f;

        if (modeBlendAnimator != null) modeBlendAnimator.cancel();
        modeBlendAnimator = ValueAnimator.ofFloat(rainbowBlend, targetRainbow);
        modeBlendAnimator.setDuration(320);
        modeBlendAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        modeBlendAnimator.addUpdateListener(a -> {
            rainbowBlend = (float) a.getAnimatedValue();
            invalidate();
        });
        modeBlendAnimator.start();

        if (alphaScaleAnimator != null) alphaScaleAnimator.cancel();
        alphaScaleAnimator = ValueAnimator.ofFloat(currentAlphaScale, targetAlphaScale);
        alphaScaleAnimator.setDuration(280);
        alphaScaleAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        alphaScaleAnimator.addUpdateListener(a -> {
            currentAlphaScale = (float) a.getAnimatedValue();
            invalidate();
        });
        alphaScaleAnimator.start();
    }

    public void updateVoiceLevel(float level01) {
        if (level01 < 0f) level01 = 0f;
        if (level01 > 1f) level01 = 1f;
        if (level01 > targetVoiceLevel) {
            targetVoiceLevel = level01;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (bloomAnimator != null && !bloomAnimator.isStarted()) bloomAnimator.start();
        if (breathAnimator != null && !breathAnimator.isStarted()) breathAnimator.start();
        if (blueSpinAnimator != null && !blueSpinAnimator.isStarted()) blueSpinAnimator.start();
        if (rainbowSpinAnimator != null && !rainbowSpinAnimator.isStarted()) rainbowSpinAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (bloomAnimator != null) bloomAnimator.cancel();
        if (breathAnimator != null) breathAnimator.cancel();
        if (blueSpinAnimator != null) blueSpinAnimator.cancel();
        if (rainbowSpinAnimator != null) rainbowSpinAnimator.cancel();
        if (modeBlendAnimator != null) modeBlendAnimator.cancel();
        if (alphaScaleAnimator != null) alphaScaleAnimator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(cx, cy);
        if (r <= 0f) return;

        blueShader = new SweepGradient(cx, cy, BLUE_COLORS, null);
        rainbowShader = new SweepGradient(cx, cy, RAINBOW_COLORS, null);
        errorShader = new SweepGradient(cx, cy, ERROR_COLORS, null);

        // Bright luminous outer edge (96%..100%) smoothly fading inward to pure black center (0%..56%)
        inwardMaskShader = new RadialGradient(
                cx, cy, r,
                new int[]{
                        0xFF000000, // pure OLED black center
                        0xFA000000, // 56%
                        0xC8000000, // 74% (soft inner glow transition)
                        0x38000000, // 90% (rich rim glow)
                        0x00000000  // 97%..100% (vivid bright outer ring!)
                },
                new float[]{0f, 0.56f, 0.74f, 0.90f, 0.97f},
                Shader.TileMode.CLAMP
        );
        maskPaint.setShader(inwardMaskShader);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() * 0.5f;
        float cy = getHeight() * 0.5f;
        float r = Math.min(cx, cy);
        if (r <= 0f || blueShader == null || inwardMaskShader == null) return;

        float pulse = (mode == Mode.LISTENING)
                ? (0.82f + 0.14f * breathPhase + 0.14f * smoothVoiceLevel)
                : (0.92f + 0.08f * breathPhase);
        float master = bloomProgress * currentAlphaScale * Math.min(1.0f, pulse);

        // 1. Base bright blue (or soft error) conic layer
        float baseWeight = 1f - rainbowBlend;
        if (baseWeight > 0.01f) {
            ringFillPaint.setShader(mode == Mode.ERROR ? errorShader : blueShader);
            ringFillPaint.setAlpha(Math.min(255, Math.round(255f * master * baseWeight)));
            canvas.save();
            canvas.rotate(blueAngle, cx, cy);
            canvas.drawCircle(cx, cy, r, ringFillPaint);
            canvas.restore();
        }

        // 2. Bright rotating rainbow conic layer (smoothly cross-fades in during DECODING / SUCCESS)
        if (rainbowBlend > 0.01f) {
            rainbowFillPaint.setShader(rainbowShader);
            rainbowFillPaint.setAlpha(Math.min(255, Math.round(255f * bloomProgress * rainbowBlend)));
            canvas.save();
            canvas.rotate(rainbowAngle, cx, cy);
            canvas.drawCircle(cx, cy, r, rainbowFillPaint);
            canvas.restore();
        }

        // 3. Radial inward-fade mask: keeps outer rim vivid bright while fading smoothly to pure black center
        canvas.drawCircle(cx, cy, r, maskPaint);
    }
}
