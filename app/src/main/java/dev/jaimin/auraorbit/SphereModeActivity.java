package dev.jaimin.auraorbit;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * SphereModeActivity — Fullscreen Sphere Mode Entry Point
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * A fullscreen {@link AndroidApplication} that renders the same 3D sphere as the
 * live wallpaper, but with the key advantage that the activity owns ALL input.
 * There is no launcher fighting for one-finger swipes; every gesture goes directly
 * to the sphere.
 *
 * ─── Key differences from wallpaper mode ────────────────────────────────────
 *
 * - activityMode=true in SphereEngine: page-visibility is always 1, tap-to-launch
 *   is always direct (no command gating, no zoom/drawer guards, no edge exclusion).
 * - Back gesture / button finishes the activity naturally (AndroidApplication
 *   default behavior — no override needed).
 * - A floating gear button (top-right) opens LiveWallpaperSettings.
 * - Launched apps: the sphere fires startActivity, the launched app comes to the
 *   foreground. This activity remains in the back stack behind it; the user presses
 *   Back to return to Sphere Mode or Home to leave both. This is the simplest UX
 *   and requires no callback coordination.
 *
 * ─── Immersive fullscreen ─────────────────────────────────────────────────────
 *
 * libGDX 1.13.0's AndroidApplicationConfiguration does not expose useImmersiveMode
 * as a public field (it was removed in earlier 1.1x releases). We use
 * WindowInsetsControllerCompat directly (targetSdk 35 pattern):
 *   - BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE: swipe in from edge to temporarily
 *     reveal status/nav bars (they auto-hide after a moment).
 *   - hide(statusBars | navigationBars) immediately after the window is decorated.
 *
 * Edge-to-edge is enabled via WindowCompat.setDecorFitsSystemWindows(window, false)
 * so the libGDX surface fills the entire display including cutout areas.
 */
public class SphereModeActivity extends AndroidApplication {

    private static final String TAG = "AuraOrbit.SphereMode";
    
    private SphereEngine sphereEngine;
    private boolean pendingOpenHaptic = false;
    private android.widget.ImageButton btnCloseInverse;
    private String currentGroupName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        // No window-level FLAG_BLUR_BEHIND here.
        // We will apply blur to a specific View so it can dynamically resize.

        // ─── Fullscreen / edge-to-edge ──────────────────────────────────
        // Tell the decor not to fit system windows so the GL surface reaches
        // every pixel including display cutouts.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        // Keep screen on while Sphere Mode is open.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // ─── libGDX initialization ────────────────────────────────────────
        // Mirror MyWallpaperService's config: no sensors, depth 16, rgba8888,
        // no MSAA — identical rendering pipeline, just inside an activity.
        AndroidApplicationConfiguration config = new AndroidApplicationConfiguration();
        config.useAccelerometer = false;
        config.useCompass = false;
        config.useGyroscope = false;
        config.depth = 16;
        config.stencil = 0;
        config.numSamples = 0;
        config.r = 8;
        config.g = 8;
        config.b = 8;
        config.a = 8;

        // Read group_name / widget_name extra if opened from a pinned widget
        String groupName = getIntent().getStringExtra("group_name");
        if (groupName == null) {
            groupName = getIntent().getStringExtra("widget_name");
        }
        if (groupName != null) {
            pendingOpenHaptic = true;
        }

        // Initialize libGDX with activityMode=true so the engine bypasses all
        // wallpaper-specific guards (page isolation, edge exclusion, zoom revert,
        // command gating).
        sphereEngine = new SphereEngine(this, true, groupName);
        sphereEngine.applyPositionAndScale = true;
        View glView = initializeForView(sphereEngine, config);
        glView.setClickable(true); // Ensure glView consumes clicks
        if (graphics.getView() instanceof android.view.SurfaceView) {
            android.view.SurfaceView surfaceView = (android.view.SurfaceView) graphics.getView();
            surfaceView.getHolder().setFormat(android.graphics.PixelFormat.TRANSLUCENT);
            surfaceView.setZOrderOnTop(true);
        }
        String scalePref = groupName != null ? "pref_sphere_scale_" + groupName : "pref_sphere_scale";
        String radiusPref = groupName != null ? "pref_blur_radius_" + groupName : "pref_blur_radius";
        String strengthPref = groupName != null ? "pref_blur_strength_" + groupName : "pref_blur_strength";
        String posPref = groupName != null ? "pref_sphere_position_" + groupName : "pref_sphere_position";
        String xPref = groupName != null ? "pref_sphere_x_" + groupName : "pref_sphere_x";
        String yPref = groupName != null ? "pref_sphere_y_" + groupName : "pref_sphere_y";

        float scale = prefs.getFloat(scalePref, 1.0f);
        String pos = prefs.getString(posPref, "center");
        int blurRadiusPref = prefs.getInt(radiusPref, 10);
        int blurStrengthPref = prefs.getInt(strengthPref, 50);
        // Migrate old pref_blur_amount if the new ones don't exist
        if (!prefs.contains(radiusPref) && groupName == null && prefs.contains("pref_blur_amount")) {
            int oldAmount = prefs.getInt("pref_blur_amount", 0);
            blurRadiusPref = oldAmount;
            blurStrengthPref = oldAmount > 0 ? 50 : 0;
        }

        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        int screenWidth = metrics.widthPixels;
        int screenHeight = metrics.heightPixels;
        int sphereSize = (int) (screenWidth * scale);

        android.widget.FrameLayout container = new android.widget.FrameLayout(this);
        
        // ─── Window Bounds ────────────────────────────────────────────────
        int sphereCenterX, sphereCenterY;
        if ("custom".equals(pos)) {
            float defaultX = (screenWidth - (screenWidth * scale)) / 2f;
            float defaultY = (screenHeight - (screenWidth * scale)) / 2f;
            float sphereX = prefs.getFloat(xPref, defaultX);
            float sphereY = prefs.getFloat(yPref, defaultY);
            sphereCenterX = (int) (sphereX + (screenWidth * scale) / 2f);
            sphereCenterY = (int) (sphereY + (screenWidth * scale) / 2f);
        } else if ("top".equals(pos)) {
            sphereCenterX = screenWidth / 2;
            sphereCenterY = (int) (screenHeight * 0.25f);
        } else if ("bottom".equals(pos)) {
            sphereCenterX = screenWidth / 2;
            sphereCenterY = (int) (screenHeight * 0.75f);
        } else { // "center"
            sphereCenterX = screenWidth / 2;
            sphereCenterY = screenHeight / 2;
        }
        
        // Position glView to cover the full screen so that the engine renders matching the preview and wallpaper
        android.widget.FrameLayout.LayoutParams glParams = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT);
        container.addView(glView, glParams);

        currentGroupName = groupName;
        btnCloseInverse = createInverseCloseButton();
        container.addView(btnCloseInverse);
        updateInverseCloseButton();
        
        // Close the activity if the user touches the blurred background outside the sphere
        container.setOnClickListener(v -> {
            if (sphereEngine != null) {
                sphereEngine.fanOutAndFinish();
            } else {
                finish();
            }
        });
        
        setContentView(container);


        
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.width = WindowManager.LayoutParams.MATCH_PARENT;
        params.height = WindowManager.LayoutParams.MATCH_PARENT;
        params.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        params.x = 0;
        params.y = 0;
        
        params.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        params.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        params.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && blurStrengthPref > 0) {
            int radius = Math.min(blurStrengthPref * 2, 150);
            if (radius == 0) radius = 1;
            getWindow().setBackgroundBlurRadius(radius);
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            getWindow().setBackgroundBlurRadius(0);
        }
        
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        
        getWindow().setAttributes(params);

        // ─── Hide system bars (immersive fullscreen) ─────────────────────
        // Must be called AFTER super.onCreate / initialize so the window is
        // fully decorated and the insets controller is available.
        hideSystemBars();


    }

    /**
     * Hides status and navigation bars for a true fullscreen experience.
     *
     * Uses WindowInsetsControllerCompat (targetSdk 35 / AndroidX pattern).
     * BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE lets the user temporarily reveal
     * the bars by swiping from the edge — they auto-hide after ~2 s.
     */
    private void hideSystemBars() {
        View decorView = getWindow().getDecorView();
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), decorView);

        // Swipe-to-reveal: transient bars appear on edge swipe then auto-hide.
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }


    /**
     * Re-apply immersive mode when the activity window focus returns
     * (e.g. after returning from Settings or a launched app).
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        
        // If the activity was already running and another widget was clicked,
        // update the engine with the new group name!
        if (sphereEngine != null) {
            String groupName = intent.getStringExtra("group_name");
            if (groupName == null) {
                groupName = intent.getStringExtra("widget_name");
            }
            if (groupName != null) {
                pendingOpenHaptic = true;
            }
            currentGroupName = groupName;
            updateInverseCloseButton();
            sphereEngine.setPinnedGroupName(groupName);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        
        Intent hideIntent = new Intent(this, SphereWidgetProvider.class);
        hideIntent.setAction("dev.jaimin.auraorbit.WIDGET_HIDE");
        sendBroadcast(hideIntent);

        // Always hide system bars on resume to ensure the activity stays immersive
        // if the user pulled down the notification shade.
        hideSystemBars();
        updateInverseCloseButton();

        if (pendingOpenHaptic) {
            pendingOpenHaptic = false;
            HapticHelper.tickSphereOpen(findViewById(android.R.id.content), this);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Intent showIntent = new Intent(this, SphereWidgetProvider.class);
        showIntent.setAction("dev.jaimin.auraorbit.WIDGET_SHOW");
        sendBroadcast(showIntent);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if (event.getAction() == android.view.MotionEvent.ACTION_OUTSIDE) {
            if (sphereEngine != null) {
                sphereEngine.fanOutAndFinish();
            } else {
                finish();
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (sphereEngine != null) {
            sphereEngine.fanOutAndFinish();
        } else {
            super.onBackPressed();
        }
    }

    private static class BlurBackgroundDrawable extends android.graphics.drawable.GradientDrawable {
        private final int customLeft;
        private final int customTop;
        private final int customRight;
        private final int customBottom;

        public BlurBackgroundDrawable(int left, int top, int right, int bottom) {
            super();
            setShape(OVAL);
            setColor(android.graphics.Color.TRANSPARENT);
            this.customLeft = left;
            this.customTop = top;
            this.customRight = right;
            this.customBottom = bottom;
            super.setBounds(left, top, right, bottom);
        }

        @Override
        public void setBounds(int left, int top, int right, int bottom) {
            super.setBounds(customLeft, customTop, customRight, customBottom);
        }

        @Override
        public void setBounds(@NonNull android.graphics.Rect bounds) {
            super.setBounds(customLeft, customTop, customRight, customBottom);
        }
    }

    private android.widget.ImageButton createInverseCloseButton() {
        float density = getResources().getDisplayMetrics().density;
        int sizePx = Math.round(44 * density);
        int padPx = Math.round(10 * density);
        int baseMarginPx = Math.round(16 * density);

        android.widget.ImageButton btn = new android.widget.ImageButton(this);
        btn.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        btn.setColorFilter(android.graphics.Color.WHITE);
        btn.setContentDescription("Close sphere");
        btn.setPadding(padPx, padPx, padPx, padPx);
        btn.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);

        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bg.setColor(0xB312141E);
        bg.setStroke(Math.max(1, Math.round(1.5f * density)), 0x80FFFFFF);
        btn.setBackground(bg);
        btn.setElevation(6 * density);

        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                sizePx, sizePx, android.view.Gravity.TOP | android.view.Gravity.END);
        lp.setMargins(baseMarginPx, baseMarginPx, baseMarginPx, baseMarginPx);
        btn.setLayoutParams(lp);

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(btn, (v, insets) -> {
            androidx.core.graphics.Insets sys = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            android.widget.FrameLayout.LayoutParams p =
                    (android.widget.FrameLayout.LayoutParams) v.getLayoutParams();
            p.topMargin = baseMarginPx + sys.top;
            p.rightMargin = baseMarginPx + sys.right;
            v.setLayoutParams(p);
            return insets;
        });

        btn.setOnClickListener(v -> {
            if (sphereEngine != null) {
                sphereEngine.fanOutAndFinish();
            } else {
                finish();
            }
        });
        return btn;
    }

    private void updateInverseCloseButton() {
        if (btnCloseInverse == null) return;
        android.content.SharedPreferences prefs =
                androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        String invKey = currentGroupName != null
                ? SphereMath.PREF_INVERSE_SPHERE + "_" + currentGroupName
                : SphereMath.PREF_INVERSE_SPHERE;
        boolean inverse = prefs.getBoolean(invKey, false);
        btnCloseInverse.setVisibility(inverse ? android.view.View.VISIBLE : android.view.View.GONE);
    }
}
