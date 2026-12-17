package com.angkor.beta;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Random;

/**
 * Renders subtle floating neon purple particles over the 3D Angkor Wat backdrop.
 */
public class NeonParticleView extends View {

    private static final int PARTICLE_COUNT = 26;

    private static final class Particle {
        float xNorm;
        float yNorm;
        float radiusDp;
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
            p.radiusDp = 1.2f + random.nextFloat() * 2.4f;
            p.speedNorm = 0.014f + random.nextFloat() * 0.030f;
            p.driftPhase = random.nextFloat() * 6.283f;
            p.alpha = 55 + random.nextInt(125);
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
            float sway = (float) Math.sin(globalTime * 0.8f + p.driftPhase) * 0.015f;
            float cx = (p.xNorm + sway) * w;
            float cy = p.yNorm * h;
            float r = p.radiusDp * density;

            paint.setColor(p.bright ? 0xFFC084FC : 0xFFA855F7);
            paint.setAlpha(p.alpha / 3);
            canvas.drawCircle(cx, cy, r * 2.4f, paint);

            paint.setAlpha(p.alpha);
            canvas.drawCircle(cx, cy, r, paint);
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }
}
