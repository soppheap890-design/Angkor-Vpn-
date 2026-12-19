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
 * Lightweight ambient particles and subtle breathing neon-blue backlight over the Khmer temple
 * artwork. Optimized for smooth rendering on mid-range devices (e.g. Redmi 10) with no BlurMaskFilter
 * and automatic pause when hidden.
 */
public class NeonParticleView extends View {

    private static final int PARTICLE_COUNT = 22;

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
    private final Paint ambientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random(2026L);

    private RadialGradient ambientGradient;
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
            p.radiusDp = 1.0f + random.nextFloat() * 1.6f;
            p.speedNorm = 0.010f + random.nextFloat() * 0.020f;
            p.driftPhase = random.nextFloat() * 6.283f;
            p.alpha = 52 + random.nextInt(108);
            int roll = i % 7;
            if (roll == 0) {
                p.color = 0xFFD8BD83; // Occasional faint soft-gold Rumduol dust mote
            } else if (roll % 2 == 0) {
                p.color = 0xFF38BDF8; // Light cyan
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
            float cx = w * 0.5f;
            float cy = h * 0.34f;
            float radius = Math.max(w, h) * 0.52f;
            ambientGradient = new RadialGradient(
                    cx,
                    cy,
                    radius,
                    new int[]{0x28168BFF, 0x12123B75, 0x0005070D},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP
            );
            ambientPaint.setShader(ambientGradient);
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

        // Gentle breathing ambient temple light behind the centerpiece
        if (ambientGradient != null) {
            float breath = 0.55f + 0.45f * (float) Math.sin(globalTime * 0.62f);
            float driftY = (float) Math.sin(globalTime * 0.31f) * (h * 0.018f);
            canvas.save();
            canvas.translate(0f, driftY);
            ambientPaint.setAlpha((int) (breath * 155f));
            canvas.drawRect(0f, -driftY, w, h - driftY, ambientPaint);
            canvas.restore();
        }

        float density = getResources().getDisplayMetrics().density;

        for (Particle p : particles) {
            p.yNorm -= p.speedNorm * dt;
            if (p.yNorm < -0.04f) {
                p.yNorm = 1.04f;
                p.xNorm = random.nextFloat();
            }
            float sway = (float) Math.sin(globalTime * 0.65f + p.driftPhase) * 0.014f;
            float cx = (p.xNorm + sway) * w;
            float cy = p.yNorm * h;
            float r = p.radiusDp * density;

            paint.setColor(p.color);
            paint.setAlpha(p.alpha / 4);
            canvas.drawCircle(cx, cy, r * 3.1f, paint);

            paint.setAlpha(p.alpha);
            canvas.drawCircle(cx, cy, r, paint);
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }
}
