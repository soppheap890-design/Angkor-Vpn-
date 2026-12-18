package com.angkor.beta;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Animated neon blue cyber-ring surrounding the main VPN power reactor button.
 */
public class NeonConnectionRingView extends View {

    private final Paint outerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private OpenVpnManager.VpnState vpnState = OpenVpnManager.VpnState.DISCONNECTED;
    private float angle = 0f;
    private float pulsePhase = 0f;
    private long lastFrameNanos = 0L;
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

        outerGlowPaint.setStyle(Paint.Style.STROKE);
        outerGlowPaint.setStrokeWidth(14f * density);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(3f * density);
        trackPaint.setColor(0x33168BFF);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(5.5f * density);

        innerRingPaint.setStyle(Paint.Style.STROKE);
        innerRingPaint.setStrokeWidth(1.5f * density);
        innerRingPaint.setColor(0x5538BDF8);
    }

    public void setVpnState(OpenVpnManager.VpnState state) {
        this.vpnState = state != null ? state : OpenVpnManager.VpnState.DISCONNECTED;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float cx = w / 2f;
        float cy = h / 2f;
        connectingGradient = new SweepGradient(
                cx, cy,
                new int[]{0x00168BFF, 0xFF168BFF, 0xFF38BDF8, 0xFFFFFFFF, 0x00168BFF},
                new float[]{0f, 0.35f, 0.7f, 0.9f, 1f}
        );
        connectedGradient = new SweepGradient(
                cx, cy,
                new int[]{0xFF22C55E, 0xFF38BDF8, 0xFF4ADE80, 0xFF168BFF, 0xFF22C55E},
                null
        );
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

        boolean activeSpinner = vpnState == OpenVpnManager.VpnState.FETCHING_SERVERS
                || vpnState == OpenVpnManager.VpnState.CHECKING_SERVER
                || vpnState == OpenVpnManager.VpnState.DOWNLOADING_CONFIG
                || vpnState == OpenVpnManager.VpnState.CONNECTING
                || vpnState == OpenVpnManager.VpnState.AUTHENTICATING
                || vpnState == OpenVpnManager.VpnState.RECONNECTING;
        boolean connected = vpnState == OpenVpnManager.VpnState.CONNECTED;
        boolean errorState = vpnState == OpenVpnManager.VpnState.FAILED;

        angle = (angle + (activeSpinner ? 220f : connected ? 45f : 18f) * dt) % 360f;
        pulsePhase = (pulsePhase + (activeSpinner ? 4.2f : 2.0f) * dt) % 6.283f;

        float pulse = 0.5f + 0.5f * (float) Math.sin(pulsePhase);
        float density = getResources().getDisplayMetrics().density;
        float margin = 18f * density;
        float radius = Math.min(w, h) / 2f - margin;
        float cx = w / 2f;
        float cy = h / 2f;

        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);

        if (connected) {
            outerGlowPaint.setColor(0xFF22C55E);
            outerGlowPaint.setAlpha((int) (26 + pulse * 36));
        } else if (errorState) {
            outerGlowPaint.setColor(0xFFEF4444);
            outerGlowPaint.setAlpha((int) (24 + pulse * 30));
        } else if (activeSpinner) {
            outerGlowPaint.setColor(0xFF38BDF8);
            outerGlowPaint.setAlpha((int) (36 + pulse * 48));
        } else {
            outerGlowPaint.setColor(0xFF168BFF);
            outerGlowPaint.setAlpha((int) (20 + pulse * 26));
        }
        canvas.drawCircle(cx, cy, radius, outerGlowPaint);

        trackPaint.setColor(connected ? 0x4422C55E : errorState ? 0x44EF4444 : 0x3338BDF8);
        canvas.drawCircle(cx, cy, radius, trackPaint);
        canvas.drawCircle(cx, cy, radius - 10f * density, innerRingPaint);

        canvas.save();
        canvas.rotate(angle, cx, cy);
        if (connected) {
            arcPaint.setShader(connectedGradient);
            canvas.drawArc(arcBounds, 0f, 360f, false, arcPaint);
        } else if (activeSpinner) {
            arcPaint.setShader(connectingGradient);
            canvas.drawArc(arcBounds, 0f, 240f, false, arcPaint);
        } else if (errorState) {
            arcPaint.setShader(null);
            arcPaint.setColor(0xFFEF4444);
            canvas.drawArc(arcBounds, 0f, 160f, false, arcPaint);
        } else {
            arcPaint.setShader(connectingGradient);
            canvas.drawArc(arcBounds, 0f, 120f, false, arcPaint);
        }
        canvas.restore();

        if (animating) {
            postInvalidateOnAnimation();
        }
    }
}
