package com.angkor.beta;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Random;

/**
 * Lightweight floating light particles and subtle breathing ambient lighting matched to the
 * active ThemeManager palette. Automatically pauses when hidden.
 */
public class NeonParticleView extends View {

    private static final int PARTICLE_COUNT = 24;

    private static final class Particle {
        float xNorm;
        float yNorm;
        float radiusDp;
        float speedNorm;
        float driftPhase;
        int alpha;
        int color;
        int colorSlot;
    }

    private final Particle[] particles = new Particle[PARTICLE_COUNT];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaintTop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaintBottom = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random(2026L);

    private ThemeManager.AppTheme currentTheme = ThemeManager.DEFAULT_THEME;
    private RadialGradient topAmbientGradient;
    private RadialGradient bottomAmbientGradient;
    private long lastFrameNanos = 0L;
    private float globalTime = 0f;
    private boolean attached = false;
    private boolean animating = false;
    private boolean ambientOnly = false;

    public NeonParticleView(Context context) {
        super(context);
        init();
    }

    public NeonParticleView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public NeonParticleView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            Particle p = new Particle();
            p.xNorm = random.nextFloat();
            p.yNorm = random.nextFloat();
            p.radiusDp = 1.0f + random.nextFloat() * 1.7f;
            p.speedNorm = 0.011f + random.nextFloat() * 0.022f;
            p.driftPhase = random.nextFloat() * 6.283f;
            p.alpha = 56 + random.nextInt(122);
            p.colorSlot = i % 3;
            particles[i] = p;
        }
        applyParticlePalette(currentTheme);
    }

    public void setTheme(ThemeManager.AppTheme theme) {
        ThemeManager.AppTheme safe = theme != null ? theme : ThemeManager.DEFAULT_THEME;
        if (this.currentTheme == safe && topAmbientGradient != null) {
            return;
        }
        this.currentTheme = safe;
        applyParticlePalette(safe);
        rebuildAmbientGradients(getWidth(), getHeight());
        invalidate();
    }

    /**
     * When true (Material Design mode), pauses continuous particle animation and renders only
     * a static subtle tonal backdrop for minimal GPU/CPU overhead.
     */
    public void setAmbientOnly(boolean ambientOnly) {
        if (this.ambientOnly == ambientOnly) {
            return;
        }
        this.ambientOnly = ambientOnly;
        updateAnimatingState();
        invalidate();
    }

    public boolean isAmbientOnly() {
        return ambientOnly;
    }

    private void applyParticlePalette(ThemeManager.AppTheme theme) {
        for (Particle p : particles) {
            if (p.colorSlot == 0) {
                p.color = theme.particle1;
            } else if (p.colorSlot == 1) {
                p.color = theme.particle2;
            } else {
                p.color = theme.particle3;
            }
        }
    }

    private void rebuildAmbientGradients(int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int fadeOut = ThemeManager.adjustAlpha(currentTheme.bgSolid, 0f);
        topAmbientGradient = new RadialGradient(
                w * 0.50f,
                h * 0.30f,
                Math.max(w, h) * 0.50f,
                new int[]{currentTheme.ambientTop, ThemeManager.adjustAlpha(currentTheme.accent, 0.08f), fadeOut},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP
        );
        ambientPaintTop.setShader(topAmbientGradient);

        bottomAmbientGradient = new RadialGradient(
                w * 0.50f,
                h * 0.78f,
                Math.max(w, h) * 0.44f,
                new int[]{currentTheme.ambientBottom, ThemeManager.adjustAlpha(currentTheme.accentBright, 0.06f), fadeOut},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP
        );
        ambientPaintBottom.setShader(bottomAmbientGradient);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildAmbientGradients(w, h);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        updateAnimatingState();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        animating = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateAnimatingState();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateAnimatingState();
    }

    private void updateAnimatingState() {
        boolean shouldAnimate = !ambientOnly && attached && getWindowVisibility() == VISIBLE && getVisibility() == VISIBLE;
        if (shouldAnimate && !animating) {
            animating = true;
            lastFrameNanos = System.nanoTime();
            postInvalidateOnAnimation();
        } else if (!shouldAnimate) {
            animating = false;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        if (ambientOnly) {
            if (topAmbientGradient != null) {
                ambientPaintTop.setAlpha(currentTheme.isLight ? 45 : 70);
                canvas.drawRect(0f, 0f, w, h, ambientPaintTop);
            }
            if (bottomAmbientGradient != null) {
                ambientPaintBottom.setAlpha(currentTheme.isLight ? 30 : 48);
                canvas.drawRect(0f, 0f, w, h, ambientPaintBottom);
            }
            return;
        }

        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : Math.min(0.05f, (now - lastFrameNanos) / 1_000_000_000f);
        lastFrameNanos = now;
        globalTime += dt;

        if (topAmbientGradient != null) {
            float breath = 0.55f + 0.45f * (float) Math.sin(globalTime * 0.68f);
            ambientPaintTop.setAlpha((int) (breath * (currentTheme.isLight ? 120f : 185f)));
            canvas.drawRect(0f, 0f, w, h, ambientPaintTop);
        }
        if (bottomAmbientGradient != null) {
            float breathBottom = 0.50f + 0.50f * (float) Math.cos(globalTime * 0.54f);
            ambientPaintBottom.setAlpha((int) (breathBottom * (currentTheme.isLight ? 95f : 145f)));
            canvas.drawRect(0f, 0f, w, h, ambientPaintBottom);
        }

        float density = getResources().getDisplayMetrics().density;
        float alphaScale = currentTheme.isLight ? 0.48f : 1.0f;

        for (Particle p : particles) {
            p.yNorm -= p.speedNorm * dt;
            if (p.yNorm < -0.04f) {
                p.yNorm = 1.04f;
                p.xNorm = random.nextFloat();
            }
            float sway = (float) Math.sin(globalTime * 0.72f + p.driftPhase) * 0.016f;
            float cx = (p.xNorm + sway) * w;
            float cy = p.yNorm * h;
            float r = p.radiusDp * density;
            float twinkle = 0.72f + 0.28f * (float) Math.sin(globalTime * 1.9f + p.driftPhase);
            int a = Math.round(p.alpha * twinkle * alphaScale);

            paint.setColor(p.color);
            paint.setAlpha(a / 4);
            canvas.drawCircle(cx, cy, r * 3.4f, paint);

            paint.setAlpha(a);
            canvas.drawCircle(cx, cy, r, paint);
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }
}
