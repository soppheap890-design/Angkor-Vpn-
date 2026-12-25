package com.angkor.beta;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Display;
import android.view.Surface;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import java.util.Random;

/**
 * Real-time procedural 3D perspective Angkor Wat monument animation view.
 *
 * Renders the iconic 5-tower Khmer temple (central Bakan prang, inner flanking towers, outer
 * corner towers, terraced colonnade galleries, cruciform causeway, and shimmering moat reflection)
 * using true 3D matrix projection with gentle cinematic orbit, optional accelerometer parallax,
 * volumetric aurora rays, drifting Rumduol petals, and theme/style/VPN-state adaptation.
 *
 * Pre-allocates all Paint/Path buffers for zero per-frame allocations and pauses automatically
 * when detached, hidden, or disabled by the user in Settings.
 */
public class AngkorWat3DView extends View implements SensorEventListener {

    private static final int PETAL_COUNT = 14;
    private static final float FOV_DISTANCE = 4.6f;
    private static final float BASE_YAW_AMP_RAD = (float) Math.toRadians(11.5);
    private static final float BASE_PITCH_AMP_RAD = (float) Math.toRadians(2.4);
    private static final float TILT_SMOOTH = 0.08f;

    // 5 iconic towers: {xOffset, zOffset, baseHalfWidth, baseY, height, isCentral}
    private static final float[][] TOWERS = {
            {-0.82f, -0.34f, 0.145f, -0.14f, 0.48f, 0f}, // Far-left outer prang
            { 0.82f, -0.34f, 0.145f, -0.14f, 0.48f, 0f}, // Far-right outer prang
            {-0.43f, -0.12f, 0.175f, -0.22f, 0.68f, 0f}, // Inner-left prang
            { 0.43f, -0.12f, 0.175f, -0.22f, 0.68f, 0f}, // Inner-right prang
            { 0.00f,  0.00f, 0.235f, -0.28f, 0.98f, 1f}  // Central Bakan supreme prang
    };

    private static final class LotusPetal {
        float xNorm;
        float yNorm;
        float zDepth;
        float speed;
        float swayPhase;
        float spinPhase;
        float sizeDp;
        boolean gold;
    }

    // Pre-allocated drawing tools (zero GC churn inside onDraw)
    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint finialPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reflectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint petalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint horizonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path facePath = new Path();
    private final Path beamPath = new Path();
    private final Path reflectionPath = new Path();
    private final float[] projOut = new float[2];
    private final float[] pA = new float[2];
    private final float[] pB = new float[2];
    private final float[] pC = new float[2];
    private final float[] pD = new float[2];
    private final float[] pE = new float[2];
    private final float[] pF = new float[2];
    private final float[] pG = new float[2];
    private final float[] pH = new float[2];

    private final LotusPetal[] petals = new LotusPetal[PETAL_COUNT];

    private ThemeManager.AppTheme currentTheme = ThemeManager.DEFAULT_THEME;
    private StyleManager.UiStyle currentStyle = StyleManager.DEFAULT_STYLE;
    private OpenVpnManager.VpnState vpnState = OpenVpnManager.VpnState.DISCONNECTED;

    private boolean animationEnabled = true;
    private boolean attached = false;
    private boolean animating = false;
    private boolean sensorRegistered = false;

    private long lastFrameMs = 0L;
    private float timeSec = 0f;
    private float targetTiltX = 0f;
    private float targetTiltY = 0f;
    private float smoothTiltX = 0f;
    private float smoothTiltY = 0f;

    private int cachedW = 0;
    private int cachedH = 0;
    private int cachedThemeKey = -1;
    private float horizonY = 0f;
    private float modelScale = 1f;
    private float modelCenterX = 0f;
    private float cosYaw = 1f;
    private float sinYaw = 0f;
    private float cosPitch = 1f;
    private float sinPitch = 0f;

    private RadialGradient crownAura;
    private LinearGradient templeBodyGrad;
    private LinearGradient templeShadeGrad;
    private LinearGradient moatGrad;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private DisplayManager displayManager;

    public AngkorWat3DView(Context context) {
        super(context);
        init(context);
    }

    public AngkorWat3DView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AngkorWat3DView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        bodyFillPaint.setStyle(Paint.Style.FILL);
        bodyShadePaint.setStyle(Paint.Style.FILL);
        reflectionPaint.setStyle(Paint.Style.FILL);
        beamPaint.setStyle(Paint.Style.FILL);
        petalPaint.setStyle(Paint.Style.FILL);
        finialPaint.setStyle(Paint.Style.FILL);

        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeCap(Paint.Cap.ROUND);
        edgePaint.setStrokeJoin(Paint.Join.ROUND);

        highlightPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStrokeCap(Paint.Cap.ROUND);

        gridPaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeCap(Paint.Cap.ROUND);
        horizonPaint.setStyle(Paint.Style.STROKE);

        Random rng = new Random(1113L);
        for (int i = 0; i < PETAL_COUNT; i++) {
            LotusPetal p = new LotusPetal();
            p.xNorm = rng.nextFloat();
            p.yNorm = 0.08f + rng.nextFloat() * 0.62f;
            p.zDepth = 0.55f + rng.nextFloat() * 0.9f;
            p.speed = 0.012f + rng.nextFloat() * 0.022f;
            p.swayPhase = rng.nextFloat() * 6.283f;
            p.spinPhase = rng.nextFloat() * 6.283f;
            p.sizeDp = 2.0f + rng.nextFloat() * 2.4f;
            p.gold = (i % 3 == 0);
            petals[i] = p;
        }

        if (context != null) {
            sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager != null) {
                accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            }
            displayManager = context.getSystemService(DisplayManager.class);
        }
    }

    public void setTheme(ThemeManager.AppTheme theme) {
        ThemeManager.AppTheme safe = theme != null ? theme : ThemeManager.DEFAULT_THEME;
        if (this.currentTheme == safe && crownAura != null) {
            return;
        }
        this.currentTheme = safe;
        rebuildShaders(getWidth(), getHeight());
        invalidate();
    }

    public void setUiStyle(StyleManager.UiStyle style) {
        StyleManager.UiStyle safe = style != null ? style : StyleManager.DEFAULT_STYLE;
        if (this.currentStyle == safe) {
            return;
        }
        this.currentStyle = safe;
        updateAnimatingState();
        invalidate();
    }

    public void setVpnState(OpenVpnManager.VpnState state) {
        OpenVpnManager.VpnState safe = state != null ? state : OpenVpnManager.VpnState.DISCONNECTED;
        if (this.vpnState == safe) {
            return;
        }
        this.vpnState = safe;
        invalidate();
    }

    public void setAnimationEnabled(boolean enabled) {
        if (this.animationEnabled == enabled) {
            return;
        }
        this.animationEnabled = enabled;
        setVisibility(enabled ? VISIBLE : GONE);
        updateAnimatingState();
        invalidate();
    }

    public boolean isAnimationEnabled() {
        return animationEnabled;
    }

    public float getAnimationTimeSeconds() {
        return timeSec;
    }

    public ThemeManager.AppTheme getCurrentTheme() {
        return currentTheme;
    }

    public StyleManager.UiStyle getCurrentStyle() {
        return currentStyle;
    }

    public OpenVpnManager.VpnState getVpnState() {
        return vpnState;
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
        unregisterSensor();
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
        boolean shouldAnimate = attached
                && animationEnabled
                && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE;
        if (shouldAnimate && !animating) {
            animating = true;
            lastFrameMs = SystemClock.uptimeMillis();
            if (currentStyle != StyleManager.UiStyle.MINIMAL_LESS) {
                registerSensor();
            } else {
                unregisterSensor();
            }
            postInvalidateOnAnimation();
        } else if (!shouldAnimate && animating) {
            animating = false;
            unregisterSensor();
        } else if (shouldAnimate) {
            if (currentStyle == StyleManager.UiStyle.MINIMAL_LESS) {
                unregisterSensor();
            } else {
                registerSensor();
            }
        }
    }

    private void registerSensor() {
        if (!sensorRegistered && sensorManager != null && accelerometer != null) {
            try {
                sensorRegistered = sensorManager.registerListener(
                        this, accelerometer, SensorManager.SENSOR_DELAY_UI);
            } catch (RuntimeException ignored) {
                sensorRegistered = false;
            }
        }
    }

    private void unregisterSensor() {
        if (sensorRegistered && sensorManager != null) {
            try {
                sensorManager.unregisterListener(this);
            } catch (RuntimeException ignored) {
            }
            sensorRegistered = false;
        }
        targetTiltX = 0f;
        targetTiltY = 0f;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null || event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) {
            return;
        }
        float rawX = event.values[0];
        float rawY = event.values[1];
        int rotation = Surface.ROTATION_0;
        if (displayManager != null) {
            Display display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            if (display != null) {
                rotation = display.getRotation();
            }
        }
        float nx;
        float ny;
        switch (rotation) {
            case Surface.ROTATION_90:
                nx = -rawY;
                ny = rawX;
                break;
            case Surface.ROTATION_180:
                nx = -rawX;
                ny = -rawY;
                break;
            case Surface.ROTATION_270:
                nx = rawY;
                ny = -rawX;
                break;
            case Surface.ROTATION_0:
            default:
                nx = rawX;
                ny = rawY;
                break;
        }
        targetTiltX = clamp(nx / 9.8f, -0.7f, 0.7f);
        targetTiltY = clamp((ny - 5.2f) / 9.8f, -0.5f, 0.5f);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // No-op
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildShaders(w, h);
    }

    private void rebuildShaders(int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        cachedW = w;
        cachedH = h;
        cachedThemeKey = currentTheme.ordinal();
        modelCenterX = w * 0.5f;
        horizonY = h * 0.455f;
        modelScale = Math.min(w * 0.47f, h * 0.255f);

        int auraCore = currentTheme.isLight
                ? ThemeManager.adjustAlpha(currentTheme.accent, 0.22f)
                : ThemeManager.adjustAlpha(currentTheme.accentBright, 0.30f);
        int auraMid = ThemeManager.adjustAlpha(currentTheme.accent, 0.14f);
        crownAura = new RadialGradient(
                modelCenterX,
                horizonY - modelScale * 0.65f,
                Math.max(1f, modelScale * 1.45f),
                new int[]{auraCore, auraMid, 0x00000000},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        );

        int bodyTop = currentTheme.isLight
                ? ThemeManager.adjustAlpha(currentTheme.accent, 0.20f)
                : ColorUtils.blendARGB(currentTheme.bgSolid, currentTheme.accent, 0.22f);
        int bodyBottom = currentTheme.isLight
                ? ThemeManager.adjustAlpha(currentTheme.textSecondary, 0.34f)
                : ColorUtils.blendARGB(currentTheme.bgSolid, 0xFF000000, 0.20f);
        templeBodyGrad = new LinearGradient(
                0f, horizonY - modelScale * 1.25f, 0f, horizonY,
                ThemeManager.adjustAlpha(bodyTop, 0.88f),
                ThemeManager.adjustAlpha(bodyBottom, 0.92f),
                Shader.TileMode.CLAMP
        );

        int shadeTop = currentTheme.isLight
                ? ThemeManager.adjustAlpha(currentTheme.textSecondary, 0.24f)
                : ColorUtils.blendARGB(currentTheme.bgSolid, currentTheme.accent, 0.10f);
        templeShadeGrad = new LinearGradient(
                0f, horizonY - modelScale * 1.25f, 0f, horizonY,
                ThemeManager.adjustAlpha(shadeTop, 0.82f),
                ThemeManager.adjustAlpha(bodyBottom, 0.94f),
                Shader.TileMode.CLAMP
        );

        int moatTop = ThemeManager.adjustAlpha(currentTheme.accentBright, currentTheme.isLight ? 0.14f : 0.20f);
        int moatBottom = 0x00000000;
        moatGrad = new LinearGradient(
                0f, horizonY, 0f, horizonY + modelScale * 0.95f,
                moatTop, moatBottom, Shader.TileMode.CLAMP
        );
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (!animationEnabled) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (cachedW != w || cachedH != h || cachedThemeKey != currentTheme.ordinal() || crownAura == null) {
            rebuildShaders(w, h);
        }

        long nowMs = SystemClock.uptimeMillis();
        float dt = lastFrameMs == 0L ? 0.016f : (nowMs - lastFrameMs) / 1000f;
        lastFrameMs = nowMs;
        if (dt < 0f || dt > 0.08f) {
            dt = 0.016f;
        }

        boolean isMinimal = currentStyle == StyleManager.UiStyle.MINIMAL_LESS;
        boolean isMaterial = currentStyle == StyleManager.UiStyle.MATERIAL_DESIGN;
        boolean isCyber = currentStyle == StyleManager.UiStyle.CYBER_HUD;
        boolean isRoyal = currentStyle == StyleManager.UiStyle.ROYAL_KHMER;
        boolean isCloud = currentStyle == StyleManager.UiStyle.SOFT_CLOUD;

        boolean connecting = vpnState == OpenVpnManager.VpnState.FETCHING_SERVERS
                || vpnState == OpenVpnManager.VpnState.CHECKING_SERVER
                || vpnState == OpenVpnManager.VpnState.DOWNLOADING_CONFIG
                || vpnState == OpenVpnManager.VpnState.CONNECTING
                || vpnState == OpenVpnManager.VpnState.AUTHENTICATING
                || vpnState == OpenVpnManager.VpnState.RECONNECTING;
        boolean connected = vpnState == OpenVpnManager.VpnState.CONNECTED;
        boolean failed = vpnState == OpenVpnManager.VpnState.FAILED;

        float speedMul = connecting ? 1.85f : connected ? 1.25f : isMinimal ? 0.35f : 0.85f;
        timeSec += dt * speedMul;

        smoothTiltX += (targetTiltX - smoothTiltX) * TILT_SMOOTH;
        smoothTiltY += (targetTiltY - smoothTiltY) * TILT_SMOOTH;

        float yaw = (float) Math.sin(timeSec * 0.42f) * BASE_YAW_AMP_RAD + smoothTiltX * 0.22f;
        float pitch = (float) Math.toRadians(6.5)
                + (float) Math.cos(timeSec * 0.31f) * BASE_PITCH_AMP_RAD
                + smoothTiltY * 0.10f;
        cosYaw = (float) Math.cos(yaw);
        sinYaw = (float) Math.sin(yaw);
        cosPitch = (float) Math.cos(pitch);
        sinPitch = (float) Math.sin(pitch);

        float density = getResources().getDisplayMetrics().density;
        float styleAlpha = isMinimal ? 0.34f : isMaterial ? 0.56f : isCyber ? 0.92f : isRoyal ? 0.95f : 0.86f;
        float stateBoost = connected ? 1.12f : connecting ? 1.06f : 0.90f;
        float pulse = 0.5f + 0.5f * (float) Math.sin(timeSec * (connecting ? 3.2f : 1.5f));

        int primaryAccent = failed ? currentTheme.errorColor
                : connected ? currentTheme.connectedColor
                : isRoyal ? currentTheme.goldAccent
                : currentTheme.accentBright;
        int secondaryAccent = isRoyal ? currentTheme.accentBright : currentTheme.goldAccent;

        // 1. Crown Aurora & Volumetric Sky Beams
        if (!isMinimal) {
            auraPaint.setShader(crownAura);
            int auraAlpha = Math.round(clamp((connected ? 215 : connecting ? 190 : 145) * styleAlpha * (0.82f + 0.18f * pulse), 20f, 255f));
            auraPaint.setAlpha(auraAlpha);
            canvas.drawCircle(modelCenterX, horizonY - modelScale * 0.65f, modelScale * 1.45f, auraPaint);
        }
        if (!isMinimal && !isMaterial) {
            drawVolumetricBeams(canvas, primaryAccent, secondaryAccent, styleAlpha, pulse, connecting, connected);
        }

        // 2. Subtle 3D Perspective Floor / Moat Reflection Plane
        drawPerspectiveMoat(canvas, primaryAccent, styleAlpha, density, isCyber, isMinimal);

        // 3. Inverted 3D Reflection Silhouette in Sacred Moat
        if (!isMinimal) {
            drawMoatReflection(canvas, primaryAccent, styleAlpha * (connected ? 0.52f : 0.36f), pulse);
        }

        // 4. Shimmering Horizontal Moat Water Ripples
        drawWaterRipples(canvas, primaryAccent, styleAlpha, density, pulse, connected || connecting);

        // 5. True 3D Projected Angkor Wat Temple Architecture
        edgePaint.setStrokeWidth((isCyber ? 1.35f : isMinimal ? 0.9f : isRoyal ? 1.25f : 1.1f) * density);
        edgePaint.setColor(ThemeManager.adjustAlpha(primaryAccent, clamp((isCyber ? 0.85f : isMinimal ? 0.52f : 0.64f) * styleAlpha * stateBoost, 0.15f, 0.95f)));
        highlightPaint.setStrokeWidth((isCloud ? 1.8f : 1.2f) * density);
        highlightPaint.setColor(ThemeManager.adjustAlpha(secondaryAccent, clamp((isRoyal ? 0.86f : 0.50f) * styleAlpha, 0.1f, 0.92f)));

        if (!isMinimal) {
            bodyFillPaint.setShader(templeBodyGrad);
            bodyShadePaint.setShader(templeShadeGrad);
            bodyFillPaint.setAlpha(Math.round(clamp(200f * styleAlpha, 40f, 225f)));
            bodyShadePaint.setAlpha(Math.round(clamp(215f * styleAlpha, 45f, 235f)));
        }

        // Horizon base glow line
        horizonPaint.setStrokeWidth(1.1f * density);
        horizonPaint.setColor(ThemeManager.adjustAlpha(primaryAccent, 0.35f * styleAlpha));
        canvas.drawLine(0f, horizonY, w, horizonY, horizonPaint);

        // Draw receding causeway & stepped foundation terraces
        drawBox3D(canvas, -0.22f, 0.22f, -0.02f, 0.04f, 0.42f, 1.48f, !isMinimal, true);   // Grand causeway
        drawBox3D(canvas, -1.04f, 1.04f, -0.06f, 0.02f, -0.58f, 0.34f, !isMinimal, true);  // Outer terrace
        drawBox3D(canvas, -0.88f, 0.88f, -0.14f, -0.06f, -0.46f, 0.24f, !isMinimal, true); // Lower gallery deck
        drawBox3D(canvas, -0.60f, 0.60f, -0.22f, -0.14f, -0.26f, 0.14f, !isMinimal, true); // Middle gallery deck
        drawBox3D(canvas, -0.34f, 0.34f, -0.28f, -0.22f, -0.16f, 0.12f, !isMinimal, true); // Bakan inner plinth

        // Draw colonnade ribs along outer gallery
        drawColonnadeRibs(canvas, primaryAccent, styleAlpha, density);

        // Draw all 5 Lotus-Bud Towers (painter's order: outer back first, central supreme last)
        for (float[] tower : TOWERS) {
            drawLotusTower3D(
                    canvas,
                    tower[0],
                    tower[1],
                    tower[2],
                    tower[3],
                    tower[4],
                    tower[5] > 0.5f,
                    !isMinimal,
                    secondaryAccent,
                    primaryAccent,
                    styleAlpha,
                    pulse,
                    density
            );
        }

        // 6. Floating 3D-Parallax Rumduol Petals
        if (!isMinimal && !isMaterial) {
            drawFloatingPetals(canvas, dt, w, h, density, secondaryAccent, primaryAccent, styleAlpha);
        }

        // Schedule next animation frame (slow cadence on ultra-minimal idle)
        if (animating) {
            if (isMinimal && !connecting && !connected) {
                postInvalidateDelayed(64L);
            } else {
                postInvalidateOnAnimation();
            }
        }
    }

    private void drawVolumetricBeams(
            Canvas canvas, int primaryAccent, int secondaryAccent,
            float styleAlpha, float pulse, boolean connecting, boolean connected) {
        float topX = modelCenterX;
        float topY = horizonY - modelScale * 1.18f;
        int beamCount = connected ? 5 : connecting ? 4 : 3;
        float spreadBase = connecting ? 0.55f : 0.42f;
        for (int i = 0; i < beamCount; i++) {
            float offset = (i - (beamCount - 1) * 0.5f) * 0.28f;
            float sway = (float) Math.sin(timeSec * (connecting ? 1.4f : 0.7f) + i * 1.35f) * 0.16f;
            float angle = offset + sway;
            float beamLen = modelScale * (connected ? 1.95f : 1.55f);
            float halfW = modelScale * (0.09f + (i % 2) * 0.04f);

            float dx = (float) Math.sin(angle);
            float dy = -(float) Math.cos(angle);
            float px = -dy;
            float py = dx;

            beamPath.reset();
            beamPath.moveTo(topX, topY);
            beamPath.lineTo(topX + dx * beamLen + px * halfW, topY + dy * beamLen + py * halfW);
            beamPath.lineTo(topX + dx * beamLen - px * halfW, topY + dy * beamLen - py * halfW);
            beamPath.close();

            int c = (i % 2 == 0) ? primaryAccent : secondaryAccent;
            float a = (0.045f + 0.032f * pulse) * styleAlpha * (connected ? 1.35f : spreadBase * 2.2f);
            beamPaint.setColor(ThemeManager.adjustAlpha(c, clamp(a, 0.01f, 0.14f)));
            canvas.drawPath(beamPath, beamPaint);
        }
    }

    private void drawPerspectiveMoat(
            Canvas canvas, int primaryAccent, float styleAlpha,
            float density, boolean isCyber, boolean isMinimal) {
        if (!isMinimal) {
            reflectionPaint.setShader(moatGrad);
            reflectionPaint.setAlpha(Math.round(clamp(160f * styleAlpha, 25f, 190f)));
            canvas.drawRect(0f, horizonY, getWidth(), horizonY + modelScale * 0.95f, reflectionPaint);
            reflectionPaint.setShader(null);
        }

        if (!isCyber && isMinimal) {
            return;
        }
        gridPaint.setStrokeWidth((isCyber ? 1.0f : 0.65f) * density);
        gridPaint.setColor(ThemeManager.adjustAlpha(primaryAccent, (isCyber ? 0.28f : 0.12f) * styleAlpha));

        // Radiating perspective rays across the moat plane
        for (int i = -5; i <= 5; i++) {
            float xWorld = i * 0.42f;
            project3D(xWorld, 0f, -0.55f, pA);
            project3D(xWorld, 0f, 1.85f, pB);
            canvas.drawLine(pA[0], pA[1], pB[0], pB[1], gridPaint);
        }
        // Moving depth lines receding into horizon
        float phase = (timeSec * 0.22f) % 1f;
        for (int j = 0; j < 5; j++) {
            float z = 0.05f + ((j + phase) / 5f) * 1.7f;
            project3D(-2.1f, 0f, z, pA);
            project3D(2.1f, 0f, z, pB);
            canvas.drawLine(pA[0], pA[1], pB[0], pB[1], gridPaint);
        }
    }

    private void drawMoatReflection(
            Canvas canvas, int primaryAccent, float alpha, float pulse) {
        reflectionPaint.setColor(ThemeManager.adjustAlpha(primaryAccent, clamp(alpha * 0.34f, 0.03f, 0.24f)));
        for (float[] tower : TOWERS) {
            project3D(tower[0], 0f, tower[1], pA);
            float baseW = tower[2] * modelScale * 1.15f;
            float reflH = tower[4] * modelScale * 0.56f;
            float waveShift = (float) Math.sin(timeSec * 2.2f + tower[0] * 4f) * 4f * pulse;

            reflectionPath.reset();
            reflectionPath.moveTo(pA[0] - baseW, horizonY + 2f);
            reflectionPath.lineTo(pA[0] + baseW, horizonY + 2f);
            reflectionPath.lineTo(pA[0] + waveShift, horizonY + reflH);
            reflectionPath.close();
            canvas.drawPath(reflectionPath, reflectionPaint);
        }
    }

    private void drawWaterRipples(
            Canvas canvas, int primaryAccent, float styleAlpha,
            float density, float pulse, boolean active) {
        ripplePaint.setStrokeWidth((active ? 1.15f : 0.85f) * density);
        int count = active ? 8 : 5;
        for (int i = 0; i < count; i++) {
            float t = (i + 0.5f) / count;
            float y = horizonY + t * t * modelScale * 0.86f + 6f * density;
            float halfLen = modelScale * (0.35f + t * 0.95f) * (0.72f + 0.28f * (float) Math.sin(timeSec * 1.6f + i * 1.7f));
            float driftX = (float) Math.sin(timeSec * 0.9f + i * 2.1f) * 18f * density;
            float a = (1f - t * 0.72f) * (0.20f + 0.14f * pulse) * styleAlpha * (active ? 1.35f : 1.0f);
            ripplePaint.setColor(ThemeManager.adjustAlpha(primaryAccent, clamp(a, 0.03f, 0.36f)));
            canvas.drawLine(modelCenterX + driftX - halfLen, y, modelCenterX + driftX + halfLen, y, ripplePaint);
        }
    }

    private void drawColonnadeRibs(Canvas canvas, int primaryAccent, float styleAlpha, float density) {
        int pillars = 12;
        int prevColor = edgePaint.getColor();
        float prevW = edgePaint.getStrokeWidth();
        edgePaint.setStrokeWidth(0.75f * density);
        edgePaint.setColor(ThemeManager.adjustAlpha(primaryAccent, 0.28f * styleAlpha));
        for (int i = 0; i <= pillars; i++) {
            float x = -0.84f + (1.68f * i / pillars);
            project3D(x, -0.06f, 0.24f, pA);
            project3D(x, -0.14f, 0.24f, pB);
            canvas.drawLine(pA[0], pA[1], pB[0], pB[1], edgePaint);
        }
        edgePaint.setColor(prevColor);
        edgePaint.setStrokeWidth(prevW);
    }

    private void drawBox3D(
            Canvas canvas, float minX, float maxX, float topY, float botY,
            float minZ, float maxZ, boolean filled, boolean outline) {
        // Bottom 4 corners
        project3D(minX, botY, minZ, pA);
        project3D(maxX, botY, minZ, pB);
        project3D(maxX, botY, maxZ, pC);
        project3D(minX, botY, maxZ, pD);
        // Top 4 corners
        project3D(minX, topY, minZ, pE);
        project3D(maxX, topY, minZ, pF);
        project3D(maxX, topY, maxZ, pG);
        project3D(minX, topY, maxZ, pH);

        if (filled) {
            // Front face
            drawQuad(canvas, pD, pC, pG, pH, bodyFillPaint);
            // Side face facing camera based on yaw
            if (sinYaw >= 0f) {
                drawQuad(canvas, pB, pC, pG, pF, bodyShadePaint);
            } else {
                drawQuad(canvas, pA, pD, pH, pE, bodyShadePaint);
            }
            // Top terrace cap
            drawQuad(canvas, pE, pF, pG, pH, bodyShadePaint);
        }
        if (outline) {
            canvas.drawLine(pH[0], pH[1], pG[0], pG[1], edgePaint);
            canvas.drawLine(pD[0], pD[1], pC[0], pC[1], edgePaint);
            canvas.drawLine(pH[0], pH[1], pD[0], pD[1], edgePaint);
            canvas.drawLine(pG[0], pG[1], pC[0], pC[1], edgePaint);
            canvas.drawLine(pE[0], pE[1], pF[0], pF[1], edgePaint);
            canvas.drawLine(pE[0], pE[1], pH[0], pH[1], edgePaint);
            canvas.drawLine(pF[0], pF[1], pG[0], pG[1], edgePaint);
        }
    }

    private void drawLotusTower3D(
            Canvas canvas, float cx, float cz, float baseHalfW, float baseY, float totalHeight,
            boolean isCentral, boolean filled, int goldColor, int edgeColor,
            float styleAlpha, float pulse, float density) {
        int tiers = isCentral ? 6 : 5;
        float curY = baseY;
        float tierH = totalHeight * 0.80f / tiers;

        for (int t = 0; t < tiers; t++) {
            float frac = t / (float) tiers;
            // Iconic curved Angkor lotus profile (bulges softly then tapers gracefully)
            float curve = 1.0f - (float) Math.pow(frac, 1.35) * 0.72f;
            float nextFrac = (t + 1) / (float) tiers;
            float nextCurve = 1.0f - (float) Math.pow(nextFrac, 1.35) * 0.72f;

            float wBot = baseHalfW * curve;
            float wTop = baseHalfW * nextCurve;
            float yBot = curY;
            float yTop = curY - tierH;

            project3D(cx - wBot, yBot, cz - wBot, pA);
            project3D(cx + wBot, yBot, cz - wBot, pB);
            project3D(cx + wBot, yBot, cz + wBot, pC);
            project3D(cx - wBot, yBot, cz + wBot, pD);

            project3D(cx - wTop, yTop, cz - wTop, pE);
            project3D(cx + wTop, yTop, cz - wTop, pF);
            project3D(cx + wTop, yTop, cz + wTop, pG);
            project3D(cx - wTop, yTop, cz + wTop, pH);

            if (filled) {
                drawQuad(canvas, pD, pC, pG, pH, bodyFillPaint);
                if (sinYaw >= 0f) {
                    drawQuad(canvas, pB, pC, pG, pF, bodyShadePaint);
                } else {
                    drawQuad(canvas, pA, pD, pH, pE, bodyShadePaint);
                }
            }

            // Crisp lotus ridge edges
            canvas.drawLine(pH[0], pH[1], pG[0], pG[1], t >= tiers - 2 ? highlightPaint : edgePaint);
            canvas.drawLine(pD[0], pD[1], pH[0], pH[1], edgePaint);
            canvas.drawLine(pC[0], pC[1], pG[0], pG[1], edgePaint);
            if (sinYaw >= 0f) {
                canvas.drawLine(pB[0], pB[1], pF[0], pF[1], edgePaint);
            } else {
                canvas.drawLine(pA[0], pA[1], pE[0], pE[1], edgePaint);
            }

            // Central sanctuary vertical doorway arch on tier 0
            if (t == 0 && filled) {
                float doorW = wBot * 0.28f;
                float doorH = tierH * 0.82f;
                project3D(cx - doorW, yBot, cz + wBot + 0.006f, pA);
                project3D(cx + doorW, yBot, cz + wBot + 0.006f, pB);
                project3D(cx + doorW * 0.65f, yBot - doorH, cz + wBot + 0.006f, pC);
                project3D(cx - doorW * 0.65f, yBot - doorH, cz + wBot + 0.006f, pD);
                finialPaint.setColor(ThemeManager.adjustAlpha(edgeColor, (0.28f + 0.20f * pulse) * styleAlpha));
                drawQuad(canvas, pA, pB, pC, pD, finialPaint);
            }
            curY = yTop;
        }

        // Golden lotus spire finial crowning each tower
        float spireTopY = baseY - totalHeight;
        project3D(cx, curY, cz, pA);
        project3D(cx, spireTopY, cz, pB);
        canvas.drawLine(pA[0], pA[1], pB[0], pB[1], highlightPaint);

        // Luminous finial orb spark
        float sparkR = (isCentral ? 3.2f : 2.1f) * density * (0.85f + 0.30f * pulse);
        finialPaint.setColor(ThemeManager.adjustAlpha(goldColor, clamp((isCentral ? 0.55f : 0.38f) * styleAlpha, 0.08f, 0.82f)));
        canvas.drawCircle(pB[0], pB[1], sparkR * 2.4f, finialPaint);
        finialPaint.setColor(ThemeManager.adjustAlpha(isCentral ? goldColor : edgeColor, clamp(0.95f * styleAlpha, 0.3f, 1f)));
        canvas.drawCircle(pB[0], pB[1], sparkR, finialPaint);
    }

    private void drawFloatingPetals(
            Canvas canvas, float dt, int w, int h, float density,
            int goldColor, int accentColor, float styleAlpha) {
        for (LotusPetal p : petals) {
            p.yNorm -= p.speed * dt;
            p.swayPhase += dt * 1.3f;
            p.spinPhase += dt * 2.1f;
            if (p.yNorm < -0.04f) {
                p.yNorm = 0.72f;
            }
            float sway = (float) Math.sin(p.swayPhase) * 16f * density * p.zDepth;
            float px = p.xNorm * w + sway + smoothTiltX * 26f * density * p.zDepth;
            float py = p.yNorm * h + smoothTiltY * 14f * density * p.zDepth;
            float rx = p.sizeDp * density * p.zDepth * (0.55f + 0.45f * Math.abs((float) Math.cos(p.spinPhase)));
            float ry = p.sizeDp * density * p.zDepth * 0.52f;
            int col = p.gold ? goldColor : accentColor;
            petalPaint.setColor(ThemeManager.adjustAlpha(col, clamp(0.46f * styleAlpha * p.zDepth, 0.08f, 0.62f)));

            canvas.save();
            canvas.translate(px, py);
            canvas.rotate((float) Math.toDegrees(p.spinPhase) * 0.45f);
            canvas.drawOval(-rx, -ry, rx, ry, petalPaint);
            canvas.restore();
        }
    }

    private void drawQuad(Canvas canvas, float[] a, float[] b, float[] c, float[] d, Paint p) {
        facePath.reset();
        facePath.moveTo(a[0], a[1]);
        facePath.lineTo(b[0], b[1]);
        facePath.lineTo(c[0], c[1]);
        facePath.lineTo(d[0], d[1]);
        facePath.close();
        canvas.drawPath(facePath, p);
    }

    private void project3D(float x, float y, float z, float[] out) {
        // Rotate around Y (yaw)
        float rx = x * cosYaw - z * sinYaw;
        float rz = x * sinYaw + z * cosYaw;
        // Rotate around X (pitch)
        float ry = y * cosPitch - rz * sinPitch;
        float rz2 = y * sinPitch + rz * cosPitch;

        float perspective = FOV_DISTANCE / Math.max(0.8f, FOV_DISTANCE - rz2);
        out[0] = modelCenterX + rx * modelScale * perspective;
        out[1] = horizonY + ry * modelScale * perspective;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
