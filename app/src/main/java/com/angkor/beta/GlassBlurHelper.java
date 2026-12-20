package com.angkor.beta;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Lightweight glassmorphism helpers tuned for Android 13–15 and mid-range GPUs (e.g. Redmi 10).
 * Applies atmospheric RenderEffect blur strictly to dedicated background artwork (never card text)
 * with zero-overhead fallback when hardware blur is unavailable, and manages edge-to-edge margins
 * for the floating dark-glass bottom navigation bar.
 */
public final class GlassBlurHelper {

    private static final float DEFAULT_BG_BLUR_DP = 2.8f;

    private GlassBlurHelper() {
    }

    public static boolean supportsAtmosphericBlur(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return false;
        }
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && am.isLowRamDevice()) {
                return false;
            }
        } catch (Exception ignored) {
            return false;
        }
        return Runtime.getRuntime().availableProcessors() >= 6;
    }

    /**
     * Applies a subtle atmospheric blur solely to a background temple ImageView so foreground
     * frosted glass cards read clearly while keeping Angkor Wat spires recognizable.
     */
    public static void applySubtleBackgroundBlur(View backgroundView) {
        applySubtleBackgroundBlur(backgroundView, DEFAULT_BG_BLUR_DP);
    }

    public static void applySubtleBackgroundBlur(View backgroundView, float radiusDp) {
        if (backgroundView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        if (!supportsAtmosphericBlur(backgroundView.getContext())) {
            backgroundView.setRenderEffect(null);
            return;
        }
        float density = backgroundView.getResources().getDisplayMetrics().density;
        float radiusPx = Math.max(2f, radiusDp * density);
        try {
            backgroundView.setRenderEffect(
                    RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
            );
        } catch (Throwable ignored) {
            // Gracefully fall back to unblurred layered temple artwork if GPU rejects RenderEffect.
        }
    }

    public static void clearBlur(View backgroundView) {
        if (backgroundView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        try {
            backgroundView.setRenderEffect(null);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Applies system bar insets so scrollable content clears the status bar and the bottom
     * navigation bar clears gesture/3-button system bars in both floating (Liquid Glass)
     * and docked (Material Design) styles.
     */
    public static void applyFloatingNavInsets(View root, View contentContainer, View bottomNav) {
        if (root == null || contentContainer == null) {
            return;
        }
        final int basePadLeft = contentContainer.getPaddingLeft();
        final int basePadTop = contentContainer.getPaddingTop();
        final int basePadRight = contentContainer.getPaddingRight();
        final int basePadBottom = contentContainer.getPaddingBottom();

        final int baseLeftMargin;
        final int baseRightMargin;
        final int baseBottomMargin;
        if (bottomNav != null && bottomNav.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) bottomNav.getLayoutParams();
            baseLeftMargin = lp.leftMargin;
            baseRightMargin = lp.rightMargin;
            baseBottomMargin = lp.bottomMargin;
        } else {
            baseLeftMargin = 0;
            baseRightMargin = 0;
            baseBottomMargin = 0;
        }

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            contentContainer.setPadding(
                    basePadLeft + bars.left,
                    basePadTop + bars.top,
                    basePadRight + bars.right,
                    basePadBottom
            );
            if (bottomNav != null && bottomNav.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                StyleManager.UiStyle style = StyleManager.getCurrentStyle(root.getContext());
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) bottomNav.getLayoutParams();
                float d = bottomNav.getResources().getDisplayMetrics().density;
                if (style == StyleManager.UiStyle.LIQUID_GLASS) {
                    int newLeft = baseLeftMargin + bars.left;
                    int newRight = baseRightMargin + bars.right;
                    int newBottom = baseBottomMargin + bars.bottom;
                    if (lp.leftMargin != newLeft || lp.rightMargin != newRight || lp.bottomMargin != newBottom) {
                        lp.leftMargin = newLeft;
                        lp.rightMargin = newRight;
                        lp.bottomMargin = newBottom;
                        bottomNav.setLayoutParams(lp);
                    }
                    bottomNav.setPadding(
                            Math.round(6f * d),
                            Math.round(6f * d),
                            Math.round(6f * d),
                            Math.round(6f * d)
                    );
                    bottomNav.setTag(R.id.tag_nav_base_margins, new int[]{newLeft, lp.topMargin, newRight, newBottom});
                } else {
                    if (lp.leftMargin != 0 || lp.rightMargin != 0 || lp.bottomMargin != 0) {
                        lp.leftMargin = 0;
                        lp.rightMargin = 0;
                        lp.bottomMargin = 0;
                        bottomNav.setLayoutParams(lp);
                    }
                    bottomNav.setPadding(
                            Math.round(8f * d) + bars.left,
                            Math.round(8f * d),
                            Math.round(8f * d) + bars.right,
                            Math.round(8f * d) + bars.bottom
                    );
                    bottomNav.setTag(R.id.tag_nav_base_margins, new int[]{
                            baseLeftMargin + bars.left,
                            lp.topMargin,
                            baseRightMargin + bars.right,
                            baseBottomMargin + bars.bottom
                    });
                }
            }
            return insets;
        });
    }
}
