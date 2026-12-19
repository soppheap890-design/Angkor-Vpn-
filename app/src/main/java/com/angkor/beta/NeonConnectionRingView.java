package com.angkor.beta;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Lightweight animated neon ring surrounding the circular Connect button, dynamically tinted
 * by ThemeManager across all 6 themes. Features connecting loading sweep, pulse wave when
 * connected, subtle 12-point compass ticks, and automatic pause when hidden.
 */
public class NeonConnectionRingView extends View {

    private static final int TICK_COUNT = 12;

    private final Paint outerHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulseWavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secondaryArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private final RectF innerArcBounds = new RectF();

    private ThemeManager.AppTheme currentTheme = ThemeManager.DEFAULT_THEME;
    private OpenVpnManager.VpnState vpnState = OpenVpnManager.VpnState.DISCONNECTED;
    private float angle = 0f;
    private float pulsePhase = 0f;
    private float waveProgress = 0f;
    private long lastFrameNanos = 0L;
    private boolean attached = false;
    private boolean animating = false;

    private SweepGradient connectingGradient;
    private SweepGradient connectedGradient;

    public NeonConnectionRingView(Context context) {
        super(context);
        init();
    }

    public NeonConnectionRingView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public NeonConnectionRingView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        float density = getResources().getDisplayMetrics().density;

        outerHaloPaint.setStyle(Paint.Style.STROKE);
        outerHaloPaint.setStrokeWidth(26f * density);

        outerGlowPaint.setStyle(Paint.Style.STROKE);
        outerGlowPaint.setStrokeWidth(11f * density);

        pulseWavePaint.setStyle(Paint.Style.STROKE);
        pulseWavePaint.setStrokeWidth(2.2f * density);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(2.2f * density);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(4.8f * density);

        secondaryArcPaint.setStyle(Paint.Style.STROKE);
        secondaryArcPaint.setStrokeCap(Paint.Cap.ROUND);
        secondaryArcPaint.setStrokeWidth(2.2f * density);

        innerRingPaint.setStyle(Paint.Style.STROKE);
        innerRingPaint.setStrokeWidth(1.2f * density);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStrokeWidth(1.4f * density);
    }

    public void setTheme(ThemeManager.AppTheme theme) {
        ThemeManager.AppTheme safe = theme != null ? theme : ThemeManager.DEFAULT_THEME;
        if (this.currentTheme == safe && connectingGradient != null) {
            return;
        }
        this.currentTheme = safe;
        rebuildGradients(getWidth(), getHeight());
        invalidate();
    }

    public void setVpnState(OpenVpnManager.VpnState state) {
        this.vpnState = state != null ? state : OpenVpnManager.VpnState.DISCONNECTED;
        invalidate();
    }

    private void rebuildGradients(int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        int accentFade = ThemeManager.adjustAlpha(currentTheme.accent, 0f);
        int highlight = currentTheme.isLight ? currentTheme.accent : 0xFFF8FAFC;
        connectingGradient = new SweepGradient(
                cx, cy,
                new int[]{accentFade, currentTheme.accent, currentTheme.accentBright, highlight, accentFade},
                new float[]{0f, 0.30f, 0.65f, 0.90f, 1f}
        );
        connectedGradient = new SweepGradient(
                cx, cy,
                new int[]{currentTheme.connectedColor, currentTheme.accentBright, currentTheme.accent, currentTheme.accentBright, currentTheme.connectedColor},
                null
        );
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildGradients(w, h);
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

        boolean activeSpinner = vpnState == OpenVpnManager.VpnState.FETCHING_SERVERS
                || vpnState == OpenVpnManager.VpnState.CHECKING_SERVER
                || vpnState == OpenVpnManager.VpnState.DOWNLOADING_CONFIG
                || vpnState == OpenVpnManager.VpnState.CONNECTING
                || vpnState == OpenVpnManager.VpnState.AUTHENTICATING
                || vpnState == OpenVpnManager.VpnState.RECONNECTING;
        boolean connected = vpnState == OpenVpnManager.VpnState.CONNECTED;
        boolean errorState = vpnState == OpenVpnManager.VpnState.FAILED;

        angle = (angle + (activeSpinner ? 225f : connected ? 42f : 14f) * dt) % 360f;
        pulsePhase = (pulsePhase + (activeSpinner ? 4.2f : connected ? 2.4f : 1.4f) * dt) % 6.283f;
        if (connected || activeSpinner) {
            waveProgress = (waveProgress + (activeSpinner ? 0.72f : 0.45f) * dt) % 1f;
        }

        float pulse = 0.5f + 0.5f * (float) Math.sin(pulsePhase);
        float density = getResources().getDisplayMetrics().density;
        float margin = 24f * density;
        float radius = Math.min(w, h) / 2f - margin;
        float cx = w / 2f;
        float cy = h / 2f;

        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
        float innerRadius = radius - 10f * density;
        innerArcBounds.set(cx - innerRadius, cy - innerRadius, cx + innerRadius, cy + innerRadius);

        int glowColor;
        int haloAlpha;
        int glowAlpha;
        if (connected) {
            glowColor = currentTheme.connectedColor;
            haloAlpha = (int) (20 + pulse * 26);
            glowAlpha = (int) (38 + pulse * 48);
        } else if (errorState) {
            glowColor = currentTheme.errorColor;
            haloAlpha = (int) (12 + pulse * 16);
            glowAlpha = (int) (26 + pulse * 28);
        } else if (activeSpinner) {
            glowColor = currentTheme.accent;
            haloAlpha = (int) (20 + pulse * 28);
            glowAlpha = (int) (40 + pulse * 52);
        } else {
            glowColor = currentTheme.accent;
            haloAlpha = (int) (10 + pulse * 12);
            glowAlpha = (int) (20 + pulse * 20);
        }

        if (connected || activeSpinner) {
            float waveRadius = radius + waveProgress * (16f * density);
            int waveAlpha = (int) ((1f - waveProgress) * (connected ? 88f : 72f));
            pulseWavePaint.setColor(connected ? currentTheme.accentBright : currentTheme.accent);
            pulseWavePaint.setAlpha(waveAlpha);
            canvas.drawCircle(cx, cy, waveRadius, pulseWavePaint);
        }

        outerHaloPaint.setColor(glowColor);
        outerHaloPaint.setAlpha(haloAlpha);
        canvas.drawCircle(cx, cy, radius, outerHaloPaint);

        outerGlowPaint.setColor(glowColor);
        outerGlowPaint.setAlpha(glowAlpha);
        canvas.drawCircle(cx, cy, radius, outerGlowPaint);

        trackPaint.setColor(errorState
                ? ThemeManager.adjustAlpha(currentTheme.errorColor, 0.28f)
                : ThemeManager.adjustAlpha(currentTheme.accent, connected ? 0.36f : 0.22f));
        canvas.drawCircle(cx, cy, radius, trackPaint);

        innerRingPaint.setColor(errorState
                ? ThemeManager.adjustAlpha(currentTheme.errorColor, 0.30f)
                : ThemeManager.adjustAlpha(currentTheme.accentBright, connected ? 0.44f : 0.28f));
        canvas.drawCircle(cx, cy, innerRadius, innerRingPaint);

        float tickInner = innerRadius - 3.5f * density;
        float tickOuter = innerRadius + 2.5f * density;
        tickPaint.setColor(ThemeManager.adjustAlpha(currentTheme.goldAccent, connected ? 0.62f : 0.38f));
        for (int i = 0; i < TICK_COUNT; i++) {
            double rad = Math.toRadians(i * (360.0 / TICK_COUNT));
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float extra = (i % 3 == 0) ? 2.5f * density : 0f;
            canvas.drawLine(
                    cx + cos * (tickInner - extra * 0.5f),
                    cy + sin * (tickInner - extra * 0.5f),
                    cx + cos * (tickOuter + extra * 0.5f),
                    cy + sin * (tickOuter + extra * 0.5f),
                    tickPaint
            );
        }

        canvas.save();
        canvas.rotate(angle, cx, cy);
        if (connected) {
            arcPaint.setShader(connectedGradient);
            canvas.drawArc(arcBounds, 0f, 360f, false, arcPaint);
        } else if (activeSpinner) {
            arcPaint.setShader(connectingGradient);
            canvas.drawArc(arcBounds, 0f, 250f, false, arcPaint);
        } else if (errorState) {
            arcPaint.setShader(null);
            arcPaint.setColor(currentTheme.errorColor);
            canvas.drawArc(arcBounds, 0f, 160f, false, arcPaint);
        } else {
            arcPaint.setShader(connectingGradient);
            canvas.drawArc(arcBounds, 0f, 118f, false, arcPaint);
        }
        canvas.restore();

        if (activeSpinner) {
            canvas.save();
            canvas.rotate(-angle * 0.68f, cx, cy);
            secondaryArcPaint.setColor(ThemeManager.adjustAlpha(currentTheme.accentBright, 0.72f));
            canvas.drawArc(innerArcBounds, 0f, 92f, false, secondaryArcPaint);
            canvas.drawArc(innerArcBounds, 180f, 92f, false, secondaryArcPaint);
            canvas.restore();
        }

        if (animating) {
            postInvalidateOnAnimation();
        }
    }
}
