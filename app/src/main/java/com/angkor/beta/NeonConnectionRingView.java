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
 * Animated Connect button ring dynamically adapting to both ThemeManager palettes (6 colors)
 * and StyleManager.UiStyle.RingFace (6 distinct visual faces: Neon Glow, Material Clean,
 * Minimal Hairline, Cyber Radar, Royal Compass, and Soft Halo).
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
    private final Paint sparkGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardinalDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();
    private final RectF innerArcBounds = new RectF();

    private ThemeManager.AppTheme currentTheme = ThemeManager.DEFAULT_THEME;
    private OpenVpnManager.VpnState vpnState = OpenVpnManager.VpnState.DISCONNECTED;
    private StyleManager.UiStyle.RingFace ringFace = StyleManager.UiStyle.RingFace.NEON_GLOW;
    private float angle = 0f;
    private float pulsePhase = 0f;
    private float waveProgress = 0f;
    private long lastFrameNanos = 0L;
    private boolean attached = false;
    private boolean animating = false;

    private SweepGradient connectingGradient;
    private SweepGradient connectedGradient;
    private SweepGradient royalGradient;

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

        sparkGlowPaint.setStyle(Paint.Style.FILL);
        sparkCorePaint.setStyle(Paint.Style.FILL);
        cardinalDotPaint.setStyle(Paint.Style.FILL);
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

    public void setRingFace(StyleManager.UiStyle.RingFace face) {
        StyleManager.UiStyle.RingFace safe = face != null ? face : StyleManager.UiStyle.RingFace.NEON_GLOW;
        if (this.ringFace == safe) {
            return;
        }
        this.ringFace = safe;
        invalidate();
    }

    public StyleManager.UiStyle.RingFace getRingFace() {
        return ringFace;
    }

    public void setMaterialStyle(boolean materialStyle) {
        setRingFace(materialStyle
                ? StyleManager.UiStyle.RingFace.MATERIAL_CLEAN
                : StyleManager.UiStyle.RingFace.NEON_GLOW);
    }

    public boolean isMaterialStyle() {
        return ringFace == StyleManager.UiStyle.RingFace.MATERIAL_CLEAN
                || ringFace == StyleManager.UiStyle.RingFace.MINIMAL_HAIRLINE;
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
        royalGradient = new SweepGradient(
                cx, cy,
                new int[]{currentTheme.goldAccent, 0xFFF3D999, currentTheme.accentBright, currentTheme.goldAccent},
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

        float speedScale = ringFace == StyleManager.UiStyle.RingFace.CYBER_RADAR ? 1.35f : 1.0f;
        angle = (angle + (activeSpinner ? 225f : connected ? 42f : 14f) * speedScale * dt) % 360f;
        pulsePhase = (pulsePhase + (activeSpinner ? 4.2f : connected ? 2.4f : 1.4f) * dt) % 6.283f;
        if (connected || activeSpinner) {
            waveProgress = (waveProgress + (activeSpinner ? 0.72f : 0.45f) * dt) % 1f;
        }

        float pulse = 0.5f + 0.5f * (float) Math.sin(pulsePhase);
        float density = getResources().getDisplayMetrics().density;
        float margin = Math.min(24f * density, Math.min(w, h) * 0.14f);
        float radius = Math.max(8f * density, Math.min(w, h) / 2f - margin);
        float cx = w / 2f;
        float cy = h / 2f;

        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
        float innerRadius = radius - 10f * density;
        innerArcBounds.set(cx - innerRadius, cy - innerRadius, cx + innerRadius, cy + innerRadius);

        switch (ringFace) {
            case MINIMAL_HAIRLINE:
                drawMinimalHairline(canvas, cx, cy, radius, density, activeSpinner, connected, errorState);
                break;
            case MATERIAL_CLEAN:
                drawMaterialClean(canvas, cx, cy, radius, density, activeSpinner, connected, errorState);
                break;
            case CYBER_RADAR:
                drawCyberRadar(canvas, cx, cy, radius, innerRadius, density, pulse, activeSpinner, connected, errorState);
                break;
            case SOFT_HALO:
                drawSoftHalo(canvas, cx, cy, radius, density, pulse, activeSpinner, connected, errorState);
                break;
            case ROYAL_COMPASS:
                drawNeonOrRoyal(canvas, cx, cy, radius, innerRadius, density, pulse, activeSpinner, connected, errorState, true);
                break;
            case NEON_GLOW:
            default:
                drawNeonOrRoyal(canvas, cx, cy, radius, innerRadius, density, pulse, activeSpinner, connected, errorState, false);
                break;
        }

        if (animating && (ringFace != StyleManager.UiStyle.RingFace.MINIMAL_HAIRLINE || activeSpinner)) {
            postInvalidateOnAnimation();
        }
    }

    private void drawMinimalHairline(
            Canvas canvas, float cx, float cy, float radius, float density,
            boolean activeSpinner, boolean connected, boolean errorState) {
        trackPaint.setStrokeWidth(1.2f * density);
        trackPaint.setColor(errorState
                ? ThemeManager.adjustAlpha(currentTheme.errorColor, 0.25f)
                : ThemeManager.adjustAlpha(currentTheme.textMuted, currentTheme.isLight ? 0.30f : 0.24f));
        canvas.drawCircle(cx, cy, radius, trackPaint);

        arcPaint.setShader(null);
        arcPaint.setStrokeWidth(2.0f * density);
        arcPaint.setStrokeCap(Paint.Cap.BUTT);
        if (connected) {
            arcPaint.setColor(currentTheme.connectedColor);
            canvas.drawArc(arcBounds, 0f, 360f, false, arcPaint);
        } else if (activeSpinner) {
            arcPaint.setColor(currentTheme.accent);
            canvas.save();
            canvas.rotate(angle, cx, cy);
            canvas.drawArc(arcBounds, 0f, 75f, false, arcPaint);
            canvas.restore();
        } else if (errorState) {
            arcPaint.setColor(currentTheme.errorColor);
            canvas.drawArc(arcBounds, -90f, 120f, false, arcPaint);
        } else {
            arcPaint.setColor(ThemeManager.adjustAlpha(currentTheme.textSecondary, 0.55f));
            canvas.drawArc(arcBounds, -90f, 48f, false, arcPaint);
        }
    }

    private void drawMaterialClean(
            Canvas canvas, float cx, float cy, float radius, float density,
            boolean activeSpinner, boolean connected, boolean errorState) {
        trackPaint.setStrokeWidth(4.5f * density);
        trackPaint.setColor(errorState
                ? ThemeManager.adjustAlpha(currentTheme.errorColor, 0.24f)
                : ThemeManager.adjustAlpha(currentTheme.textMuted, 0.22f));
        canvas.drawCircle(cx, cy, radius, trackPaint);

        arcPaint.setShader(null);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(5.5f * density);
        if (connected) {
            arcPaint.setColor(currentTheme.connectedColor);
            canvas.drawArc(arcBounds, 0f, 360f, false, arcPaint);
        } else if (activeSpinner) {
            arcPaint.setColor(currentTheme.accent);
            canvas.save();
            canvas.rotate(angle, cx, cy);
            canvas.drawArc(arcBounds, 0f, 110f, false, arcPaint);
            canvas.restore();
        } else if (errorState) {
            arcPaint.setColor(currentTheme.errorColor);
            canvas.drawArc(arcBounds, -90f, 200f, false, arcPaint);
        } else {
            arcPaint.setColor(ThemeManager.adjustAlpha(currentTheme.accent, 0.65f));
            canvas.drawArc(arcBounds, -90f, 90f, false, arcPaint);
        }
    }

    private void drawCyberRadar(
            Canvas canvas, float cx, float cy, float radius, float innerRadius,
            float density, float pulse, boolean activeSpinner, boolean connected, boolean errorState) {
        int baseColor = errorState ? currentTheme.errorColor : (connected ? currentTheme.connectedColor : currentTheme.accent);

        // Sharp perimeter radar ticks (24 ticks)
        tickPaint.setStrokeWidth(1.6f * density);
        tickPaint.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i < 24; i++) {
            double rad = Math.toRadians(i * 15.0);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean major = (i % 6 == 0);
            float tIn = radius + (major ? -5f : -2f) * density;
            float tOut = radius + (major ? 7f : 3.5f) * density;
            tickPaint.setColor(ThemeManager.adjustAlpha(baseColor, major ? 0.92f : 0.42f));
            canvas.drawLine(cx + cos * tIn, cy + sin * tIn, cx + cos * tOut, cy + sin * tOut, tickPaint);
        }

        // Crisp segmented tactical outer arcs
        arcPaint.setShader(null);
        arcPaint.setStrokeCap(Paint.Cap.BUTT);
        arcPaint.setStrokeWidth(3.4f * density);
        arcPaint.setColor(baseColor);
        canvas.save();
        canvas.rotate(angle, cx, cy);
        if (connected) {
            canvas.drawArc(arcBounds, 0f, 72f, false, arcPaint);
            canvas.drawArc(arcBounds, 90f, 72f, false, arcPaint);
            canvas.drawArc(arcBounds, 180f, 72f, false, arcPaint);
            canvas.drawArc(arcBounds, 270f, 72f, false, arcPaint);
        } else {
            canvas.drawArc(arcBounds, 0f, activeSpinner ? 120f : 56f, false, arcPaint);
            canvas.drawArc(arcBounds, 180f, activeSpinner ? 120f : 56f, false, arcPaint);
        }
        canvas.restore();

        // Counter-rotating inner telemetry brackets
        secondaryArcPaint.setStrokeCap(Paint.Cap.BUTT);
        secondaryArcPaint.setStrokeWidth(2.0f * density);
        secondaryArcPaint.setColor(ThemeManager.adjustAlpha(currentTheme.accentBright, 0.55f + pulse * 0.35f));
        canvas.save();
        canvas.rotate(-angle * 1.15f, cx, cy);
        canvas.drawArc(innerArcBounds, 20f, 44f, false, secondaryArcPaint);
        canvas.drawArc(innerArcBounds, 140f, 44f, false, secondaryArcPaint);
        canvas.drawArc(innerArcBounds, 260f, 44f, false, secondaryArcPaint);
        canvas.restore();
    }

    private void drawSoftHalo(
            Canvas canvas, float cx, float cy, float radius, float density, float pulse,
            boolean activeSpinner, boolean connected, boolean errorState) {
        int glowColor = errorState ? currentTheme.errorColor : (connected ? currentTheme.connectedColor : currentTheme.accent);
        outerHaloPaint.setStrokeWidth(30f * density);
        outerHaloPaint.setColor(glowColor);
        outerHaloPaint.setAlpha((int) (18 + pulse * 22));
        canvas.drawCircle(cx, cy, radius, outerHaloPaint);

        trackPaint.setStrokeWidth(9f * density);
        trackPaint.setColor(ThemeManager.adjustAlpha(currentTheme.textPrimary, currentTheme.isLight ? 0.25f : 0.10f));
        canvas.drawCircle(cx, cy, radius, trackPaint);

        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(8.5f * density);
        canvas.save();
        canvas.rotate(angle * 0.65f, cx, cy);
        if (connected) {
            arcPaint.setShader(connectedGradient);
            canvas.drawArc(arcBounds, 0f, 360f, false, arcPaint);
        } else if (activeSpinner) {
            arcPaint.setShader(connectingGradient);
            canvas.drawArc(arcBounds, 0f, 220f, false, arcPaint);
        } else {
            arcPaint.setShader(null);
            arcPaint.setColor(ThemeManager.adjustAlpha(glowColor, 0.72f));
            canvas.drawArc(arcBounds, -90f, errorState ? 150f : 110f, false, arcPaint);
        }
        canvas.restore();
    }

    private void drawNeonOrRoyal(
            Canvas canvas, float cx, float cy, float radius, float innerRadius,
            float density, float pulse, boolean activeSpinner, boolean connected, boolean errorState, boolean royal) {
        outerHaloPaint.setStrokeWidth(26f * density);
        trackPaint.setStrokeWidth(2.2f * density);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(4.8f * density);

        int glowColor;
        int haloAlpha;
        int glowAlpha;
        if (connected) {
            glowColor = royal ? currentTheme.goldAccent : currentTheme.connectedColor;
            haloAlpha = (int) (20 + pulse * 26);
            glowAlpha = (int) (38 + pulse * 48);
        } else if (errorState) {
            glowColor = currentTheme.errorColor;
            haloAlpha = (int) (12 + pulse * 16);
            glowAlpha = (int) (26 + pulse * 28);
        } else if (activeSpinner) {
            glowColor = royal ? currentTheme.goldAccent : currentTheme.accent;
            haloAlpha = (int) (20 + pulse * 28);
            glowAlpha = (int) (40 + pulse * 52);
        } else {
            glowColor = royal ? currentTheme.goldAccent : currentTheme.accent;
            haloAlpha = (int) (10 + pulse * 12);
            glowAlpha = (int) (20 + pulse * 20);
        }

        if (connected || activeSpinner) {
            float waveRadius = radius + waveProgress * (16f * density);
            int waveAlpha = (int) ((1f - waveProgress) * (connected ? 88f : 72f));
            pulseWavePaint.setColor(royal ? currentTheme.goldAccent : (connected ? currentTheme.accentBright : currentTheme.accent));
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
                : ThemeManager.adjustAlpha(royal ? currentTheme.goldAccent : currentTheme.accent, connected ? 0.36f : 0.22f));
        canvas.drawCircle(cx, cy, radius, trackPaint);

        innerRingPaint.setColor(errorState
                ? ThemeManager.adjustAlpha(currentTheme.errorColor, 0.30f)
                : ThemeManager.adjustAlpha(royal ? 0xFFF3D999 : currentTheme.accentBright, connected ? 0.56f : 0.34f));
        canvas.drawCircle(cx, cy, innerRadius, innerRingPaint);

        float tickInner = innerRadius - 3.5f * density;
        float tickOuter = innerRadius + 2.5f * density;
        tickPaint.setStrokeWidth(1.4f * density);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setColor(ThemeManager.adjustAlpha(currentTheme.goldAccent, royal ? 0.90f : (connected ? 0.68f : 0.44f)));
        cardinalDotPaint.setColor(ThemeManager.adjustAlpha(royal ? 0xFFF8E2A6 : currentTheme.goldAccent, connected || royal ? 0.95f : 0.72f));
        int count = royal ? 16 : TICK_COUNT;
        for (int i = 0; i < count; i++) {
            double rad = Math.toRadians(i * (360.0 / count));
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean diamond = royal ? (i % 2 == 0) : (i % 3 == 0);
            if (diamond) {
                float dx = cx + cos * (innerRadius - 0.5f * density);
                float dy = cy + sin * (innerRadius - 0.5f * density);
                canvas.save();
                canvas.translate(dx, dy);
                canvas.rotate(45f);
                float ds = (royal ? 2.4f : 2.1f) * density;
                canvas.drawRect(-ds, -ds, ds, ds, cardinalDotPaint);
                canvas.restore();
            } else {
                canvas.drawLine(
                        cx + cos * tickInner,
                        cy + sin * tickInner,
                        cx + cos * tickOuter,
                        cy + sin * tickOuter,
                        tickPaint
                );
            }
        }

        float arcSweep;
        canvas.save();
        canvas.rotate(angle, cx, cy);
        if (connected) {
            arcSweep = 360f;
            arcPaint.setShader(royal ? royalGradient : connectedGradient);
            canvas.drawArc(arcBounds, 0f, arcSweep, false, arcPaint);
        } else if (activeSpinner) {
            arcSweep = 250f;
            arcPaint.setShader(royal ? royalGradient : connectingGradient);
            canvas.drawArc(arcBounds, 0f, arcSweep, false, arcPaint);
        } else if (errorState) {
            arcSweep = 160f;
            arcPaint.setShader(null);
            arcPaint.setColor(currentTheme.errorColor);
            canvas.drawArc(arcBounds, 0f, arcSweep, false, arcPaint);
        } else {
            arcSweep = 128f;
            arcPaint.setShader(royal ? royalGradient : connectingGradient);
            canvas.drawArc(arcBounds, 0f, arcSweep, false, arcPaint);
        }
        canvas.restore();

        if (!connected && !errorState) {
            double tipRad = Math.toRadians(angle + arcSweep - 3f);
            float sx = cx + (float) Math.cos(tipRad) * radius;
            float sy = cy + (float) Math.sin(tipRad) * radius;
            sparkGlowPaint.setColor(royal ? 0xFFF3D999 : currentTheme.accentBright);
            sparkGlowPaint.setAlpha((int) (85 + pulse * 55));
            canvas.drawCircle(sx, sy, 6.2f * density, sparkGlowPaint);
            sparkCorePaint.setColor(currentTheme.isLight ? currentTheme.accent : 0xFFFFFFFF);
            sparkCorePaint.setAlpha(245);
            canvas.drawCircle(sx, sy, 2.5f * density, sparkCorePaint);
        }

        if (activeSpinner) {
            canvas.save();
            canvas.rotate(-angle * 0.68f, cx, cy);
            secondaryArcPaint.setColor(ThemeManager.adjustAlpha(royal ? 0xFFF3D999 : currentTheme.accentBright, 0.72f));
            canvas.drawArc(innerArcBounds, 0f, 92f, false, secondaryArcPaint);
            canvas.drawArc(innerArcBounds, 180f, 92f, false, secondaryArcPaint);
            canvas.restore();
        }
    }
}
