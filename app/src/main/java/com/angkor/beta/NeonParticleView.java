package com.angkor.beta;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Random;

/**
 * Renders subtle floating neon blue voxel particles over the 3D Minecraft Angkor Wat backdrop.
 */
public class NeonParticleView extends View {

    private static final int PARTICLE_COUNT = 28;

    private static final class Particle {
        float xNorm;
        float yNorm;
        float sizeDp;
        float speedNorm;
        float driftPhase;
        int alpha;
        boolean bright;
    }

    private final Particle[] particles = new Particle[PARTICLE_COUNT];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random(2026L);
    private long lastFrameNanos = 0L;
    private float globalTime = 0f;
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
            p.sizeDp = 1.6f + random.nextFloat() * 2.6f;
            p.speedNorm = 0.014f + random.nextFloat() * 0.028f;
            p.driftPhase = random.nextFloat() * 6.283f;
            p.alpha = 60 + random.nextInt(130);
            p.bright = random.nextBoolean();
            particles[i] = p;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animating = true;
        lastFrameNanos = System.nanoTime();
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        animating = false;
        super.onDetachedFromWindow();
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

        float density = getResources().getDisplayMetrics().density;

        for (Particle p : particles) {
            p.yNorm -= p.speedNorm * dt;
            if (p.yNorm < -0.05f) {
                p.yNorm = 1.05f;
                p.xNorm = random.nextFloat();
            }
            float sway = (float) Math.sin(globalTime * 0.75f + p.driftPhase) * 0.014f;
            float cx = (p.xNorm + sway) * w;
            float cy = p.yNorm * h;
            float half = p.sizeDp * density * 0.5f;

            paint.setColor(p.bright ? 0xFF38BDF8 : 0xFF168BFF);
            paint.setAlpha(p.alpha / 3);
            canvas.drawCircle(cx, cy, half * 3.0f, paint);

            paint.setAlpha(p.alpha);
            canvas.drawRect(cx - half, cy - half, cx + half, cy + half, paint);
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }
}
