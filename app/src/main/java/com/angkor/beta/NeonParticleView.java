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
 * Lightweight floating light particles and subtle breathing Blue/Cyan RGB ambient temple lighting.
 * Optimized for smooth rendering on mid-range devices (e.g. Redmi 10) with no BlurMaskFilter
 * and automatic pause when hidden.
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
    }

    private final Particle[] particles = new Particle[PARTICLE_COUNT];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaintBlue = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaintCyan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random(2026L);

    private RadialGradient blueAmbientGradient;
    private RadialGradient cyanAmbientGradient;
    private long lastFrameNanos = 0L;
    private float globalTime = 0f;
    private boolean attached = false;
    private boolean animating = false;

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
            int roll = i % 3;
            if (roll == 0) {
                p.color = 0xFF7DD3FC; // Ice blue
            } else if (roll == 1) {
                p.color = 0xFF38BDF8; // Electric cyan
            } else {
                p.color = 0xFF168BFF; // Neon blue
            }
            particles[i] = p;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            blueAmbientGradient = new RadialGradient(
                    w * 0.50f,
                    h * 0.30f,
                    Math.max(w, h) * 0.50f,
                    new int[]{0x33168BFF, 0x16123B75, 0x0005070D},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            );
            ambientPaintBlue.setShader(blueAmbientGradient);

            cyanAmbientGradient = new RadialGradient(
                    w * 0.50f,
                    h * 0.78f,
                    Math.max(w, h) * 0.44f,
                    new int[]{0x2638BDF8, 0x10168BFF, 0x0005070D},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP
            );
            ambientPaintCyan.setShader(cyanAmbientGradient);
        }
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
        boolean shouldAnimate = attached && getWindowVisibility() == VISIBLE && getVisibility() == VISIBLE;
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

        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : Math.min(0.05f, (now - lastFrameNanos) / 1_000_000_000f);
        lastFrameNanos = now;
        globalTime += dt;

        // Subtle Blue/Cyan ambient temple lighting (Blue/Cyan only)
        if (blueAmbientGradient != null) {
            float breath = 0.55f + 0.45f * (float) Math.sin(globalTime * 0.68f);
            ambientPaintBlue.setAlpha((int) (breath * 185f));
            canvas.drawRect(0f, 0f, w, h, ambientPaintBlue);
        }
        if (cyanAmbientGradient != null) {
            float breathCyan = 0.50f + 0.50f * (float) Math.cos(globalTime * 0.54f);
            ambientPaintCyan.setAlpha((int) (breathCyan * 145f));
            canvas.drawRect(0f, 0f, w, h, ambientPaintCyan);
        }

        float density = getResources().getDisplayMetrics().density;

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
            int a = (int) (p.alpha * twinkle);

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
