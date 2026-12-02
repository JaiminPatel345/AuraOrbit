package dev.jaimin.auraorbit;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.android.AndroidWallpaperListener;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.DepthTestAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.IntAttribute;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;

import com.badlogic.gdx.input.GestureDetector;
import com.badlogic.gdx.math.Intersector;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.Ray;
import com.badlogic.gdx.graphics.g3d.decals.CameraGroupStrategy;
import com.badlogic.gdx.graphics.g3d.decals.Decal;
import com.badlogic.gdx.graphics.g3d.decals.DecalBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * SphereEngine.java — The libGDX 3D Rendering Core
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * This is the heart of AuraOrbit — a libGDX ApplicationListener that renders
 * a true 3D sphere populated by app icon decals. It implements:
 *
 * ─── Rendering Pipeline ────────────────────────────────────────────────────
 *
 * 1. **Background Layer** (SpriteBatch, 2D)
 *    Always rendered. Priority chain: custom photo (BackgroundStore /
 *    AppFetcher.loadBackgroundTexture) when one is set; else the current
 *    system (static) wallpaper mirrored via WallpaperManager.getDrawable()
 *    so the live wallpaper appears transparent; else a procedural vertical
 *    gradient texture as a final fallback.
 *
 * 2. **Group Backdrop Layer** (ModelBatch, 3D)
 *    Renders translucent colored convex-hull polygon patches behind each app
 *    group cluster. These patches are built as padded spherical polygons that
 *    precisely cover the group's icons, and they rotate rigidly with the sphere.
 *    IntAttribute.CullFace=GL_NONE makes patches visible from both the front
 *    and back of the sphere, so users can see where a group is even when it is
 *    on the far side.
 *
 * 3. **App Icon Layer** (DecalBatch, 3D billboarded)
 *    Renders app icons as 2D textured decals positioned in 3D space on
 *    the sphere surface. Each decal uses lookAt() billboarding to always
 *    face the camera. Icons on the far side of the sphere are scaled down
 *    and dimmed (depth-based scale/alpha) for a natural parallax effect.
 *
 * 4. **Empty-state hint** (SpriteBatch, 2D)
 *    When no apps are selected, a centered text hint is rendered on top of
 *    the background instructing the user to open AuraOrbit settings.
 *
 * ─── Physics ────────────────────────────────────────────────────────────────
 *
 * - Rotation uses Quaternions exclusively (no Euler angles → no Gimbal Lock)
 * - User flings apply angular velocity with exponential friction (decays naturally)
 * - Idle spin uses a SEPARATE friction-free constant rotation (no pulse/stop cycle):
 *   idleBlend ramps from 0→1 over 1.5s after IDLE_DELAY seconds without interaction.
 *   Both idle rotation and decaying fling momentum can coexist in the same frame.
 * - All math is delta-time dependent for frame-rate independence
 * - Drag and physics rotations use pre-multiplication (mulLeft) so they always
 *   operate in world space regardless of accumulated sphere orientation.
 *
 * ─── Layout ─────────────────────────────────────────────────────────────────
 *
 * ALL N apps are placed on a single plain Fibonacci sphere for perfectly uniform
 * spacing. Every icon has the same inter-icon distance — grouped or not. Groups
 * stay spatially contiguous by ASSIGNING which Fibonacci lattice point each app
 * gets (a permutation), never by distorting the lattice.
 *
 * ─── Live Settings ──────────────────────────────────────────────────────────
 *
 * A SharedPreferences listener (strongly referenced in a field, because
 * SharedPreferences uses a WeakHashMap and would silently GC a lambda)
 * posts applyConfig() to the GL thread whenever a relevant key changes.
 * applyConfig() uses a snapshot string for deduplication — the same config
 * is never applied twice (prevents double-fire on resume + pref change).
 *
 * ─── Input ──────────────────────────────────────────────────────────────────
 *
 * - GestureDetector handles pan (one-finger rotation), fling (momentum),
 *   tap (preview-only launch), and pinch/two-finger-drag (priority rotation channel)
 * - Two-finger drag is the "priority channel": the launcher ignores two-finger
 *   drags on the wallpaper surface, so the sphere rotates without fighting the
 *   launcher's swipe-up / swipe-left one-finger gesture claims.
 * - 3D ray picking via Camera.getPickRay() + Intersector for app selection
 *
 * ─── Command-Gated Launching vs Direct-Tap Fallback ─────────────────────────
 *
 * AOSP-style launchers (Pixel Launcher, etc.) send an {@code android.wallpaper.tap}
 * command for every tap on empty workspace.  Apps launch ONLY via
 * {@link #onWallpaperTapCommand} on those launchers — the GestureDetector tap()
 * path is silenced on the home screen.  This is the safest path because the command
 * is emitted exclusively for taps on empty workspace; taps consumed by the app
 * drawer, icon grid, widgets, or search bar never produce it.
 *
 * Samsung One UI's launcher NEVER sends {@code android.wallpaper.tap} commands on
 * the home screen.  The field {@link #launcherSendsCommands} starts {@code false};
 * the first command received in {@link #onWallpaperTapCommand} from a REAL home
 * engine (not preview) flips it {@code true} permanently for the session.  When
 * the flag stays {@code false} (no command ever arrived from home), the GestureDetector
 * tap() path activates as a direct-tap fallback so that Samsung users can launch apps.
 *
 * On One UI, the launcher signals "leaving the plain home screen" (drawer/recents/
 * edit mode) by zooming the wallpaper out via {@code onZoomChanged} (API 30).  The
 * {@link #wallpaperZoom} field tracks this zoom level; the direct-tap path suppresses
 * launching when {@code wallpaperZoom > 0.4f} to guard against accidental launches
 * while the app drawer or recents overlay is open.
 *
 * ─── One UI Preview Bug: tap commands on every finger-up ─────────────────────
 *
 * Samsung One UI's wallpaper-PREVIEW screen DOES send {@code android.wallpaper.tap}
 * commands — and fires them on every finger-up, including releases of rotation drags.
 * This caused two separate bugs:
 *
 * 1. "Moving sphere in preview opens app when I release my finger" — the command
 *    fired at the end of every drag in preview mode.
 * 2. "Clicking not working on home, but works in preview" — if {@link #onWallpaperTapCommand}
 *    were allowed to set {@link #launcherSendsCommands} during preview, the SHARED
 *    engine would believe the launcher supports commands and suppress direct taps on
 *    the home screen, where One UI home NEVER sends them.
 *
 * Fix: {@link #onWallpaperTapCommand} ignores commands entirely when
 * {@link #isPreviewMode} is {@code true}.  Preview launching works through the
 * GestureDetector tap() path, which correctly distinguishes taps from drag releases.
 * Only home-screen commands (non-preview) are valid proof that the launcher supports
 * the command protocol.
 *
 * In the wallpaper-picker preview there is no launcher, so no commands arrive and
 * {@link #launcherSendsCommands} stays {@code false}.  The GestureDetector path
 * therefore also fires in preview mode ({@link #isPreviewMode}), which is exactly
 * the right behavior for testing tap-to-launch without going to the home screen.
 */
public class SphereEngine implements ApplicationListener, AndroidWallpaperListener {

    private static final String TAG = "AuraOrbit.Engine";

    // ─── Android Context (passed from MyWallpaperService) ───────────────
    private final Context context;

    /**
     * When {@code true} this engine is running inside {@link SphereModeActivity}
     * and owns ALL input exclusively (no launcher gesture conflict, no page
     * isolation, no command gating).
     *
     * <p>Additive flag: every branch that checks this is a new {@code if (activityMode)}
     * guard that did not exist before — wallpaper-mode behavior is unchanged.
     */
    private final boolean activityMode;
    public boolean applyPositionAndScale = false;
    private boolean touchStartedOutsideSphere = false;
    private volatile boolean permanentSphereEnabled = false;

    private boolean isSphereFeatureEnabled() {
        return SphereMath.isSphereFeatureEnabled(activityMode, pinnedGroupName, permanentSphereEnabled);
    }

    // ─── Camera & Rendering ─────────────────────────────────────────────
    private PerspectiveCamera camera;
    private SpriteBatch spriteBatch;       // For 2D background and empty-state hint
    private DecalBatch decalBatch;         // For 3D billboarded app icons
    private ModelBatch modelBatch;         // For 3D group backdrop meshes

    // ─── Background Textures ────────────────────────────────────────────
    /**
     * User-selected background photo loaded from BackgroundStore, or null
     * when no photo has been selected or showBackground is false.
     * Falls back to gradientTexture when null.
     */
    private Texture backgroundTexture;

    /**
     * Procedural 1×256 vertical gradient (dark navy top → slightly lighter navy bottom).
     * Always created in create() so there is always something to draw behind the sphere.
     * Disposed in dispose() and recreated in applyConfig() rebuilds.
     */
    private Texture gradientTexture;

    // ─── User-configurable settings (read by readConfig) ─────────────────
    /**
     * Whether to attempt loading a user photo background (pref_show_background).
     * When false, backgroundTexture stays null and only gradientTexture is drawn.
     */
    private boolean showBackground;

    // ─── Icon size slider range constants ────────────────────────────────
    /**
     * Minimum icon size in world units, corresponding to slider value 0 (pref 0–100).
     * Shared between readConfig() and distributeNodesOnSphere() so the packing-density
     * formula always uses the same bounds as the slider mapping.
     */
    private static final float ICON_SIZE_MIN = 0.6f;

    /**
     * Maximum icon size in world units, corresponding to slider value 100 (pref 0–100).
     * Shared between readConfig() and distributeNodesOnSphere() so the packing-density
     * formula always uses the same bounds as the slider mapping.
     */
    private static final float ICON_SIZE_MAX = 2.0f;

    // ─── Sphere State ───────────────────────────────────────────────────
    private float sphereRadius;            // Slider-defined maximum sphere radius (world units)
    private float iconSize;                // Configurable icon dimensions
    private float rotationSpeedFactor;     // Multiplier for auto-spin and fling
    private float sphereScale = 1.0f;      // Custom size multiplier from position editor
    private boolean inverseSphere = false; // Inside-out full-screen view
    private boolean tiltToLookEnabled = true;

    // ─── Tilt-to-Look sensor state (TYPE_ROTATION_VECTOR, no permissions) ─
    private SensorManager sensorManager;
    private Sensor rotationSensor;
    private boolean sensorRegistered = false;
    private boolean hasTiltBaseline = false;
    private final Quaternion rawSensorQuat = new Quaternion();
    private final Quaternion tiltBaselineQuat = new Quaternion();
    private final float[] tiltRotMatrix = new float[9];
    private final float[] tiltSpinOut = new float[2];
    private float tiltSpinX = 0f;
    private float tiltSpinY = 0f;
    private final Vector3 baseCamPos = new Vector3();

    private final SensorEventListener tiltSensorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR || !tiltToLookEnabled) {
                return;
            }
            SensorManager.getRotationMatrixFromVector(tiltRotMatrix, event.values);
            rawSensorQuat.setFromAxes(
                    tiltRotMatrix[0], tiltRotMatrix[1], tiltRotMatrix[2],
                    tiltRotMatrix[3], tiltRotMatrix[4], tiltRotMatrix[5],
                    tiltRotMatrix[6], tiltRotMatrix[7], tiltRotMatrix[8]
            );
            if (!hasTiltBaseline) {
                tiltBaselineQuat.set(rawSensorQuat);
                tiltSpinX = 0f;
                tiltSpinY = 0f;
                hasTiltBaseline = true;
                return;
            }
            SphereMath.computeTiltSpinRates(
                    rawSensorQuat.x, rawSensorQuat.y, rawSensorQuat.z, rawSensorQuat.w,
                    tiltBaselineQuat.x, tiltBaselineQuat.y, tiltBaselineQuat.z, tiltBaselineQuat.w,
                    tiltSpinOut
            );
            tiltSpinX = tiltSpinOut[0];
            tiltSpinY = tiltSpinOut[1];
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
        }
    };

    /**
     * Adaptive layout radius — computed after apps are loaded in buildScene.
     * Grows with app count (0.52 × iconSize × √N) so sparse sets still look
     * like a sphere, never exceeds the user's sphereRadius slider value, and
     * never falls below 1.6 × iconSize. Used for ALL node placement and
     * depth-normalisation math.
     *
     * computeCameraDistance() continues to use sphereRadius (the slider) so
     * the camera is a fixed reference: a small effective sphere appears
     * proportionally small/dense; a full one fills screen width exactly.
     */
    private float effectiveRadius;

    /**
     * Packing-density icon size — computed after effectiveRadius is clamped.
     *
     * The Icon Size slider maps to a "pack fraction" [0.55 .. 0.95] of the Fibonacci
     * lattice spacing.  effectiveIconSize = min(iconSize, packFraction × spacing),
     * where spacing = 3.545 × effectiveRadius / √N.
     *
     * Uncapped regime: spacing = 1.843 × iconSize, so packFraction × spacing ≥
     * 1.013 × iconSize ≥ iconSize for the entire [0.55..0.95] range — min() always
     * returns iconSize, preserving identity (the slider is also live here via iconSize).
     *
     * Capped regime (screen-width cap binds, e.g. Galaxy S25 Ultra with ~60 apps):
     * spacing is fixed (effectiveRadius cannot grow), so packFraction directly controls
     * effectiveIconSize across a broad, visible range.  Previously the bound was the
     * CONSTANT 1/(0.52 × √N) × effectiveRadius ≈ 0.543 × spacing, making the slider's
     * upper range completely dead.  The pack-fraction approach keeps the slider live.
     *
     * 0.95 spacing is the upper bound so icons never overlap (5% clearance to neighbor).
     *
     * Used everywhere icon size drives visual output: decal dimensions, hit
     * radius, group cloth pad. NOT used in computeCameraDistance (camera stays
     * slider-referenced) and NOT in the effectiveRadius formula itself.
     */
    private float effectiveIconSize;

    private List<AppFetcher.AppNode> appNodes;  // The loaded app data
    private Array<Decal> decals;           // libGDX decals for each app
    /**
     * Parallel to {@link #decals}: maps decal index → nodePositions index.
     * Icons can fail to rasterize (iconRegion == null), so createDecals() skips
     * those nodes via {@code continue}. Without this map every later decal would
     * be paired with the wrong node position in renderDecals().
     */
    private IntArray decalNodeIndex;       // decal i → nodePositions[decalNodeIndex.get(i)]
    private Vector3[] nodePositions;       // Uniform-Fibonacci positions on effectiveRadius sphere

    /**
     * The master rotation quaternion for the entire sphere.
     * All node positions are transformed by this quaternion each frame.
     * Using quaternions prevents gimbal lock that would occur with
     * sequential Euler angle rotations (rotateX then rotateY).
     */
    private Quaternion sphereRotation;

    /**
     * Angular velocity vector for USER FLINGS ONLY. Each component represents
     * rotation speed (radians/sec) around that world axis. Applied to
     * sphereRotation each frame via quaternion pre-multiplication (mulLeft),
     * which keeps the rotation in world space regardless of accumulated
     * sphere orientation. Decays to zero via exponential friction after a fling.
     *
     * NOTE: idle auto-spin is NOT implemented through this vector. It uses a
     * separate idleBlend field and direct per-frame rotation to avoid the
     * pulse/stop/pulse artifact that impulse + friction creates.
     */
    private Vector3 angularVelocity;

    /**
     * Friction coefficient — multiplied against angularVelocity each frame.
     * 0.97 gives a smooth ~1 second glide stop at 120 FPS.
     * (0.97^120 ≈ 0.026, so velocity drops to 2.6% after 1 second)
     * Only applied to fling momentum; idle spin bypasses friction entirely.
     */
    private static final float FRICTION = 0.97f;

    /**
     * Below this velocity magnitude, snap fling momentum to zero to prevent
     * eternal micro-spinning that wastes GPU cycles.
     */
    private static final float VELOCITY_EPSILON = 0.001f;

    /**
     * Sensitivity multiplier for drag-to-rotate. Converts screen pixels
     * of drag distance into radians of sphere rotation.
     */
    private static final float ROTATION_SENSITIVITY = 0.005f;

    /**
     * Base sensitivity multiplier for fling-to-spin. Scaled by
     * rotationSpeedFactor at fling time. Converts fling velocity
     * (pixels/sec) into angular velocity (radians/sec).
     */
    private static final float FLING_SENSITIVITY = 0.002f;

    /**
     * Idle auto-rotation speed in radians/sec (world Y axis).
     * Applied as a friction-free constant rotation (separate from fling physics)
     * so the sphere spins continuously without any pulse/stop cycle.
     * Scaled by rotationSpeedFactor when applied.
     */
    private static final float IDLE_SPIN_SPEED = 0.15f;

    /**
     * Smooth blend factor for idle spin ramp-in (0..1).
     * Ramps from 0 to 1 over 1.5 seconds after IDLE_DELAY expires.
     * Prevents a visible jump when idle spin first engages after a fling stops.
     * Reset to 0 immediately on user touch so the ramp restarts cleanly.
     */
    private float idleBlend = 1f;

    // ─── Group Backdrop Meshes ──────────────────────────────────────────
    private Array<ModelInstance> groupBackdrops;
    private Array<Model> groupModels;  // Must be disposed
    /**
     * Parallel to {@link #groupBackdrops}: the unit centroid direction of each
     * patch in sphere-local space. Used each frame to compute the rotated
     * z-component for front/back depth-cue opacity modulation.
     * vivid = front (facing camera), faint = far side (rotate to reach it).
     */
    private Array<Vector3> groupPatchDirs;

    // ─── Empty-state hint rendering ──────────────────────────────────────
    /**
     * BitmapFont used to render the empty-state hint message. Scaled to
     * device density in create(). Must be disposed.
     */
    private BitmapFont hintFont;

    /**
     * Pre-measured layout for the hint string. Built with Align.center so
     * hintFont.draw() centers the text around the x coordinate passed to it.
     * Rebuilt after any scale change.
     */
    private GlyphLayout hintLayout;

    // ─── Page Isolation State ───────────────────────────────────────────
    private float currentXOffset = 0f;     // 0.0–1.0 from onOffsetsChanged
    private float xOffsetStep = 0f;        // Fraction per page
    private int activePage = 0;            // User-configured target page
    private float pageVisibility = 1f;     // 0.0 (hidden) → 1.0 (full render)
    private boolean fanOutPending = false;
    private boolean lastOverlayInteractive = false;
    private int lastOverlaySize = 0;

    /**
     * Whether the launcher has ever reported a valid xOffsetStep > 0 at any
     * point in this session.  Once true it stays true.
     *
     * Used together with {@link #lastOffsetTimeNanos} to determine whether
     * offsets are currently "live" (see {@link #updatePageVisibility}).
     *
     * Written on the main/GL thread (offset callbacks); read on the GL thread.
     * Declared {@code volatile} for cross-thread visibility.
     */
    private volatile boolean offsetEverSeen = false;

    /**
     * Nanosecond timestamp (from {@link System#nanoTime()}) of the most recent
     * offset event that arrived with xOffsetStep &gt; 0.
     *
     * Initialized to {@code Long.MIN_VALUE / 2} so the initial age calculation
     * (System.nanoTime() − lastOffsetTimeNanos) yields a very large positive
     * number, safely exceeding the 10-second liveness window.  Using half of
     * {@code Long.MIN_VALUE} avoids overflow when the difference is computed.
     *
     * On real offset-reporting launchers (Pixel Launcher, etc.) this timestamp
     * is refreshed continuously while the user swipes, so offsets stay live
     * indefinitely.  An isolated spurious event from an OEM transition expires
     * after 10 seconds, causing {@link #updatePageVisibility} to fall back to
     * dead-reckoning.
     *
     * Written on the main/GL thread (offset callbacks); read on the GL thread.
     * Declared {@code volatile} for cross-thread visibility.
     */
    private volatile long lastOffsetTimeNanos = Long.MIN_VALUE / 2;

    /**
     * Dead-reckoning page estimate for offset-silent launchers (e.g. Samsung
     * One UI on the Galaxy S25 Ultra, which never reports xOffsetStep).
     *
     * <b>Relative anchor</b>: reset to {@link #activePage} in every
     * {@link #applyConfig} call (fresh engine start, rebuild after any settings
     * change, including a change of the Sphere page preference).  This makes the
     * "Sphere page" relative on One UI — the sphere is always visible on the page
     * where the wallpaper was applied or last restarted; swiping N pages away hides
     * it, swiping back shows it.
     *
     * Incremented/decremented in {@link #commitPageSwipe} after each committed
     * horizontal page swipe when offsets are not live (see {@link #offsetEverSeen}
     * / {@link #lastOffsetTimeNanos}).  Clamped to [0, 8] so boundary pages always
     * re-sync after enough swipes.
     *
     * Written and read exclusively on the GL thread (libGDX input callbacks run
     * on the GL thread) — plain int, no volatile needed.
     *
     * Drift caveat: partial swipes below the 30% threshold are ignored, so the
     * dead-reckoning can drift if the user frequently cancels swipes.  Clamping
     * at the extremes re-syncs when the user reaches the first or last page.
     */
    private int inferredPage = 0;

    // ─── Per-gesture horizontal drag accumulation (for page inference) ──

    /**
     * Accumulated horizontal drag (screen pixels) for the current gesture,
     * reset at the start of each new gesture (first pan() after idle/touchdown).
     * Used to decide whether the swipe committed a full page change.
     *
     * Written and read on the GL thread (GestureDetector callbacks run on the
     * GL thread) — plain float, no volatile needed.
     */
    private float totalDx = 0f;

    /**
     * Accumulated vertical drag (screen pixels) for the current gesture.
     * Used alongside {@link #totalDx} to reject near-vertical swipes from the
     * page-inference path (they are likely pull-down notification shade gestures,
     * not horizontal page swipes).
     */
    private float totalDy = 0f;

    /**
     * True while a pan gesture is in progress (between the first pan() call
     * and panStop/fling).  Set to {@code false} initially and on reset; set
     * to {@code true} on the first pan() call after a touch-down.  Allows
     * {@link #pan} to detect the start of a new gesture and reset totalDx/totalDy.
     */
    private boolean panInProgress = false;

    /**
     * Guard flag that prevents double-counting a committed page swipe.
     * A fling can follow a panStop; without this flag both would each try to
     * count the same gesture.  Set to {@code true} the first time a gesture
     * is counted (in either panStop or fling); reset to {@code false} at the
     * start of each new gesture.
     *
     * Written and read on the GL thread — plain boolean, no volatile needed.
     */
    private boolean gestureCounted = false;

    // ─── Visibility ─────────────────────────────────────────────────────
    private boolean isVisible = true;

    /**
     * Whether the wallpaper is currently shown in the wallpaper-picker preview
     * (as opposed to the live home screen). Set by {@link #previewStateChange}.
     *
     * In preview mode, launcher tap commands are never sent (there is no launcher),
     * so the GestureDetector tap() path is the only way to test app launching.
     * On the real home screen, the command-gated path {@link #onWallpaperTapCommand}
     * is used instead and GestureDetector tap() is silenced.
     *
     * Default: false (assume home screen until told otherwise).
     */
    private boolean isPreviewMode = false;

    /**
     * Timestamp of the last successful app launch (from {@link System#currentTimeMillis()}).
     * Used to debounce double-fires: if a launch is requested within
     * {@link #LAUNCH_DEBOUNCE_MS} of the previous one it is silently ignored.
     * 0 means no previous launch this session.
     */
    private long lastLaunchTime = 0L;

    /**
     * Minimum milliseconds that must elapse between consecutive app launches.
     * Guards against the rare case where both the wallpaper tap command and
     * the GestureDetector tap() fire for the same physical tap (e.g. in preview).
     */
    private static final long LAUNCH_DEBOUNCE_MS = 500L;

    // ─── In-sphere launch animation ─────────────────────────────────────

    /**
     * Duration in seconds for the out-animation when an icon is tapped:
     * the tapped icon zooms up while the rest of the sphere fades out.
     */
    private static final float LAUNCH_ANIM_DURATION = 0.22f;

    /**
     * Node index of the icon currently animating toward launch, or -1 when
     * no launch animation is in progress. Reset to -1 after the actual
     * startActivity call and also in applyConfig() on scene rebuild.
     */
    private int launchingNodeIdx = -1;

    /**
     * Normalized launch animation progress [0, 1].
     * Advanced by delta / LAUNCH_ANIM_DURATION each frame while launchingNodeIdx >= 0.
     * When it reaches 1 the deferred startActivity fires and returnAnim is armed.
     */
    private float launchAnim = 0f;

    /**
     * Package name deferred for launch — set when the animation starts so the
     * actual startActivity can fire at the end of the animation.
     */
    private String pendingLaunchPkg = null;

    /**
     * Return animation factor [0, 1]. Driven from 0 → 1 over 0.3 s when the
     * wallpaper becomes visible again after a launch (setVisible(true) with
     * returnAnimPending == true). Multiplied into scale/alpha everywhere that
     * pageVisibility already scales things, so the sphere "appears" by growing
     * and fading in from slightly below full size.
     *
     * Initialized to 1 so the sphere is always visible before the first launch.
     * Reset to 1 in applyConfig() and previewStateChange() so it can never
     * wedge at 0 due to interrupted animations.
     */
    private float returnAnim = 1f;

    /** Duration in seconds for the return animation (sphere fading back in). */
    private static final float RETURN_ANIM_DURATION = 0.3f;

    /**
     * True when a return animation should begin the next time setVisible(true) is
     * called. Set to true when a launch fires; cleared by setVisible(true) when it
     * starts the return animation by setting returnAnim = 0.
     */
    private boolean returnAnimPending = false;

    /**
     * Per-frame easeOut scale factor derived from returnAnim: lerp(0.85, 1.0, easeOut(t)).
     * Recomputed in render() and consumed by renderDecals() and renderGroupBackdrops()
     * without extra allocations.
     */
    private float returnScaleFactor = 1f;

    /**
     * Per-frame alpha factor derived from returnAnim: easeOut(t) (0 → 1).
     * Recomputed in render() and consumed by renderDecals() and renderGroupBackdrops().
     */
    private float returnAlphaFactor = 1f;

    /**
     * Whether the current launcher has ever sent an {@code android.wallpaper.tap}
     * command to this session.  Starts {@code false} (unknown / Samsung-assumed).
     *
     * <p>OEM split: AOSP launchers (Pixel Launcher, AOSP Launcher3, etc.) send the
     * {@code android.wallpaper.tap} command for every tap on empty workspace.
     * Samsung One UI's launcher NEVER sends this command — raw touch events reach
     * the wallpaper but the command protocol is absent.
     *
     * <p>Set {@code true} permanently in {@link #onWallpaperTapCommand} the moment
     * the first command arrives (proving this launcher supports the protocol).
     * Once {@code true} it stays {@code true} for the session — the launcher
     * identity does not change at runtime.
     *
     * <p>When {@code false} (no command ever received), {@link #tap} uses a
     * direct-tap fallback to launch apps, guarded by {@link #wallpaperZoom}.
     *
     * <p>Declared {@code volatile} because it is written on the main thread
     * (in {@link #onWallpaperTapCommand}, which is called from
     * {@code AuraOrbitEngine.onCommand}) and read on the GL thread (in {@link #tap}).
     */
    private volatile boolean launcherSendsCommands = false;

    /**
     * Current wallpaper zoom level as reported by
     * {@code WallpaperService.Engine.onZoomChanged} (API 30).
     * 0 = home screen (fully zoomed in, sphere fully visible);
     * 1 = fully zoomed out (drawer / recents / edit mode).
     *
     * <p>Used exclusively as a drawer guard in the {@link #tap} direct-tap
     * fallback path: launching is suppressed when {@code wallpaperZoom > 0.4f}
     * because One UI zooms the wallpaper whenever the user leaves the plain
     * home screen view (opening the app drawer, recents, or widget edit mode).
     * This gives us a reliable "not home" signal even though One UI never
     * sends {@code android.wallpaper.tap} commands.
     *
     * <p>Clamped to [0, 1] by the setter.  Declared {@code volatile} because it
     * is written on the main thread (forwarded from
     * {@code AuraOrbitEngine.onZoomChanged}) and read on the GL thread (in tap()).
     */
    private volatile float wallpaperZoom = 0f;

    // ─── Launcher-claimed gesture revert (fixes issue #14) ──────────────
    //
    // On AOSP/Pixel launchers an upward swipe opens the app drawer AND spins
    // the sphere simultaneously — a double action that feels broken.  The launcher
    // can't be blocked (OS design), but the sphere can gracefully DECLINE gestures
    // the launcher claims.
    //
    // Signal: onZoomChanged streams continuously while the drawer opens
    // (wallpaperZoom rises from 0 → ~0.33+ within tens of ms).  We treat
    // wallpaperZoom > ZOOM_CLAIM_THRESHOLD as "launcher owns this gesture".
    //
    // Mechanism: when the zoom claim is detected during or shortly after a
    // one-finger gesture, we slerp sphereRotation back to the pre-gesture
    // snapshot — "the drawer opens, the sphere politely un-spins".

    /**
     * Snapshot of sphereRotation captured at the start of each one-finger gesture
     * (pointer == 0 touchDown).  Used as the target for revert animation when the
     * launcher claims the gesture via wallpaperZoom rising above ZOOM_CLAIM_THRESHOLD.
     * Initialized to identity; only valid when gestureSnapshotValid is true.
     */
    private final Quaternion gestureStartRotation = new Quaternion();

    /**
     * True when gestureStartRotation holds a valid snapshot for the current gesture.
     * Set true on pointer-0 touchDown; cleared when the revert animation finishes or
     * when a new gesture starts with low zoom (user wins).
     * Invalidated when pinchActive becomes true (two-finger gestures never trigger revert).
     */
    private boolean gestureSnapshotValid = false;

    /**
     * True while the sphere is animating back to gestureStartRotation because the
     * launcher claimed the gesture (wallpaperZoom exceeded ZOOM_CLAIM_THRESHOLD).
     * While active: pan() rotation is suppressed; fling momentum is zeroed.
     * Cleared when the slerp converges (dot product > 0.99995) or when a new
     * genuine gesture starts with wallpaperZoom < 0.05.
     */
    private boolean revertActive = false;

    /**
     * Time elapsed since the revert animation started, in seconds.
     * Advanced by delta each frame while revertActive is true.
     * Reset to 0f when a new revert begins.
     */
    private float revertTimer = 0f;

    /**
     * Nanosecond timestamp (System.nanoTime()) of when the last one-finger gesture
     * ended (panStop or fling).  Initialized to Long.MIN_VALUE/2 so the initial age
     * is safely huge (no gesture has ended yet).
     * Used to extend the revert-trigger window for CLAIM_WINDOW_NS after gesture end,
     * since the zoom signal can arrive tens of ms after the finger lifts.
     */
    private long lastGestureEndNanos = Long.MIN_VALUE / 2;

    /**
     * wallpaperZoom threshold above which the engine treats the gesture as
     * claimed by the launcher (drawer opening).  0.15 is reliably above the
     * idle home-screen noise (0) and well below the steady-state drawer zoom
     * (~0.33+ on Pixel Launcher).
     */
    private static final float ZOOM_CLAIM_THRESHOLD = 0.15f;

    /**
     * Duration of the revert slerp animation in seconds.  0.25 s feels snappy
     * but not jarring — the sphere un-spins just as the drawer slides open.
     */
    private static final float REVERT_DURATION = 0.25f;

    /**
     * Time window after a gesture ends (in nanoseconds) during which a rising
     * wallpaperZoom can still trigger the revert.  400 ms covers the typical
     * delay between finger-lift and the first onZoomChanged callback from the
     * Pixel Launcher drawer animation.
     */
    private static final long CLAIM_WINDOW_NS = 400_000_000L; // 400 ms

    // ─── Reusable math objects (avoid GC pressure) ──────────────────────
    private final Vector3 tmpVec = new Vector3();
    private final Vector3 tmpVec2 = new Vector3();
    private final Quaternion tmpQuat = new Quaternion();
    private final Matrix4 tmpMat = new Matrix4();

    // ─── Interaction tracking ───────────────────────────────────────────
    private boolean userInteracting = false;
    /** Throttle for the owner-requested live visibility debug dump (1 Hz). */
    private float visDebugTimer = 0f;

    private float idleTimer = 0.5f;
    private static final float IDLE_DELAY = 0.5f; // Seconds before auto-spin resumes

    // ─── Two-finger drag state ──────────────────────────────────────────
    /**
     * WHY TWO-FINGER DRAG EXISTS — Launcher gesture conflict:
     *
     * Android live wallpapers cannot consume single-pointer (one-finger) touch
     * events because the home screen launcher always claims them first:
     * swipe-up opens the app drawer, swipe-left opens Discover, etc. This makes
     * one-finger sphere rotation unreliable — the launcher fights the wallpaper
     * for every gesture.
     *
     * The launcher ignores two-finger drags on the home screen (it only acts on
     * them as pinch-zoom on its own views, which are not the wallpaper). The
     * AndroidLiveWallpaper backend forwards ALL pointer events to libGDX when
     * touch is enabled, so the wallpaper reliably receives two-finger drags.
     *
     * This makes two-finger drag the wallpaper's "priority channel" — a
     * dedicated gesture the launcher won't fight over.
     *
     * pinchActive: true while two pointers are down (between first pinch() and
     * pinchStop()). Used to gate out one-finger pan() so the two gestures
     * never double-apply rotation in the same frame.
     *
     * lastPinchMidX/Y: screen-space midpoint from the previous pinch() call,
     * used to compute the per-frame delta that drives rotation.
     */
    private boolean pinchActive = false;
    private float lastPinchMidX = 0f;
    private float lastPinchMidY = 0f;

    // ─── Edge exclusion zones (issue #14, round 2) ──────────────────────
    /**
     * True while the current one-finger gesture STARTED in the top or bottom
     * screen-edge zone. Such gestures belong to the system on every launcher
     * (top = notification shade, bottom = gesture nav / drawer-from-dock) and
     * emit no wallpaper signal whatsoever — so the sphere must simply never
     * react to them: no rotation, no fling momentum, no page counting.
     */
    private boolean edgeClaimedGesture = false;
    /** Fraction of screen height treated as system edge at top and bottom. */
    private static final float EDGE_EXCLUSION_FRACTION = 0.07f;

    // ─── Live settings listener ──────────────────────────────────────────

    /**
     * Keys that SphereEngine cares about. When any of these change, applyConfig()
     * is posted to the GL thread to rebuild the scene.
     */
    private static final Set<String> RELEVANT_KEYS = Set.of(
            "selected_app_packages",
            WidgetStore.PREF_WIDGETS_JSON,
            "pref_show_background",
            BackgroundStore.PREF_BACKGROUND_VERSION,
            "pref_sphere_radius",
            "pref_icon_size",
            "pref_rotation_speed",
            "pref_active_page",
            "pref_total_pages",
            "pref_target_fps",
            "pref_sphere_x",
            "pref_sphere_y",
            "pref_sphere_scale",
            "pref_sphere_position",
            "pref_gesture_capture_scale_percent",
            SphereMath.PREF_PERMANENT_SPHERE_ENABLED,
            SphereMath.PREF_INVERSE_SPHERE,
            SphereMath.PREF_TILT_TO_LOOK_GLOBAL,
            SphereMath.PREF_TILT_TO_LOOK_PERMANENT
    );

    /**
     * STRONG reference to the preference change listener.
     *
     * SharedPreferences internally stores listeners in a WeakHashMap, so a
     * listener registered as an inline lambda or anonymous class with no other
     * strong reference will be silently garbage-collected, causing the engine
     * to stop reacting to settings changes without any warning or exception.
     * Holding the reference here prevents that.
     */
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    /**
     * Snapshot string of the last applied configuration, used to deduplicate
     * applyConfig() calls. SharedPreferences listeners fire on every write even
     * when the value is unchanged, and resume() also triggers a rebuild — this
     * snapshot comparison makes both idempotent at negligible cost.
     */
    private String lastConfigSnapshot = "";

    /**
     * If non-null, this engine instance is running inside a pinned widget,
     * and should only render apps belonging to this specific group.
     */
    private String pinnedGroupName = null;
    private java.util.List<String> tempPackages = null;

    public void setTempPackages(java.util.List<String> tempPackages) {
        this.tempPackages = tempPackages;
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Constructor
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * @param context The Android context (WallpaperService). Used for
     *                PackageManager, BackgroundStore, SharedPreferences.
     *                Note: AndroidLiveWallpaperService extends Service
     *                extends Context, so the service itself IS a Context.
     */
    public SphereEngine(Context context) {
        this(context, false, null);
    }

    /**
     * Activity-mode constructor.
     *
     * @param context      The Android context ({@link SphereModeActivity}).
     * @param activityMode {@code true} when running inside a fullscreen activity
     *                     that owns all input exclusively.
     * @param pinnedGroupName The name of the group to display exclusively, or null for all apps.
     */
    public SphereEngine(Context context, boolean activityMode, String pinnedGroupName) {
        this.context = context;
        this.activityMode = activityMode;
        this.pinnedGroupName = pinnedGroupName;
        if (activityMode) {
            this.pageVisibility = 0f;
        }
    }

    /**
     * Updates the pinned group name dynamically (used when SphereModeActivity receives onNewIntent).
     */
    public void setPinnedGroupName(String newGroupName) {
        if ((this.pinnedGroupName == null && newGroupName != null) || 
            (this.pinnedGroupName != null && !this.pinnedGroupName.equals(newGroupName))) {
            this.pinnedGroupName = newGroupName;
            // Force a rebuild to apply the new group filtering
            lastConfigSnapshot = ""; 
            applyConfig();
        }
    }

    public void fanOutAndFinish() {
        if (activityMode) {
            fanOutPending = true;
        } else {
            if (context instanceof android.app.Activity) {
                ((android.app.Activity) context).finish();
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  ApplicationListener — create()
    //  Called once when the GL context is ready
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public void create() {
        Log.i(TAG, "Creating SphereEngine...");

        // ─── Setup 3D camera ────────────────────────────────────────────
        // PerspectiveCamera with 67° FOV — standard for immersive 3D.
        // Position is set later in buildScene() based on sphereRadius.
        camera = new PerspectiveCamera(67f, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        camera.lookAt(0f, 0f, 0f);
        camera.near = 0.1f;
        camera.far = 100f;

        // ─── Initialize rendering systems ───────────────────────────────
        spriteBatch = new SpriteBatch();
        decalBatch = new DecalBatch(new CameraGroupStrategy(camera));
        modelBatch = new ModelBatch();

        // ─── Initialize physics state ───────────────────────────────────
        sphereRotation = new Quaternion().idt(); // Identity = no rotation
        // angularVelocity is for fling momentum only; idle spin uses idleBlend
        angularVelocity = new Vector3(0f, 0f, 0f);

        // ─── Build the gradient fallback background ──────────────────────
        // Always built so there is always something behind the sphere even
        // when no photo is selected. A 1×256 pixel tall texture is sufficient;
        // SpriteBatch stretches it full-screen.
        gradientTexture = buildGradientTexture();

        // ─── Initialize hint font for empty-state rendering ──────────────
        hintFont = new BitmapFont();
        hintFont.getData().setScale(Gdx.graphics.getDensity() * 1.1f);
        hintLayout = new GlyphLayout(hintFont,
                context.getString(R.string.wallpaper_hint_no_apps),
                Color.WHITE, 0, Align.center, false);

        // ─── Register live settings listener ────────────────────────────
        // We keep a strong reference in the field (prefListener) to prevent
        // the WeakHashMap inside SharedPreferences from GC-ing the listener.
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefListener = (p, key) -> {
            if (key != null && (RELEVANT_KEYS.contains(key) || (pinnedGroupName != null && key.endsWith("_" + pinnedGroupName)))) {
                Gdx.app.postRunnable(this::applyConfig);
            }
        };
        prefs.registerOnSharedPreferenceChangeListener(prefListener);

        // ─── Setup input handling ───────────────────────────────────────
        setupInput();

        // ─── Initial scene build ────────────────────────────────────────
        // applyConfig() reads prefs, builds the scene, and sets lastConfigSnapshot.
        applyConfig();

        Log.i(TAG, "SphereEngine created with " + (appNodes != null ? appNodes.size() : 0) + " apps");
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Config Reading — Extracts all relevant prefs into engine fields
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Reads all user-configurable preferences into engine fields.
     *
     * Centralizing pref reads here ensures create(), resume(), and the live
     * listener all apply the same set of keys in the same way, with no
     * accidental omissions.
     *
     * @param prefs  SharedPreferences to read from
     */
    private void readConfig(SharedPreferences prefs) {
        permanentSphereEnabled = prefs.getBoolean("pref_permanent_sphere_enabled", false);

        // Background visibility (replaces old pref_keep_wallpaper)
        showBackground = !activityMode && prefs.getBoolean("pref_show_background", true);

        // Active home-screen page for visibility fade.
        // User-facing value is 1-based (UI: 1 = first page, SeekBar range 1..9).
        // Internally we use 0-based index for all page-visibility math.
        // Default raw value 1 → internal 0 (first page).
        activePage = Math.max(0, prefs.getInt("pref_active_page", 1) - 1);

        // Sphere radius: pref value 20–100 mapped to world units 3.0–8.0
        int radiusPref = prefs.getInt("pref_sphere_radius", 50);
        sphereRadius = MathUtils.lerp(3.0f, 8.0f, radiusPref / 100f);

        // Icon size: pref value 0–100 mapped to world units ICON_SIZE_MIN–ICON_SIZE_MAX
        int iconPref = prefs.getInt("pref_icon_size", 50);
        if (pinnedGroupName != null) {
            iconPref = prefs.getInt("pref_icon_size_" + pinnedGroupName, iconPref);
        }
        iconSize = MathUtils.lerp(ICON_SIZE_MIN, ICON_SIZE_MAX, iconPref / 100f);

        // Rotation speed: pref value 10–300, divide by 100 to get factor, clamp to [0.1, 3.0]
        int speedPref = prefs.getInt("pref_rotation_speed", 100);
        if (pinnedGroupName != null) {
            speedPref = prefs.getInt("pref_rotation_speed_" + pinnedGroupName, speedPref);
        }
        rotationSpeedFactor = MathUtils.clamp(speedPref / 100f, 0.1f, 3.0f);

        String invKey = pinnedGroupName != null
                ? SphereMath.PREF_INVERSE_SPHERE + "_" + pinnedGroupName
                : SphereMath.PREF_INVERSE_SPHERE;
        inverseSphere = prefs.getBoolean(invKey, false);

        boolean globalTilt = prefs.getBoolean(SphereMath.PREF_TILT_TO_LOOK_GLOBAL, true);
        String tiltKey = pinnedGroupName != null
                ? "pref_tilt_to_look_" + pinnedGroupName
                : SphereMath.PREF_TILT_TO_LOOK_PERMANENT;
        tiltToLookEnabled = SphereMath.isTiltToLookEffective(globalTilt, prefs.getBoolean(tiltKey, true));

        // Target FPS
        try {
            String defaultFpsStr = prefs.getString("pref_target_fps", "120");
            String fpsStr = defaultFpsStr;
            if (pinnedGroupName != null) {
                fpsStr = prefs.getString("pref_target_fps_" + pinnedGroupName, defaultFpsStr);
            }
            int targetFps = Integer.parseInt(fpsStr);
            Gdx.graphics.setForegroundFPS(targetFps);
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse target fps", e);
        }

        Log.i(TAG, "Config — radius: " + sphereRadius + ", iconSize: " + iconSize
                + ", showBackground: " + showBackground + ", activePage: " + activePage
                + ", rotationSpeedFactor: " + rotationSpeedFactor);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Snapshot — Deduplication key for applyConfig()
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Returns a string snapshot of all RELEVANT_KEYS values from SharedPreferences.
     *
     * The snapshot is compared against {@link #lastConfigSnapshot} in applyConfig()
     * to skip redundant rebuilds. StringSets are sorted before concatenation so
     * the snapshot is order-independent (SharedPreferences StringSets have no
     * guaranteed iteration order).
     *
     * @return Pipe-delimited concatenation of current values for all RELEVANT_KEYS
     */
    private String configSnapshot() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        StringBuilder sb = new StringBuilder();

        sb.append(prefs.getBoolean("pref_permanent_sphere_enabled", false)).append('|');

        // selected_app_packages — sort for deterministic ordering
        Set<String> selectedApps = prefs.getStringSet("selected_app_packages", new java.util.HashSet<>());
        sb.append(new TreeSet<>(selectedApps)).append('|');

        sb.append(prefs.getString(WidgetStore.PREF_WIDGETS_JSON, "")).append('|');
        sb.append(prefs.getBoolean("pref_show_background", true)).append('|');
        sb.append(prefs.getInt(BackgroundStore.PREF_BACKGROUND_VERSION, 0)).append('|');
        sb.append(prefs.getInt("pref_sphere_radius", 50)).append('|');
        
        int iconPref = prefs.getInt("pref_icon_size", 50);
        if (pinnedGroupName != null) iconPref = prefs.getInt("pref_icon_size_" + pinnedGroupName, iconPref);
        sb.append(iconPref).append('|');
        
        int speedPref = prefs.getInt("pref_rotation_speed", 100);
        if (pinnedGroupName != null) speedPref = prefs.getInt("pref_rotation_speed_" + pinnedGroupName, speedPref);
        sb.append(speedPref).append('|');
        
        sb.append(prefs.getInt("pref_active_page", 1)).append('|'); // raw 1-based value (UI default)
        sb.append(prefs.getInt("pref_total_pages", 3)).append('|');
        
        String fpsPref = prefs.getString("pref_target_fps", "120");
        if (pinnedGroupName != null) fpsPref = prefs.getString("pref_target_fps_" + pinnedGroupName, fpsPref);
        sb.append(fpsPref).append('|');

        String scaleKey = pinnedGroupName != null ? "pref_sphere_scale_" + pinnedGroupName : "pref_sphere_scale";
        String posKey = pinnedGroupName != null ? "pref_sphere_position_" + pinnedGroupName : "pref_sphere_position";
        String xKey = pinnedGroupName != null ? "pref_sphere_x_" + pinnedGroupName : "pref_sphere_x";
        String yKey = pinnedGroupName != null ? "pref_sphere_y_" + pinnedGroupName : "pref_sphere_y";

        sb.append(prefs.getFloat(scaleKey, prefs.getFloat("pref_sphere_scale", 1.0f))).append('|');
        sb.append(prefs.getString(posKey, prefs.getString("pref_sphere_position", "center"))).append('|');
        sb.append(prefs.getFloat(xKey, prefs.getFloat("pref_sphere_x", 0f))).append('|');
        sb.append(prefs.getFloat(yKey, prefs.getFloat("pref_sphere_y", 0f))).append('|');

        String invKey = pinnedGroupName != null
                ? SphereMath.PREF_INVERSE_SPHERE + "_" + pinnedGroupName
                : SphereMath.PREF_INVERSE_SPHERE;
        String tiltKey = pinnedGroupName != null
                ? "pref_tilt_to_look_" + pinnedGroupName
                : SphereMath.PREF_TILT_TO_LOOK_PERMANENT;
        sb.append(prefs.getBoolean(invKey, false)).append('|');
        sb.append(prefs.getBoolean(SphereMath.PREF_TILT_TO_LOOK_GLOBAL, true)).append('|');
        sb.append(prefs.getBoolean(tiltKey, true)).append('|');

        // System-wallpaper mirror: changing the system wallpaper or granting
        // MANAGE_EXTERNAL_STORAGE must both trigger a background rebuild on next
        // resume(). getWallpaperId() needs no permission and is stable per-wallpaper.
        sb.append(AppFetcher.systemWallpaperId(context)).append('|');
        sb.append(AppFetcher.canReadSystemWallpaper(context));

        return sb.toString();
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  applyConfig() — GL-thread scene rebuild with snapshot deduplication
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Reads the current configuration and rebuilds the scene if anything changed.
     *
     * Must be called on the GL thread. Safe to call redundantly — the snapshot
     * comparison makes it a no-op when nothing has changed (e.g., resume() fires
     * twice, or a pref listener fires for an unrelated key that slipped through).
     *
     * ─── What is rebuilt ─────────────────────────────────────────────────
     *
     * - All app icon textures (disposed then re-fetched from PackageManager)
     * - Group backdrop 3D models (disposed then rebuilt from new WidgetStore data)
     * - Background texture (disposed then reloaded from BackgroundStore)
     * - Uniform Fibonacci node distribution (recalculated with new effectiveRadius)
     * - Decals (recreated with new iconSize)
     * - Camera position (repositioned via computeCameraDistance using sphereRadius)
     *
     * ─── What is NOT rebuilt ─────────────────────────────────────────────
     *
     * - Camera projection (update() is called but FOV and near/far stay)
     * - SpriteBatch, DecalBatch, ModelBatch (renderer lifetime = GL context)
     * - sphereRotation, angularVelocity (physics state is preserved)
     * - gradientTexture (never changes — only depends on color constants)
     * - hintFont / hintLayout (only rebuilt if density changes, which is rare)
     */
    private void getActivePositionAndScale(float[] outDxDyScale) {
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        float dx = 0;
        float dy = 0;
        float scale = 1.0f;

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!activityMode || applyPositionAndScale) {
            String scaleKey = pinnedGroupName != null ? "pref_sphere_scale_" + pinnedGroupName : "pref_sphere_scale";
            String posKey = pinnedGroupName != null ? "pref_sphere_position_" + pinnedGroupName : "pref_sphere_position";
            String xKey = pinnedGroupName != null ? "pref_sphere_x_" + pinnedGroupName : "pref_sphere_x";
            String yKey = pinnedGroupName != null ? "pref_sphere_y_" + pinnedGroupName : "pref_sphere_y";

            if (pinnedGroupName != null) {
                scale = prefs.getFloat(scaleKey, 1.0f);
                String posType = prefs.getString(posKey, "center");

                if ("custom".equals(posType)) {
                    float defaultX = (screenW - (screenW * scale)) / 2f;
                    float defaultY = (screenH - (screenW * scale)) / 2f;
                    float sphereX = prefs.getFloat(xKey, defaultX);
                    float sphereY = prefs.getFloat(yKey, defaultY);
                    float centerX = sphereX + (screenW * scale) / 2f;
                    float centerY = sphereY + (screenW * scale) / 2f;
                    float offsetX = centerX - screenW / 2f;
                    float offsetY = centerY - screenH / 2f;
                    dx = offsetX * (16f / screenW);
                    dy = -offsetY * (16f / screenW);
                } else if ("top".equals(posType)) {
                    float centerX = screenW / 2f;
                    float centerY = screenH * 0.25f;
                    float offsetX = centerX - screenW / 2f;
                    float offsetY = centerY - screenH / 2f;
                    dx = offsetX * (16f / screenW);
                    dy = -offsetY * (16f / screenW);
                } else if ("bottom".equals(posType)) {
                    float centerX = screenW / 2f;
                    float centerY = screenH * 0.75f;
                    float offsetX = centerX - screenW / 2f;
                    float offsetY = centerY - screenH / 2f;
                    dx = offsetX * (16f / screenW);
                    dy = -offsetY * (16f / screenW);
                }
            } else {
                scale = Math.max(0.1f, prefs.getFloat(scaleKey, 1.0f));
                String posType = prefs.getString(posKey, "center");

                if ("custom".equals(posType)) {
                    float sphereX = prefs.getFloat(xKey, 0f);
                    float sphereY = prefs.getFloat(yKey, 0f);
                    float centerX = sphereX + (screenW * scale) / 2f;
                    float centerY = sphereY + (screenW * scale) / 2f;
                    float offsetX = centerX - screenW / 2f;
                    float offsetY = centerY - screenH / 2f;
                    dx = offsetX * (16f / screenW);
                    dy = -offsetY * (16f / screenW);
                } else if ("top".equals(posType)) {
                    float centerX = screenW / 2f;
                    float centerY = screenH * 0.25f;
                    float offsetX = centerX - screenW / 2f;
                    float offsetY = centerY - screenH / 2f;
                    dx = offsetX * (16f / screenW);
                    dy = -offsetY * (16f / screenW);
                } else if ("bottom".equals(posType)) {
                    float centerX = screenW / 2f;
                    float centerY = screenH * 0.75f;
                    float offsetX = centerX - screenW / 2f;
                    float offsetY = centerY - screenH / 2f;
                    dx = offsetX * (16f / screenW);
                    dy = -offsetY * (16f / screenW);
                }
            }
        }

        outDxDyScale[0] = dx;
        outDxDyScale[1] = dy;
        outDxDyScale[2] = scale;
    }

    public void applyConfig() {
        String snapshot = configSnapshot();
        if (snapshot.equals(lastConfigSnapshot)) {
            Log.d(TAG, "applyConfig: snapshot unchanged, skipping rebuild");
            return;
        }
        // NOTE: lastConfigSnapshot is intentionally NOT assigned here.
        // It is assigned at the END of the method after a successful rebuild
        // so that a failed/interrupted rebuild can be retried on the next
        // resume() or preference-change listener fire.

        Log.i(TAG, "applyConfig: rebuilding scene...");

        // ─── Dispose old per-app icon textures ──────────────────────────
        if (appNodes != null) {
            for (AppFetcher.AppNode node : appNodes) {
                if (node.iconTexture != null) node.iconTexture.dispose();
            }
        }

        // ─── Dispose old group models ────────────────────────────────────
        if (groupModels != null) {
            for (Model model : groupModels) model.dispose();
            groupModels.clear();
        }
        if (groupBackdrops != null) {
            groupBackdrops.clear();
        }

        // ─── Dispose old background texture ─────────────────────────────
        if (backgroundTexture != null) {
            backgroundTexture.dispose();
            backgroundTexture = null;
        }

        // ─── Read fresh configuration ────────────────────────────────────
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        readConfig(prefs);

        // ─── Anchor dead-reckoning page counter to current position ─────────
        // On offset-silent launchers (e.g. Samsung One UI, Galaxy S25 Ultra) the
        // absolute page number is unknowable at (re)start.  We anchor inferredPage
        // to activePage so the sphere is immediately visible wherever the user is
        // when the wallpaper starts or when a setting changes (including the Sphere
        // page preference itself).  Swipe counting then proceeds RELATIVELY from
        // here: N pages left of the start page hides the sphere, N pages right
        // hides it too — the configured page is always the current page at start.
        //
        // On offset-reporting launchers (Pixel Launcher, etc.) offsetEverSeen will
        // become true quickly and the inferred counter is unused; this assignment
        // is harmless in that case (it just initialises an idle variable).
        inferredPage = activePage;
        Log.d(TAG, "applyConfig: anchored inferredPage=" + inferredPage
                + " (activePage=" + activePage + ", offsetEverSeen=" + offsetEverSeen + ")");

        // ─── Update camera position for new radius ───────────────────────
        float vpW = camera.viewportWidth  > 0 ? camera.viewportWidth  : Gdx.graphics.getWidth();
        float vpH = camera.viewportHeight > 0 ? camera.viewportHeight : Gdx.graphics.getHeight();
        updateCameraForCurrentMode(vpW, vpH);
        updateTiltSensorRegistration();

        // ─── Reset animation state on rebuild ────────────────────────────
        // applyConfig disposes all decals so any in-flight launch animation
        // would reference stale node indices. Clear all animation state here
        // so neither launch nor return animations can wedge after a rebuild.
        launchingNodeIdx = -1;
        launchAnim = 0f;
        pendingLaunchPkg = null;
        returnAnim = 1f;          // force fully visible immediately after rebuild
        returnScaleFactor = 1f;
        returnAlphaFactor = 1f;
        returnAnimPending = false;

        // ─── Reset gesture-revert state on rebuild ────────────────────────
        // A rebuild disposes all decals; any in-flight revert animation can be
        // safely cancelled — the sphere is effectively re-created from scratch.
        revertActive = false;
        revertTimer = 0f;
        gestureSnapshotValid = false;
        lastGestureEndNanos = Long.MIN_VALUE / 2;

        if (!isSphereFeatureEnabled()) {
            if (decals != null) {
                decals.clear();
            }
            appNodes = new java.util.ArrayList<>();
            effectiveRadius = sphereRadius;
            lastOverlayInteractive = false;
            lastOverlaySize = 0;
            if (LauncherStateService.LauncherState.serviceConnected) {
                LauncherStateService.updateOverlayState(false, 0);
            }
            if (!activityMode && context instanceof MyWallpaperService) {
                ((MyWallpaperService) context).updateOverlay(false, 0, 0, 0);
            }
        } else {
            boolean isFallback = false;
            if (tempPackages != null && !tempPackages.isEmpty()) {
                appNodes = AppFetcher.fetchAppsByPackages(context, tempPackages);
            } else {
                appNodes = AppFetcher.fetchSelectedApps(context, pinnedGroupName);
            }

            if (appNodes.isEmpty()) {
                java.util.List<android.content.pm.ResolveInfo> launchable = AppFetcher.getAllLaunchableApps(context);
                java.util.List<String> pkgs = new java.util.ArrayList<>();
                for (android.content.pm.ResolveInfo ri : launchable) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        pkgs.add(ri.activityInfo.packageName);
                    }
                }
                appNodes = AppFetcher.fetchAppsByPackages(context, pkgs);
                isFallback = true;
            }

            distributeNodesOnSphere();
            createDecals();
            // if (pinnedGroupName == null) {
            //     buildGroupBackdrops();
            // }
        }

        // ─── Reload background: custom photo > system wallpaper mirror > gradient ──
        //
        // Priority chain:
        //   1. Custom photo (BackgroundStore.exists → loadBackgroundTexture)
        //   2. System wallpaper mirror (loadSystemWallpaperTexture) — requires
        //      MANAGE_EXTERNAL_STORAGE on API 30+; no-ops silently if absent.
        //   3. Procedural gradient (gradientTexture) — always available.
        //
        // showBackground pref controls whether ANY background photo is drawn.
        // When false, backgroundTexture stays null and only the gradient is used.
        if (showBackground) {
            if (BackgroundStore.exists(context)) {
                // User has uploaded a custom photo — use it exclusively.
                backgroundTexture = AppFetcher.loadBackgroundTexture(context);
            } else {
                // No custom photo — mirror the current system (static) wallpaper
                // so the live wallpaper appears transparent to the user.
                backgroundTexture = AppFetcher.loadSystemWallpaperTexture(context);
                // backgroundTexture may be null here (e.g. permission not granted);
                // renderBackground() falls through to the gradient automatically.
            }
        }

        // Snapshot recorded AFTER successful rebuild so a failed rebuild can
        // be retried on the next resume() or preference-change listener fire.
        lastConfigSnapshot = snapshot;

        Log.i(TAG, "applyConfig: done — " + appNodes.size() + " apps, effectiveRadius=" + effectiveRadius);
    }

    public void updateCameraPositionAndScale(float customX, float customY, float newScale) {
        com.badlogic.gdx.Gdx.app.postRunnable(() -> {
            if (camera == null) return;
            sphereScale = newScale;
            
            int screenW = context.getResources().getDisplayMetrics().widthPixels;
            int screenH = context.getResources().getDisplayMetrics().heightPixels;
            
            float centerX = customX + (screenW * sphereScale) / 2f;
            float centerY = customY + (screenW * sphereScale) / 2f;
            float offsetX = centerX - screenW / 2f;
            float offsetY = centerY - screenH / 2f;
            
            float dx = offsetX * (16f / screenW);
            float dy = -offsetY * (16f / screenW);
            
            float camDist = computeCameraDistance(screenW, screenH) / sphereScale;
            camera.position.set(-dx, -dy, camDist);
            camera.lookAt(-dx, -dy, 0f);
            camera.update();
        });
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Gradient Texture Builder
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Builds a 1×256 RGBA8888 gradient texture that transitions from a very dark
     * navy (#05050F) at the top to a slightly lighter navy (#1A1A33) at the bottom.
     *
     * The texture is only 1 pixel wide; SpriteBatch stretches it to fill the screen.
     * Using a 256-pixel height gives smooth gradient steps. Linear filtering on the
     * texture ensures no banding when it is upscaled.
     *
     * @return New Texture (caller must dispose when done)
     */
    private Texture buildGradientTexture() {
        // Top color: #05050F  →  r=0.0196, g=0.0196, b=0.0588
        // Bottom color: #1A1A33  →  r=0.1020, g=0.1020, b=0.2000
        final float topR = 0x05 / 255f, topG = 0x05 / 255f, topB = 0x0F / 255f;
        final float botR = 0x1A / 255f, botG = 0x1A / 255f, botB = 0x33 / 255f;

        Pixmap pixmap = new Pixmap(1, 256, Pixmap.Format.RGBA8888);

        for (int y = 0; y < 256; y++) {
            // t=0 at top (y=0), t=1 at bottom (y=255)
            float t = y / 255f;
            int r = (int) (MathUtils.lerp(topR, botR, t) * 255f);
            int g = (int) (MathUtils.lerp(topG, botG, t) * 255f);
            int b = (int) (MathUtils.lerp(topB, botB, t) * 255f);
            // Pixmap.drawPixel expects RGBA packed int: 0xRRGGBBAA
            pixmap.drawPixel(0, y, (r << 24) | (g << 16) | (b << 8) | 0xFF);
        }

        Texture texture = new Texture(pixmap);
        texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        pixmap.dispose();
        return texture;
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Uniform Fibonacci Sphere Distribution with Contiguous Group Assignment
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Distributes all N app nodes uniformly on the sphere using a single plain
     * Fibonacci sphere lattice, then assigns positions to nodes so that group
     * members occupy a contiguous patch of the lattice.
     *
     * ─── Why Plain Fibonacci (not slot+sunflower)? ────────────────────────
     *
     * The old slot+sunflower layout squeezed group members into spherical caps
     * whose radius was bounded by the slot-separation angle — causing members
     * to collide with neighboring slots' icons when groups were large. More
     * fundamentally, the sunflower sub-layout used different inter-icon spacing
     * inside a group than the global Fibonacci spacing, so apps had unequal
     * distances to their neighbors depending on whether they were grouped.
     *
     * The new approach: ALL N icons live on the SAME Fibonacci lattice, so
     * every icon has the same minimum angular separation to its nearest neighbor,
     * grouped or not.
     *
     * ─── Contiguous Group Assignment ─────────────────────────────────────
     *
     * We permute which lattice point each app gets (never moving the points):
     *
     *   1. Compute N Fibonacci unit directions as candidate positions.
     *   2. Sort groups in descending member-count order so large groups get
     *      first pick of the best-separated seed points.
     *   3. For each group: pick a seed = the unassigned lattice point with the
     *      maximum min-angular-distance to ALL already-assigned points (i.e.,
     *      the point that is farthest from everything assigned so far). For
     *      the very first group (nothing assigned yet) any point works — use
     *      index 0. Then greedily assign the (M−1) nearest unassigned points
     *      to the seed direction (by dot-product to seed). This yields a
     *      spatially contiguous patch of pristine lattice points.
     *   4. Ungrouped apps fill remaining lattice points in original index order.
     *   5. nodePositions[i] holds the position for appNodes.get(i)
     *      — the appNodes list order is never changed.
     *
     * O(N²·G) brute-force complexity is fine for N ≤ a few hundred.
     *
     * ─── Adaptive Radius ─────────────────────────────────────────────────
     *
     *   effectiveRadius = clamp(0.52 × iconSize × √N, 1.6×iconSize, sphereRadius)
     *
     * 0.52 gives more breathing room than the old 0.48 so icons are comfortably
     * spaced. The group-spread floor term is gone — no caps or sub-layouts any more.
     * computeCameraDistance() still uses sphereRadius (the slider) as its
     * reference, so the camera envelope is fixed.
     *
     * @param delta Frame time in seconds (1/120 at 120 FPS)
     */
    private void distributeNodesOnSphere() {
        int N = appNodes.size();
        nodePositions = new Vector3[N];

        if (N == 0) return;

        // ─── Compute effectiveRadius ──────────────────────────────────────
        // The user explicitly requested that the sphere radius should always match
        // the user's setting, regardless of icon size or count.
        effectiveRadius = sphereRadius;

        // ─── Packing-density icon size: slider live in both cap regimes ─────
        //
        // Lattice spacing between neighboring Fibonacci nodes at this radius/count.
        //   spacing = 3.545 × effectiveRadius / √N
        // (Derivation: the Fibonacci sphere surface area per node is 4πR²/N; the
        //  inter-node distance on a sphere is ~√(4πR²/N) ≈ 3.545·R/√N.)
        float spacing = 3.545f * effectiveRadius / (float) Math.sqrt(Math.max(1, N));

        // The Icon Size slider controls PACKING DENSITY across both cap regimes.
        // Map iconSize ∈ [ICON_SIZE_MIN .. ICON_SIZE_MAX] to a pack fraction ∈ [0.55 .. 0.95].
        // effectiveIconSize = min(iconSize, packFraction × spacing).
        //
        // Uncapped regime (effectiveRadius = 0.52·iconSize·√N):
        //   spacing = 3.545·0.52·iconSize = 1.843·iconSize
        //   At slider min (fraction=0.55): bound = 0.55·1.843·iconSize = 1.013·iconSize ≥ iconSize ✓
        //   At slider max (fraction=0.95): bound = 0.95·1.843·iconSize = 1.751·iconSize ≥ iconSize ✓
        //   → min() always returns iconSize (user's exact chosen size) — slider is live and identity holds.
        //
        // Capped regime (S25 Ultra, ~60 apps, effectiveRadius capped at ~5.65):
        //   spacing = 3.545·5.65/√60 ≈ 2.585  (fixed — radius cannot grow)
        //   Old fixed bound: 5.65/(0.52·√60) ≈ 1.40  (constant! slider dead)
        //   New at slider min (fraction=0.55): bound = 0.55·2.585 ≈ 1.42  (small, airy)
        //   New at slider max (fraction=0.95): bound = 0.95·2.585 ≈ 2.46  (large, dense)
        //   → slider controls visible icon size across the full range.  Fixes #5.
        //
        // 0.95 spacing guarantees icons span at most 95% of the gap to their neighbor,
        // so they never overlap regardless of cap regime or app count.
        float packFraction = MathUtils.lerp(0.55f, 0.95f,
                (iconSize - ICON_SIZE_MIN) / (ICON_SIZE_MAX - ICON_SIZE_MIN));
        effectiveIconSize = Math.min(iconSize, packFraction * spacing);

        Log.d(TAG, "distributeNodesOnSphere: N=" + N + " effectiveRadius=" + effectiveRadius
                + " effectiveIconSize=" + effectiveIconSize);

        if (N == 1) {
            // Edge case: single app → place at sphere front facing the camera.
            nodePositions[0] = new Vector3(0f, 0f, effectiveRadius);
            return;
        }

        // ─── Build the N Fibonacci unit directions ─────────────────────────
        // The golden angle (≈137.5°) ensures successive points are rotated by
        // the most irrational angle possible, preventing alignment patterns.
        float phi = (float) (Math.PI * (3f - Math.sqrt(5f)));
        Vector3[] fibDirs = new Vector3[N];
        for (int i = 0; i < N; i++) {
            float y = (N == 1) ? 0f : (1f - (i / (float) (N - 1)) * 2f);
            float radiusAtY = (float) Math.sqrt(Math.max(0f, 1f - y * y));
            float theta = phi * i;
            fibDirs[i] = new Vector3(
                    (float) Math.cos(theta) * radiusAtY,
                    y,
                    (float) Math.sin(theta) * radiusAtY
            );
        }

        // ─── Collect group memberships (descending by size for seed priority) ─
        // groupEntries: list of (groupId, [nodeIndices]) sorted largest first.
        LinkedHashMap<String, List<Integer>> groupMap = new LinkedHashMap<>();
        for (int i = 0; i < N; i++) {
            AppFetcher.AppNode node = appNodes.get(i);
            if (node.groupId != null) {
                groupMap.computeIfAbsent(node.groupId, k -> new ArrayList<>()).add(i);
            }
        }
        // Filter to groups with M >= 2 (singletons behave like ungrouped apps).
        List<Map.Entry<String, List<Integer>>> groupEntries = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> e : groupMap.entrySet()) {
            if (e.getValue().size() >= 2) groupEntries.add(e);
        }
        // Descending size so large groups get first pick of best-separated seeds.
        groupEntries.sort((a, b) -> b.getValue().size() - a.getValue().size());

        // ─── Permutation: assign a lattice index to each node index ──────────
        // positionFor[nodeIndex] = fibDirs index to use.
        int[] positionFor = new int[N];
        Arrays.fill(positionFor, -1);  // -1 = unassigned

        // Parallel: is lattice point i already claimed?
        boolean[] latticeClaimed = new boolean[N];

        // ─── Assign groups contiguously ───────────────────────────────────
        int totalAssigned = 0;
        for (Map.Entry<String, List<Integer>> entry : groupEntries) {
            List<Integer> members = entry.getValue();
            int M = members.size();

            // ── Choose seed: unassigned lattice point farthest from assigned ──
            // "Farthest" = maximizes min-dot-product distance to all assigned pts.
            // For the very first group (totalAssigned==0) no assigned pts exist;
            // use lattice index 0 as the seed (any choice is valid).
            int seedLattice;
            if (totalAssigned == 0) {
                seedLattice = 0;
            } else {
                // For each unassigned lattice point, compute its minimum dot
                // product to ALL already-assigned lattice directions. Choose the
                // unassigned point with the SMALLEST such dot product (maximum
                // angular separation from existing assignments = best isolation).
                seedLattice = -1;
                float bestMinDot = Float.MAX_VALUE; // smallest dot = most distant
                for (int li = 0; li < N; li++) {
                    if (latticeClaimed[li]) continue;
                    float minDot = Float.MAX_VALUE;
                    for (int lj = 0; lj < N; lj++) {
                        if (!latticeClaimed[lj]) continue;
                        float d = fibDirs[li].dot(fibDirs[lj]);
                        if (d < minDot) minDot = d;
                    }
                    // We want the unassigned point with the smallest minDot
                    // (smallest dot = largest angular distance from assigned set).
                    if (minDot < bestMinDot) {
                        bestMinDot = minDot;
                        seedLattice = li;
                    }
                }
                if (seedLattice < 0) seedLattice = 0; // fallback (shouldn't happen)
            }

            // ── Assign M nearest unassigned lattice points to the seed ────────
            // Sort all unassigned points by dot product to seed (largest = nearest).
            Vector3 seedDir = fibDirs[seedLattice];
            // Build a sorted list of (dot, latticeIndex) for all unassigned points.
            List<int[]> candidates = new ArrayList<>(N - totalAssigned);
            for (int li = 0; li < N; li++) {
                if (!latticeClaimed[li]) {
                    // Store as int[2]: [latticeIndex, Float.floatToIntBits(dot)]
                    // Use negative dot for ascending sort (largest dot first).
                    candidates.add(new int[]{li, Float.floatToIntBits(fibDirs[li].dot(seedDir))});
                }
            }
            // Sort descending by dot (nearest to seed first).
            candidates.sort((a, b) -> {
                float da = Float.intBitsToFloat(a[1]);
                float db = Float.intBitsToFloat(b[1]);
                return Float.compare(db, da);
            });

            // Assign first M candidates to this group's members.
            for (int k = 0; k < M && k < candidates.size(); k++) {
                int li = candidates.get(k)[0];
                int nodeIdx = members.get(k);
                positionFor[nodeIdx] = li;
                latticeClaimed[li] = true;
                totalAssigned++;
            }
        }

        // ─── Assign ungrouped apps to remaining lattice points ───────────────
        // Walk lattice indices in order; assign to ungrouped nodes in node order.
        int nextLattice = 0;
        for (int i = 0; i < N; i++) {
            if (positionFor[i] >= 0) continue; // already assigned by a group
            // Advance to next unclaimed lattice point.
            while (nextLattice < N && latticeClaimed[nextLattice]) nextLattice++;
            if (nextLattice < N) {
                positionFor[i] = nextLattice;
                latticeClaimed[nextLattice] = true;
                nextLattice++;
            }
        }

        // ─── Build nodePositions from the assignment ──────────────────────────
        for (int i = 0; i < N; i++) {
            int li = positionFor[i];
            if (li < 0) li = 0; // safety fallback
            nodePositions[i] = new Vector3(fibDirs[li]).scl(effectiveRadius);
        }

        Log.d(TAG, "Distributed " + N + " nodes uniformly (Fibonacci+contiguous group assignment),"
                + " groups=" + groupEntries.size());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Decal Creation — One billboard per app icon
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Creates a libGDX Decal for each app node. Decals are textured 2D
     * quads positioned in 3D space that can be billboarded to always
     * face the camera.
     *
     * Each Decal is created with hasTransparency=true to support app
     * icons with alpha channels (rounded corners, etc.). The DecalBatch
     * with CameraGroupStrategy handles depth-sorted rendering.
     */
    private void createDecals() {
        decals = new Array<>();
        // Parallel index map: icons can fail to rasterize (iconRegion == null), so we
        // skip those nodes via `continue`. Without this map every later decal would be
        // paired with the wrong node position in renderDecals().
        decalNodeIndex = new IntArray();

        for (int i = 0; i < appNodes.size(); i++) {
            AppFetcher.AppNode node = appNodes.get(i);

            if (node.iconRegion == null) continue;

            // Create a 2D decal from the app icon texture.
            // Uses effectiveIconSize (not raw iconSize) so decal quads match the
            // spacing-preserving size when the screen-width cap is active.
            // hasTransparency=true enables alpha blending for round icons.
            Decal decal = Decal.newDecal(effectiveIconSize, effectiveIconSize, node.iconRegion, true);

            // Position at the uniform-Fibonacci point on the sphere
            decal.setPosition(nodePositions[i].x, nodePositions[i].y, nodePositions[i].z);

            decals.add(decal);
            decalNodeIndex.add(i); // record which node this decal belongs to
        }

        Log.d(TAG, "Created " + decals.size + " decals");
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Group Convex-Hull Polygon Mesh Generation
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Builds translucent colored convex-hull polygon patches behind each app group.
     *
     * ─── Visual Design ───────────────────────────────────────────────────
     *
     * Each group gets a semi-transparent polygon positioned at radius
     * 0.90 × effectiveRadius — slightly inside the icon sphere so patches appear
     * as colored cloth draped under the group's icons. The polygon fully encloses
     * every member icon with a smooth rounded margin via Minkowski-sum padding.
     *
     * IntAttribute.CullFace=GL_NONE disables back-face culling so patches are
     * visible from both sides of the sphere. Opacity is modulated per-frame:
     * vivid (alpha 0.35) when the patch faces the camera (front), faint (alpha 0.12)
     * when on the far side — giving the user a clear depth cue to rotate toward it.
     *
     * ─── Why Gnomonic Projection? ─────────────────────────────────────────
     *
     * The convex hull of the group's icons must be computed in a flat 2D space.
     * Gnomonic projection maps geodesics (great-circle arcs on the sphere) to
     * straight lines in the plane, so the 2D convex hull of the projected
     * points IS the spherical convex hull of the original directions. For the
     * small angular extents of typical groups (≪ hemisphere), gnomonic
     * coordinates are nearly identical to simple tangent-plane projection,
     * and d·c > 0 always holds.
     *
     * ─── Algorithm ───────────────────────────────────────────────────────
     *
     *   1. Centroid direction c = normalized sum of member unit directions.
     *   2. Build tangent basis (t1, t2) at c.
     *   3. Gnomonic project each member d → (u, v): s = 1/(d·c), u=s(d·t1), v=s(d·t2).
     *   4. Minkowski-sum padding: for every member point (u,v) generate K=12 circle
     *      samples of radius pad = 0.8×iconSize/effectiveRadius around it. Run
     *      Andrew's monotone-chain hull over ALL M×K samples. This yields the convex
     *      hull of the union of discs — every member icon sits fully inside the
     *      colored area with a rounded margin. M==2 naturally yields a stadium shape.
     *   5. Subdivide each hull edge so no segment spans > 0.15 gnomonic units.
     *   6. Inverse-project boundary vertices back to sphere at 0.90R.
     *   7. Fan-triangulate from centroid vertex; add mid-ring for sphere-curvature.
     *   8. Material: group color at 32% alpha (base; overridden per-frame for depth cue),
     *      GL_NONE cull face.
     *
     * ─── Geometry in sphere-local space ──────────────────────────────────
     *
     * All positions are in sphere-local coordinates (actual 3D positions), so
     * the per-frame transform is simply sphereRotation + pageVisibility scale
     * (identity base — no per-cap orientation matrix needed).
     */
    private void buildGroupBackdrops() {
        groupBackdrops  = new Array<>();
        groupModels     = new Array<>();
        groupPatchDirs  = new Array<>();

        if (appNodes == null || appNodes.isEmpty()) return;

        // ─── Collect groups (M >= 2 only) ─────────────────────────────────
        LinkedHashMap<String, List<Integer>> groupSlots = new LinkedHashMap<>();
        Map<String, String> groupColorMap = new HashMap<>();

        for (int i = 0; i < appNodes.size(); i++) {
            AppFetcher.AppNode node = appNodes.get(i);
            if (node.groupId != null) {
                groupSlots.computeIfAbsent(node.groupId, k -> new ArrayList<>()).add(i);
                if (node.groupColorHex != null) {
                    groupColorMap.put(node.groupId, node.groupColorHex);
                }
            }
        }

        ModelBuilder modelBuilder = new ModelBuilder();

        for (Map.Entry<String, List<Integer>> entry : groupSlots.entrySet()) {
            String groupId        = entry.getKey();
            List<Integer> indices = entry.getValue();
            int M = indices.size();
            if (M < 2) continue;  // backdrops only for groups with ≥2 members

            String colorHex = groupColorMap.getOrDefault(groupId, "#FFFFFF");
            Color gdxColor  = parseHexColor(colorHex, 0.75f);

            // ── 1. Centroid direction c ────────────────────────────────────
            Vector3 c = new Vector3();
            for (int idx : indices) {
                c.add(nodePositions[idx]);
            }
            c.nor(); // unit direction toward group centroid on sphere

            // ── 2. Tangent basis (t1, t2) at c ────────────────────────────
            // Degenerate-safe: cross with Y unless c ≈ ±Y.
            Vector3 t1 = new Vector3();
            Vector3 t2 = new Vector3();
            if (Math.abs(c.y) < 0.9f) {
                t1.set(Vector3.Y).crs(c).nor();
            } else {
                t1.set(Vector3.X).crs(c).nor();
            }
            t2.set(c).crs(t1).nor();

            // ── 3. Gnomonic projection: member directions → (u, v) ──────────
            // For direction d: scale s = 1/(d·c); u = s*(d·t1); v = s*(d·t2).
            // Guard d·c < 0.1 to avoid near-zero division (should never trigger
            // for compact groups, but be defensive).
            float[] us = new float[M];
            float[] vs = new float[M];
            for (int k = 0; k < M; k++) {
                Vector3 d = new Vector3(nodePositions[indices.get(k)]).nor();
                float dot = d.dot(c);
                if (dot < 0.1f) dot = 0.1f;
                float s = 1f / dot;
                us[k] = s * d.dot(t1);
                vs[k] = s * d.dot(t2);
            }

            // ── 4. Minkowski-sum hull: convex hull of union of discs ──────
            // For each of the M member points, generate K=12 circle samples of
            // radius pad around it. Run the hull over all M×K samples. This
            // guarantees every member icon sits fully inside the colored area
            // with a smooth rounded margin. M==2 (collinear) naturally produces
            // a stadium shape — no special-case capsule path needed.
            final int K = 12;
            // Pad uses effectiveIconSize so the cloth margin scales with the icon
            // when the screen-width cap is active (preserves visual proportion).
            float pad = (2.5f * effectiveIconSize) / effectiveRadius;
            int totalSamples = M * K;
            float[] allU = new float[totalSamples];
            float[] allV = new float[totalSamples];
            int out = 0;
            for (int k = 0; k < M; k++) {
                for (int j = 0; j < K; j++) {
                    float ang = j * MathUtils.PI2 / K;
                    allU[out]   = us[k] + pad * MathUtils.cos(ang);
                    allV[out++] = vs[k] + pad * MathUtils.sin(ang);
                }
            }
            int[] hullIdx = convexHull2D(allU, allV, totalSamples);

            // Extract hull boundary coordinates.
            float[] hullU = new float[hullIdx.length];
            float[] hullV = new float[hullIdx.length];
            for (int k = 0; k < hullIdx.length; k++) {
                hullU[k] = allU[hullIdx[k]];
                hullV[k] = allV[hullIdx[k]];
            }

            // ── 5. Subdivide hull edges so no segment > 0.15 gnomonic units ─
            List<Float> bdryU = new ArrayList<>();
            List<Float> bdryV = new ArrayList<>();
            int Hlen = hullU.length;
            float maxSegment = 0.15f;
            for (int k = 0; k < Hlen; k++) {
                float au = hullU[k], av = hullV[k];
                float bu = hullU[(k + 1) % Hlen], bv = hullV[(k + 1) % Hlen];
                float segLen = (float) Math.sqrt((bu - au) * (bu - au) + (bv - av) * (bv - av));
                int segs = Math.max(1, (int) Math.ceil(segLen / maxSegment));
                for (int s = 0; s < segs; s++) {
                    float t = s / (float) segs;
                    bdryU.add(au + t * (bu - au));
                    bdryV.add(av + t * (bv - av));
                }
            }
            int B = bdryU.size(); // boundary vertex count after subdivision

            // ── 6. Inverse-project boundary + centroid to sphere ──────────
            // dir = normalize(c + u*t1 + v*t2), placed at 0.90*effectiveRadius.
            float patchR = 0.90f * effectiveRadius;

            // Boundary ring (outer) at patchR.
            Vector3[] outerRing = new Vector3[B];
            for (int k = 0; k < B; k++) {
                float u = bdryU.get(k), v = bdryV.get(k);
                outerRing[k] = new Vector3(
                        c.x + u * t1.x + v * t2.x,
                        c.y + u * t1.y + v * t2.y,
                        c.z + u * t1.z + v * t2.z
                ).nor().scl(patchR);
            }

            // Mid-ring: half the gnomonic radius of each boundary point,
            // to follow sphere curvature instead of sagging flat.
            Vector3[] midRing = new Vector3[B];
            for (int k = 0; k < B; k++) {
                float u = bdryU.get(k) * 0.5f, v = bdryV.get(k) * 0.5f;
                midRing[k] = new Vector3(
                        c.x + u * t1.x + v * t2.x,
                        c.y + u * t1.y + v * t2.y,
                        c.z + u * t1.z + v * t2.z
                ).nor().scl(patchR);
            }

            // Centre vertex at patchR along the centroid direction.
            Vector3 centreVert = new Vector3(c).scl(patchR);

            // ── 7. Build mesh: fan from centre through mid-ring to outer ring ─
            // Usage.Position | Usage.Normal.
            int attributes = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal;

            // Total vertices: 1 (centre) + B (mid) + B (outer) = 2B+1
            // Triangles:
            //   Inner fan (centre → mid):   B triangles
            //   Annular band (mid → outer): B*2 triangles (2 per quad)
            // Total: 3B triangles = 9B indices.

            Material material = new Material(
                    ColorAttribute.createDiffuse(gdxColor),
                    new BlendingAttribute(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.75f),
                    new DepthTestAttribute(GL20.GL_LEQUAL, false),
                    IntAttribute.createCullFace(GL20.GL_NONE)
            );

            modelBuilder.begin();
            MeshPartBuilder pb = modelBuilder.part(
                    "hull_" + groupId,
                    GL20.GL_TRIANGLES,
                    attributes,
                    material
            );

            // Helper: normal = radial (outward from sphere centre).
            // Vertex layout: index 0 = centre; 1..B = mid-ring; B+1..2B = outer ring.
            short vCentre = addVertex(pb, centreVert);

            short[] vMid   = new short[B];
            short[] vOuter = new short[B];
            for (int k = 0; k < B; k++) {
                vMid[k]   = addVertex(pb, midRing[k]);
                vOuter[k] = addVertex(pb, outerRing[k]);
            }

            // Inner fan: centre → mid-ring triangles.
            for (int k = 0; k < B; k++) {
                int next = (k + 1) % B;
                pb.triangle(vCentre, vMid[k], vMid[next]);
            }

            // Annular band: mid-ring quads (2 triangles each).
            for (int k = 0; k < B; k++) {
                int next = (k + 1) % B;
                pb.triangle(vMid[k],   vOuter[k],    vOuter[next]);
                pb.triangle(vMid[k],   vOuter[next], vMid[next]);
            }

            Model model = modelBuilder.end();
            groupModels.add(model);
            groupBackdrops.add(new ModelInstance(model));
            // Store unit centroid direction for per-frame front/back depth-cue opacity.
            // c is already normalised (nor() called above); copy to keep it stable.
            groupPatchDirs.add(new Vector3(c));

            Log.d(TAG, "Group '" + groupId + "': " + M + " apps, hull boundary=" + B
                    + " verts, centroid=" + c);
        }
    }

    /**
     * Adds a single vertex to a MeshPartBuilder at the given 3D position,
     * with a sphere-radial (outward-from-origin) normal and zero UV.
     * Returns the short vertex index for use in triangle() calls.
     */
    private static short addVertex(MeshPartBuilder pb, Vector3 pos) {
        Vector3 nor = new Vector3(pos).nor();
        return pb.vertex(pos, nor, null, null);
    }

    /**
     * Andrew's Monotone Chain — 2D convex hull algorithm.
     *
     * Computes the convex hull of M 2D points given as parallel float arrays
     * (xs, ys). Returns an array of indices into xs/ys in CCW order.
     *
     * Handles degenerate cases (M==1 → [0], M==2 → [0,1], all-collinear →
     * returns the two extremes). The algorithm is O(M log M).
     *
     * @param xs  X-coordinates (length >= M)
     * @param ys  Y-coordinates (length >= M)
     * @param M   Number of active points
     * @return    Array of indices in CCW convex hull order
     */
    private static int[] convexHull2D(float[] xs, float[] ys, int M) {
        if (M == 0) return new int[0];
        if (M == 1) return new int[]{0};
        if (M == 2) return new int[]{0, 1};

        // Build index array sorted by (x asc, y asc).
        Integer[] idx = new Integer[M];
        for (int i = 0; i < M; i++) idx[i] = i;
        Arrays.sort(idx, (a, b) -> {
            int c = Float.compare(xs[a], xs[b]);
            return c != 0 ? c : Float.compare(ys[a], ys[b]);
        });

        int[] hull = new int[2 * M];
        int k = 0;

        // Lower hull.
        for (int i = 0; i < M; i++) {
            while (k >= 2 && cross2D(xs, ys, hull[k-2], hull[k-1], idx[i]) <= 0) k--;
            hull[k++] = idx[i];
        }
        // Upper hull.
        for (int i = M - 2, t = k + 1; i >= 0; i--) {
            while (k >= t && cross2D(xs, ys, hull[k-2], hull[k-1], idx[i]) <= 0) k--;
            hull[k++] = idx[i];
        }

        return Arrays.copyOf(hull, k - 1);
    }

    /** Cross product of vectors (O→A) and (O→B) in 2D (using index arrays). */
    private static float cross2D(float[] xs, float[] ys, int o, int a, int b) {
        return (xs[a] - xs[o]) * (ys[b] - ys[o]) - (ys[a] - ys[o]) * (xs[b] - xs[o]);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Input Setup — GestureDetector for spin, tap, fling
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Configures input handling with a subclassed GestureDetector for:
     * - **Pan** (one-finger): Converts 2D screen drag into 3D sphere rotation
     * - **Fling**: Applies angular momentum for inertial spinning
     * - **Tap**: Raycasts to detect which app was tapped and launches it
     * - **Pinch / two-finger drag**: Priority rotation channel — uses the
     *   midpoint delta of two pointers to rotate the sphere.  The launcher
     *   ignores two-finger drags on the wallpaper, so this gesture is never
     *   contested.  One-finger pan() is suppressed while pinchActive is true
     *   to prevent double-application.
     *
     * ─── Why subclass GestureDetector? ──────────────────────────────────────
     *
     * GestureDetector.touchCancelled() (verified in libGDX 1.13.0 bytecode)
     * calls only cancel() internally, which clears longPressFired but does NOT
     * clear the internal `pinching` flag.  Separately, reset() clears panning
     * and inTapRectangle but also does NOT clear `pinching`.  Two paths that
     * bypass pinchStop() are therefore:
     *   • touchCancelled (fires on notification-shade pull, system gesture, etc.)
     *   • reset()
     * Without interception our pinchActive would stay true forever after any
     * of these paths, permanently killing one-finger pan.  The subclass below
     * intercepts both touchCancelled and touchDown so the outer pinchActive
     * flag is always consistent with the actual touch state.
     */
    private boolean shouldIgnoreInput() {
        if (!isSphereFeatureEnabled()) {
            return true;
        }
        if (activityMode) {
            return false;
        }
        if (isPreviewMode) {
            return false;
        }
        // If an app activity is active, ignore wallpaper touches
        if (MyWallpaperService.isActivityActive) {
            return true;
        }
        // If the sphere is not visible on the current page, ignore touch input
        if (pageVisibility < 0.9f) {
            return true;
        }
        // If wallpaper is zoomed out (app drawer or recents open)
        if (wallpaperZoom > 0.2f) {
            return true;
        }
        // If accessibility service reports drawer is open
        if (isA11yDrawerOpenFresh()) {
            return true;
        }
        return false;
    }

    private void setupInput() {
        // Subclass GestureDetector to intercept touchCancelled and touchDown
        // before the gesture listener sees them.  Signature verified against
        // libGDX 1.13.0 decompiled bytecode:
        //   touchCancelled(int screenX, int screenY, int pointer, int button)
        //   touchDown(int screenX, int screenY, int pointer, int button)
        GestureDetector gestureDetector = new GestureDetector(new GestureDetector.GestureAdapter() {

            /**
             * ─── TAP → App Launch ────────────────────────────────────────
             *
             * Two launch paths exist depending on whether the launcher sends
             * {@code android.wallpaper.tap} commands:
             *
             * <p><b>Command path (AOSP launchers, Pixel Launcher):</b>
             * {@link #launcherSendsCommands} is {@code true}.  This GestureDetector
             * tap() is a no-op on the home screen — launching happens exclusively in
             * {@link #onWallpaperTapCommand}, which is called only for taps on empty
             * workspace (not drawer, icon grid, widgets, or search bar).
             *
             * <p><b>Direct-tap fallback (Samsung One UI, preview mode):</b>
             * {@link #launcherSendsCommands} is {@code false} (no command ever
             * received this session) OR {@link #isPreviewMode} is {@code true}.
             * The raycast+launch runs directly from GestureDetector.  The
             * {@link #wallpaperZoom} guard suppresses launching when the zoom
             * exceeds 0.4 — One UI zooms the wallpaper when the user opens the
             * app drawer or recents, so this acts as a drawer signal.
             *
             * <p>The 500 ms debounce in {@link #raycastAndLaunch} prevents
             * double-fires on AOSP launchers during the first-ever tap, when a
             * command and a direct tap could theoretically both fire before
             * {@link #launcherSendsCommands} is set.
             */
            @Override
            public boolean tap(float x, float y, int count, int button) {
                if (shouldIgnoreInput()) return false;
                // ─── Activity mode: exclusive input — launch directly ─────
                // Inside our own activity the sphere owns all input. No launcher
                // gesture conflict, no command gating, no zoom/drawer guards.
                if (activityMode) {
                    if (raycastAndLaunch(x, y)) {
                        return true;
                    }
                    
                    int screenW = Gdx.graphics.getWidth();
                    int screenH = Gdx.graphics.getHeight();
                    
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
                    String scaleKey = pinnedGroupName != null ? "pref_sphere_scale_" + pinnedGroupName : "pref_sphere_scale";
                    String posKey = pinnedGroupName != null ? "pref_sphere_position_" + pinnedGroupName : "pref_sphere_position";
                    String xKey = pinnedGroupName != null ? "pref_sphere_x_" + pinnedGroupName : "pref_sphere_x";
                    String yKey = pinnedGroupName != null ? "pref_sphere_y_" + pinnedGroupName : "pref_sphere_y";

                    float scale = prefs.getFloat(scaleKey, 1.0f);
                    String posType = prefs.getString(posKey, "center");
                    
                    float sphereX = (screenW - (screenW * scale)) / 2f;
                    float sphereY = (screenH - (screenW * scale)) / 2f;
                    
                    if ("top".equals(posType)) {
                        sphereY = 100;
                    } else if ("bottom".equals(posType)) {
                        sphereY = screenH - (screenW * scale) - 100;
                    } else if ("custom".equals(posType)) {
                        sphereX = prefs.getFloat(xKey, sphereX);
                        sphereY = prefs.getFloat(yKey, sphereY);
                    }
                    
                    float centerX = sphereX + (screenW * scale) / 2f;
                    float centerY = sphereY + (screenW * scale) / 2f;
                    
                    int radiusPref = prefs.getInt("pref_sphere_radius", 50);
                    int iconPref = prefs.getInt("pref_icon_size", 50);
                    if (pinnedGroupName != null) {
                        iconPref = prefs.getInt("pref_icon_size_" + pinnedGroupName, iconPref);
                    }
                    float worldRadius = 3.0f + 5.0f * (radiusPref / 100f);
                    float worldIconSize = 0.6f + 1.4f * (iconPref / 100f);
                    float effRadius = worldRadius + worldIconSize * 0.75f;
                    float visualRadius = (effRadius * (screenW / 16f)) * scale;

                    float dist = com.badlogic.gdx.math.Vector2.dst(x, y, centerX, centerY);
                    if (!inverseSphere && dist > visualRadius) {
                        fanOutAndFinish();
                    }
                    return true;
                }

                // ─── Command path: launcher handles launch gating ──────────
                // If the launcher sends commands, only onWallpaperTapCommand
                // should launch apps (drawer-safe gating). Stay silent here.
                if (!isPreviewMode && launcherSendsCommands) return false;

                // ─── Direct-tap fallback (Samsung One UI or preview) ──────
                // Drawer guard #1 (accessibility service): On One UI, taps on
                // the blurred sphere behind the open app drawer still reach the
                // wallpaper because One UI never sends android.wallpaper.tap
                // commands — the zoom-based guard below is the only native
                // signal, but the service gives a more reliable drawer flag.
                // Suppress launching when the drawer is freshly detected open.
                if (!isPreviewMode && isA11yDrawerOpenFresh()) return false;
                if (!isPreviewMode && wallpaperZoom > 0.05f) return false;
                if (!isOverlayInteractive()) return false;

                return raycastAndLaunch(x, y);
            }

            /**
             * ─── PAN → Sphere Rotation ───────────────────────────────────
             *
             * Converts 2D screen drag deltas into 3D rotation around the
             * appropriate axes. Dragging horizontally rotates around Y axis,
             * dragging vertically rotates around X axis.
             *
             * ─── Why mulLeft (pre-multiply)? ─────────────────────────────
             *
             * Post-multiplying (sphereRotation.mul(tmpQuat)) applies the new
             * rotation around the sphere's LOCAL axes. After the sphere has
             * accumulated some orientation, those local axes no longer align
             * with the screen axes, so horizontal drags start spinning the
             * sphere diagonally — a disorienting skew/inversion effect.
             *
             * Pre-multiplying (sphereRotation.mulLeft(tmpQuat)) applies the
             * rotation in WORLD space instead. The Y axis is always the
             * screen-vertical world axis, so horizontal drags always produce
             * a horizontal spin regardless of the accumulated orientation.
             */
            @Override
            public boolean pan(float x, float y, float deltaX, float deltaY) {
                if (shouldIgnoreInput()) return false;
                if (touchStartedOutsideSphere) return false;

                // ─── Two-finger drag has priority — suppress one-finger pan ─
                // GestureDetector may still fire pan() for the first pointer
                // while a two-finger drag is active.  We must ignore it here
                // so the two code paths never double-apply rotation in the
                // same frame (the pinch() callback handles all rotation while
                // two fingers are down).
                if (pinchActive) return false;

                // ─── Edge exclusion: system-born gestures never touch the sphere ─
                // Shade pull (top edge) and gesture-nav/drawer (bottom edge) reach
                // the wallpaper as ordinary touches with no claim signal. The flag
                // is set once per gesture in touchDown from the start position.
                if (edgeClaimedGesture) return false;

                userInteracting = true;
                // Reset idle spin completely — ramp restarts from zero on next release.
                idleTimer = 0f;
                idleBlend = 0f;

                // ─── Page-inference: detect gesture start and accumulate drag ─
                // Detect new gesture start: first pan() call after idle/touchdown.
                if (!panInProgress) {
                    panInProgress = true;
                    gestureCounted = false;
                    totalDx = 0f;
                    totalDy = 0f;
                }
                totalDx += deltaX;
                totalDy += deltaY;

                // ─── Launcher-claim guard: suppress rotation while zoomed ─────
                // wallpaperZoom > ZOOM_CLAIM_THRESHOLD means the launcher has claimed
                // this gesture (drawer opening).  The sphere yields — let the drawer
                // slide in cleanly without also spinning the sphere.  Page-inference
                // accumulation continues above so the dead-reckoning counter is not
                // disrupted; only the actual sphere rotation is suppressed here.
                // (Page inference already filters zoom >= 0.2f in commitPageSwipe,
                // so the thresholds are compatible and non-conflicting.)
                if (wallpaperZoom > ZOOM_CLAIM_THRESHOLD) {
                    // Launcher owns this gesture — sphere does not rotate.
                    // Also zero fling momentum so a release cannot spin the sphere.
                    angularVelocity.setZero();
                    return true;
                }

                // ─── While revert is active: ignore pan rotation ─────────────
                // The revert animation is un-spinning the sphere back to its
                // pre-gesture orientation.  Applying new pan rotation would fight
                // the slerp.  Return true (consume event) but do not rotate.
                if (revertActive) {
                    angularVelocity.setZero();
                    return true;
                }

                // Convert screen-space drag to rotation angles
                // deltaX → rotate around Y axis (horizontal drag = horizontal spin)
                // deltaY → rotate around X axis (vertical drag = vertical spin)
                float dragSign = SphereMath.getDragRotationSign(inverseSphere);
                float angleY = deltaX * ROTATION_SENSITIVITY * dragSign;
                float angleX = deltaY * ROTATION_SENSITIVITY * dragSign;

                // Pre-multiply: apply rotation in WORLD space so horizontal drags
                // always spin around the screen-vertical Y axis.
                tmpQuat.setFromAxis(Vector3.Y, (float) Math.toDegrees(angleY));
                sphereRotation.mulLeft(tmpQuat);

                tmpQuat.setFromAxis(Vector3.X, (float) Math.toDegrees(angleX));
                sphereRotation.mulLeft(tmpQuat);

                // Kill any existing fling momentum while dragging
                angularVelocity.setZero();

                return true;
            }

            /**
             * ─── FLING → Momentum Spin ───────────────────────────────────
             *
             * When the user releases a swipe, apply the fling velocity as
             * angular momentum. The friction system in render() will
             * smoothly decelerate the spin. Fling angular velocity is scaled
             * by rotationSpeedFactor so the user's speed preference applies.
             * Idle spin will ramp back in (idleBlend → 1) after IDLE_DELAY
             * once the fling decays.
             */
            @Override
            public boolean fling(float velocityX, float velocityY, int button) {
                if (shouldIgnoreInput()) return false;
                if (touchStartedOutsideSphere) {
                    touchStartedOutsideSphere = false;
                    return false;
                }
                userInteracting = false;

                // ─── Edge exclusion: no momentum from system-born gestures ───
                if (edgeClaimedGesture) {
                    edgeClaimedGesture = false;
                    panInProgress = false;
                    gestureCounted = true; // never page-count a system gesture
                    return false;
                }

                // Record gesture-end time for the launcher-claim revert window.
                // wallpaperZoom can rise tens of ms AFTER the finger lifts, so we
                // allow the revert to be triggered up to CLAIM_WINDOW_NS after here.
                lastGestureEndNanos = System.nanoTime();

                // Page inference: try to commit a page swipe on gesture end.
                // Pass velocityX/Y so commitPageSwipe() can use the fling-velocity
                // path (path B) to match One UI's fling-commit semantics for fast
                // short swipes that travel less than 30 % of the screen width.
                // gestureCounted guard prevents double-counting if panStop also fired.
                if (!gestureCounted) {
                    commitPageSwipe(velocityX, velocityY);
                    gestureCounted = true;
                }
                // Reset gesture tracking for next gesture.
                panInProgress = false;

                // If a revert is already active, suppress the fling momentum —
                // letting fling momentum fight the revert slerp would look chaotic.
                if (revertActive) {
                    angularVelocity.setZero();
                    return true;
                }

                // Map screen-space fling velocity to angular velocity, scaled
                // by the user's rotation speed preference.
                float dragSign = SphereMath.getDragRotationSign(inverseSphere);
                angularVelocity.set(
                        velocityY * FLING_SENSITIVITY * rotationSpeedFactor * dragSign,   // X axis
                        velocityX * FLING_SENSITIVITY * rotationSpeedFactor * dragSign,   // Y axis
                        0f                                                                // No Z
                );

                // Clamp maximum angular velocity to prevent seizure-inducing spins
                float maxVelocity = 8f; // radians/sec
                if (angularVelocity.len() > maxVelocity) {
                    angularVelocity.nor().scl(maxVelocity);
                }

                return true;
            }

            @Override
            public boolean panStop(float x, float y, int pointer, int button) {
                if (shouldIgnoreInput()) return false;
                if (touchStartedOutsideSphere) {
                    touchStartedOutsideSphere = false;
                    return false;
                }
                userInteracting = false;

                // ─── Edge exclusion: system-born gesture ends without effects ─
                if (edgeClaimedGesture) {
                    edgeClaimedGesture = false;
                    panInProgress = false;
                    gestureCounted = true; // never page-count a system gesture
                    return false;
                }

                // Record gesture-end time for the launcher-claim revert window.
                lastGestureEndNanos = System.nanoTime();

                // Page inference: try to commit a page swipe on gesture end.
                // No fling velocity available here (slow-drag stop), so pass 0,0.
                // gestureCounted guard prevents double-counting if fling follows.
                if (!gestureCounted) {
                    commitPageSwipe(0f, 0f);
                    gestureCounted = true;
                }
                // Reset gesture tracking for next gesture.
                panInProgress = false;
                return true;
            }

            /**
             * ─── PINCH (two-finger drag) → Sphere Rotation ───────────────
             *
             * WHY: The launcher fights one-finger drags on the home screen
             * (swipe-up = app drawer, swipe-left = Discover).  Two-finger
             * drags are ignored by the launcher on its wallpaper surface, so
             * this is the wallpaper's "priority channel" — a dedicated gesture
             * that gives the sphere exclusive control without launcher conflict.
             *
             * libGDX's GestureDetector calls pinch() continuously while two
             * pointers are down and at least one is moving.  We track the
             * midpoint of the two pointers and rotate the sphere by the
             * midpoint delta each call — exactly the same world-space
             * pre-multiplication used by pan() for frame-rate independence.
             *
             * On the FIRST call of a gesture (pinchActive == false) we just
             * record the midpoint and arm the state; no rotation is applied
             * (there is no previous midpoint to delta from yet).
             *
             * No per-call allocations: midpoint arithmetic uses only the four
             * float parameters; no Vector2 objects are created here.
             */
            @Override
            public boolean pinch(Vector2 initialPointer1, Vector2 initialPointer2,
                                 Vector2 pointer1, Vector2 pointer2) {
                if (shouldIgnoreInput()) return false;
                // Midpoint of the two current pointer positions (screen pixels).
                float midX = (pointer1.x + pointer2.x) * 0.5f;
                float midY = (pointer1.y + pointer2.y) * 0.5f;

                if (!pinchActive) {
                    // First call of this two-finger gesture — arm state, no rotation.
                    pinchActive = true;
                    lastPinchMidX = midX;
                    lastPinchMidY = midY;
                    // Invalidate the one-finger snapshot: two-finger gestures are never
                    // claimed by the launcher, so the revert mechanism must not fire during
                    // or after a pinch.  gestureSnapshotValid = false ensures the revert
                    // trigger check in updatePhysics() is a no-op while pinching.
                    gestureSnapshotValid = false;
                    return true;
                }

                // Delta since the previous pinch() call (screen pixels).
                float deltaX = midX - lastPinchMidX;
                float deltaY = midY - lastPinchMidY;

                // Rotate sphere using the same sensitivity and world-space
                // pre-multiplication as the one-finger pan() handler so the
                // feel is identical regardless of which gesture is used.
                float dragSign = SphereMath.getDragRotationSign(inverseSphere);
                float angleY = deltaX * ROTATION_SENSITIVITY * dragSign;
                float angleX = deltaY * ROTATION_SENSITIVITY * dragSign;

                tmpQuat.setFromAxis(Vector3.Y, (float) Math.toDegrees(angleY));
                sphereRotation.mulLeft(tmpQuat);

                tmpQuat.setFromAxis(Vector3.X, (float) Math.toDegrees(angleX));
                sphereRotation.mulLeft(tmpQuat);

                // Mark as interacting: suppresses idle spin and resets its ramp.
                userInteracting = true;
                idleTimer = 0f;
                idleBlend = 0f;

                // Kill any existing fling momentum while dragging.
                angularVelocity.setZero();

                // Advance midpoint for next delta calculation.
                lastPinchMidX = midX;
                lastPinchMidY = midY;

                return true;
            }

            /**
             * ─── PINCH STOP → Disarm two-finger state ────────────────────
             *
             * Called by GestureDetector when a finger lifts during a pinch
             * gesture.  Clearing pinchActive here re-enables one-finger pan()
             * and ensures any subsequent single-finger gesture is processed
             * normally.  userInteracting is also cleared so the idle-spin
             * ramp resumes after the interaction ends (same as panStop).
             */
            @Override
            public void pinchStop() {
                pinchActive = false;
                userInteracting = false;
            }
        }) {
            /**
             * Fix 1a + Fix 2 — override touchDown (pointer 0 = new gesture start).
             *
             * When pointer 0 goes down it signals the start of a new gesture
             * sequence.  Any stale pinchActive from a previous aborted two-finger
             * drag must be cleared now so the very first pinch() of the NEW gesture
             * records a fresh midpoint instead of computing a delta against a
             * potentially stale one hundreds of pixels away (Fix 2 rotation jolt).
             *
             * Delegates to super so GestureDetector's own touchDown logic runs.
             */
            @Override
            public boolean touchDown(int screenX, int screenY, int pointer, int button) {
                if (shouldIgnoreInput()) return false;
                if (pointer == 0) {
                    // New gesture starts: clear any stale pinch state so the next
                    // pinch() re-arms from the current midpoint (no rotation jolt).
                    pinchActive = false;
                    // Reset page-inference gesture state for the new touch sequence.
                    panInProgress = false;
                    gestureCounted = false;
                    totalDx = 0f;
                    totalDy = 0f;

                    // ── Edge exclusion zones (issue #14, round 2) ────────────────
                    // Gestures STARTING at the screen's top or bottom edge belong to
                    // the system, on every launcher: top edge = notification shade
                    // pull, bottom edge = gesture navigation / drawer-from-dock.
                    // Neither emits any wallpaper signal (no zoom for the shade, and
                    // One UI emits nothing at all), so the zoom-revert cannot catch
                    // them. Deterministic fix: a one-finger gesture born in these
                    // zones never rotates the sphere and never counts page swipes.
                    //
                    // In activity mode: the activity owns ALL input — no edge
                    // exclusion zones are needed; every gesture is ours.
                    if (activityMode) {
                        edgeClaimedGesture = false;
                        touchStartedOutsideSphere = false;
                    } else {
                        float hFrac = (float) screenY / Math.max(1, Gdx.graphics.getHeight());
                        edgeClaimedGesture = hFrac < EDGE_EXCLUSION_FRACTION
                                || hFrac > 1f - EDGE_EXCLUSION_FRACTION;

                        if (camera != null) {
                            com.badlogic.gdx.math.collision.Ray ray = camera.getPickRay(screenX, screenY);
                            float radius = sphereRadius;
                            boolean hit = com.badlogic.gdx.math.Intersector.intersectRaySphere(ray, com.badlogic.gdx.math.Vector3.Zero, radius, tmpVec);
                            touchStartedOutsideSphere = !hit;
                        } else {
                            touchStartedOutsideSphere = false;
                        }
                    }

                    // ── Gesture rotation snapshot for launcher-claim revert ──────
                    // Capture the sphere's current orientation so we can slerp back
                    // to it if the launcher claims this gesture (wallpaperZoom rises).
                    // If wallpaperZoom is already low, this is a genuine new gesture —
                    // cancel any in-progress revert and take a fresh snapshot (user wins).
                    gestureStartRotation.set(sphereRotation);
                    gestureSnapshotValid = true;
                    if (wallpaperZoom < 0.05f) {
                        // User explicitly starting a gesture on the home screen:
                        // cancel any leftover revert from the previous gesture.
                        revertActive = false;
                        revertTimer = 0f;
                    }
                    // Note: if wallpaperZoom >= 0.05f already (launcher is animating),
                    // we still update the snapshot but do not cancel an active revert —
                    // the revert was already triggered and should run to completion.
                }
                return super.touchDown(screenX, screenY, pointer, button);
            }

            /**
             * Fix 1a — override touchCancelled to clear pinchActive.
             *
             * libGDX 1.13.0 GestureDetector.touchCancelled() calls only cancel()
             * (which clears longPressFired only) then delegates to InputAdapter —
             * it does NOT clear the internal pinching flag.  On real hardware,
             * touchCancelled fires on: notification-shade pull, system gesture
             * interception (e.g. back/home swipe), and window switches.  Without
             * this override, pinchActive would stay true forever after any such
             * event, making one-finger pan permanently unresponsive.
             *
             * Delegates to super so GestureDetector's own cancel path also runs.
             */
            @Override
            public boolean touchCancelled(int screenX, int screenY, int pointer, int button) {
                // Clear our outer pinch state that super cannot reach.
                pinchActive = false;
                userInteracting = false;
                edgeClaimedGesture = false;
                // Reset page-inference gesture state on cancellation.
                panInProgress = false;
                gestureCounted = false;
                totalDx = 0f;
                totalDy = 0f;
                return super.touchCancelled(screenX, screenY, pointer, button);
            }

            @Override
            public boolean touchUp(int screenX, int screenY, int pointer, int button) {
                if (shouldIgnoreInput()) return false;
                if (pointer == 0) {
                    touchStartedOutsideSphere = false;
                }
                return super.touchUp(screenX, screenY, pointer, button);
            }
        };

        Gdx.input.setInputProcessor(gestureDetector);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Page Inference — Dead-reckoning for offset-silent launchers
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Attempts to commit a horizontal page swipe to the dead-reckoning
     * {@link #inferredPage} counter.  Called at the end of each pan/fling
     * gesture (in {@code panStop} and {@code fling}) when the gesture has
     * NOT already been counted ({@link #gestureCounted} guard prevents
     * double-counting when both callbacks fire for the same gesture).
     *
     * <p>Conditions required to count a page change (all must be true for ALL paths):
     * <ol>
     *   <li>Not in preview mode — inference never runs in preview; the sphere
     *       is always fully visible there and previewStateChange forces
     *       pageVisibility = 1.</li>
     *   <li>Not a two-finger pinch — pinchActive gates out this path so only
     *       one-finger horizontal swipes are counted as page changes.</li>
     *   <li>Wallpaper not zoomed ({@code wallpaperZoom < 0.2f}) — One UI zooms
     *       the wallpaper during drawer/recents/edit mode; swipes in those
     *       contexts should not advance the page counter.</li>
     *   <li>Offsets are not live (see {@link #offsetEverSeen} /
     *       {@link #lastOffsetTimeNanos}) — the offset path handles visibility
     *       when the launcher continuously reports page positions.</li>
     * </ol>
     *
     * <p>A page change is counted when EITHER of these conditions is satisfied:
     * <ul>
     *   <li><b>Slow committed drag (path A)</b>: |totalDx| &gt; 0.30 × viewportW
     *       AND |totalDx| &gt; 1.5 × |totalDy|.  The 30 % threshold (lowered from
     *       35 %) better matches launchers that commit pages at a smaller travel.</li>
     *   <li><b>Velocity flick (path B)</b>: gesture ended in {@code fling()} with
     *       |velocityX| &gt; 1 200 px/s AND |velocityX| &gt; 1.5 × |velocityY| AND
     *       |totalDx| &gt; 0.04 × viewportW.  The tiny travel floor (4 %) rejects
     *       micro-jitter events that are not real lateral swipes.  This path
     *       matches Samsung One UI's fling-commit semantics where a short fast
     *       flick changes pages even when the finger traveled less than 30 % of
     *       screen width.</li>
     * </ul>
     *
     * <p>Note on rotation drags: a horizontal rotation drag on the sphere is the
     * same physical gesture as a page swipe on One UI — the launcher scrolls its
     * pages regardless of whether the wallpaper consumed the touch.  Counting such
     * drags here is therefore correct: if the launcher committed a page change,
     * our dead-reckoning counter should too.
     *
     * <p>Direction: totalDx (or velocityX for path B) &lt; 0 → next page
     * (inferredPage++); &gt; 0 → previous page (inferredPage--).
     * Clamped to [0, 8]; reaching 0 or 8 re-syncs the counter at the
     * launcher's boundary even if prior drift accumulated.
     *
     * <p>Called on the GL thread (GestureDetector callbacks run on GL thread).
     * All fields accessed here are GL-thread-owned — no synchronization needed.
     *
     * @param velocityX  Fling velocity in px/s along X (positive = right); 0 when called
     *                   from panStop (no fling velocity available).
     * @param velocityY  Fling velocity in px/s along Y; 0 when called from panStop.
     */
    private void commitPageSwipe(float velocityX, float velocityY) {
        // Skip inference in preview: sphere always fully visible there.
        if (isPreviewMode) return;
        // Skip inference in activity mode: no launcher pages exist.
        if (activityMode) return;

        // Skip if two-finger pinch is active (pinch swipes are not page changes).
        if (pinchActive) return;

        // Skip if launcher offsets are live — the offset path handles visibility.
        // "Live" means the launcher has ever reported a valid step AND a step > 0
        // arrived within the last 10 seconds (recency guard, see offsetEverSeen /
        // lastOffsetTimeNanos).  An isolated spurious OEM event expires after 10 s
        // so dead-reckoning resumes automatically on offset-silent launchers.
        boolean offsetsLive = offsetEverSeen
                && (System.nanoTime() - lastOffsetTimeNanos) < 10_000_000_000L;
        if (offsetsLive) return;

        // ─── Drawer guard (accessibility service): drawer page swipes must not
        // advance the home-screen dead-reckoning counter. On One UI, the user
        // can swipe between pages inside the app drawer — those swipes reach
        // the wallpaper and would otherwise move inferredPage incorrectly.
        if (isA11yDrawerOpenFresh()) return;

        // Zoom filter: drawer/recents/edit-mode swipes should not change page.
        if (wallpaperZoom >= 0.2f) return;

        float viewportWidth = Gdx.graphics.getWidth();

        // ─── Path A: slow committed drag ───────────────────────────────────
        // |totalDx| > 30 % viewport AND horizontal dominates vertical.
        boolean slowDrag = Math.abs(totalDx) > viewportWidth * 0.30f
                && Math.abs(totalDx) > 1.5f * Math.abs(totalDy);

        // ─── Path B: velocity flick (matches One UI fling-commit semantics) ──
        // |velocityX| > 1200 px/s AND horizontal dominates vertical AND a tiny
        // travel floor (4 % viewport) rejects micro-jitter events.
        boolean velocityFlick = Math.abs(velocityX) > 1200f
                && Math.abs(velocityX) > 1.5f * Math.abs(velocityY)
                && Math.abs(totalDx) > viewportWidth * 0.04f;

        if (!slowDrag && !velocityFlick) return;

        // Direction: use velocityX for path B (more accurate for fast flicks),
        // totalDx for path A.  Both are negative for left-swipe (→ next page).
        float directionSignal = velocityFlick ? velocityX : totalDx;
        int delta = directionSignal < 0 ? 1 : -1;
        SharedPreferences sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        int totalPages = sharedPrefs.getInt("pref_total_pages", 3);
        if (xOffsetStep > 0f && offsetsLive) {
            totalPages = Math.round(1f / xOffsetStep) + 1;
        } else if (LauncherStateService.LauncherState.serviceConnected 
                && (System.nanoTime() - LauncherStateService.LauncherState.updatedNanos) < 5_000_000_000L
                && LauncherStateService.LauncherState.pageCount > 0) {
            totalPages = LauncherStateService.LauncherState.pageCount;
        }
        int maxPageIdx = Math.max(0, totalPages - 1);
        inferredPage = MathUtils.clamp(inferredPage + delta, 0, maxPageIdx);

        Log.d(TAG, "commitPageSwipe: totalDx=" + totalDx + " velocityX=" + velocityX
                + " path=" + (velocityFlick ? "FLING" : "DRAG")
                + " → inferredPage=" + inferredPage);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  ApplicationListener — render()
    //  Called every frame (target: 120 FPS)
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public void render() {
        // ─── Skip rendering when not visible (major battery savings) ────
        if (!isVisible) return;

        float delta = Gdx.graphics.getDeltaTime();

        // ─── Fix 1b: Defensive pinch-state self-heal ─────────────────────
        // If pinchActive is true but the second pointer is no longer down,
        // a touchCancelled or other event was missed (e.g. reset() path in
        // GestureDetector that does not clear its pinching flag).  Clear
        // now so one-finger pan is never permanently blocked.
        if (pinchActive && !Gdx.input.isTouched(1)) {
            pinchActive = false;
            userInteracting = false;
        }

        boolean sphereActive = isSphereFeatureEnabled();
        if (sphereActive) {
            // ─── Update physics ─────────────────────────────────────────
            updatePhysics(delta);
            updateTiltCamera(delta);

            // ─── Update page visibility ─────────────────────────────────
            updatePageVisibility(delta);

            // ─── Advance launch animation ────────────────────────────────
            if (launchingNodeIdx >= 0) {
                launchAnim = Math.min(1f, launchAnim + delta / LAUNCH_ANIM_DURATION);
                if (launchAnim >= 1f) {
                    // Animation complete — fire the deferred launch.
                    final String pkg = pendingLaunchPkg;
                    if (pkg != null) {
                        Gdx.app.postRunnable(() -> {
                            AppFetcher.launchApp(context, pkg);
                            if (activityMode && context instanceof android.app.Activity) {
                                ((android.app.Activity) context).finish();
                            }
                        });
                    }
                    pendingLaunchPkg = null;
                    launchingNodeIdx = -1;
                    launchAnim = 0f;
                    returnAnimPending = true;
                }
            }

            // ─── Advance return animation ────────────────────────────────
            // returnAnim drives sphere-back-in after a launch: 0→1 over RETURN_ANIM_DURATION.
            if (returnAnim < 1f) {
                returnAnim = Math.min(1f, returnAnim + delta / RETURN_ANIM_DURATION);
            }
            // Compute per-frame easeOut scale and alpha from returnAnim (no allocations).
            // easeOut(t) = 1 - (1-t)^2; gives fast-in, slow-settle feel.
            float returnEased = 1f - (1f - returnAnim) * (1f - returnAnim);
            // Scale: sphere starts at 0.85× and grows to 1.0×.
            returnScaleFactor = 0.85f + 0.15f * returnEased;
            // Alpha: sphere fades from fully invisible to fully opaque.
            returnAlphaFactor = returnEased;
        }

        // ─── Clear screen ───────────────────────────────────────────────
        // Fixed deep-navy clear color provides a consistent base for the
        // gradient fallback. Alpha=1 so we always own our pixel.
        if (activityMode) {
            Gdx.gl.glClearColor(0f, 0f, 0f, 0f);
        } else {
            Gdx.gl.glClearColor(0.02f, 0.02f, 0.06f, 1f);
        }
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);

        // ─── Enable depth testing for proper 3D sorting ─────────────────
        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);

        // ─── Layer 1: Background ─────────────────────────────────────────
        // Always draws: user photo if available; gradient texture otherwise.
        if (!activityMode || backgroundTexture != null) {
            renderBackground();
        }

        boolean shouldDrawSphere = sphereActive && (activityMode || pinnedGroupName != null || !MyWallpaperService.isActivityActive);

        // ─── Layer 2: Group Backdrop Meshes ─────────────────────────────
        if (shouldDrawSphere && !inverseSphere && groupBackdrops != null && groupBackdrops.size > 0 && pageVisibility > 0.01f) {
            renderGroupBackdrops();
        }

        // ─── Layer 3: App Icon Decals (Billboarded) ─────────────────────
        // Guard also on returnAnim > 0.01f to avoid rendering fully-transparent
        // decals during the first few frames of the return animation.
        if (shouldDrawSphere && decals != null && decals.size > 0 && pageVisibility > 0.01f && returnAnim > 0.01f) {
            renderDecals();
        }

        // ─── Layer 4: Empty-state hint ───────────────────────────────────
        // Drawn on top of everything when no apps are configured.
        if (shouldDrawSphere && (appNodes == null || appNodes.isEmpty())) {
            if (!activityMode) {
                renderEmptyHint();
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Physics Update — Fling friction + friction-free idle spin
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Updates the sphere's rotation state each frame.
     *
     * ─── Two independent rotation contributions ────────────────────────────
     *
     * 1. FLING MOMENTUM (angularVelocity):
     *    Angular velocity set by user flings; decays via exponential friction
     *    (FRICTION^(delta*120)) and snaps to zero below VELOCITY_EPSILON.
     *    Applied via pre-multiplication (world space) each frame.
     *
     * 2. IDLE SPIN (idleBlend):
     *    Completely friction-free constant Y-axis rotation that engages after
     *    IDLE_DELAY seconds of no user interaction. idleBlend ramps from 0→1
     *    over 1.5 seconds (smooth ramp-in, no visible jump) and is reset to 0
     *    immediately when the user touches the screen.
     *    Applied via a direct per-frame angle = IDLE_SPIN_SPEED * rotationSpeedFactor
     *    * idleBlend * delta (radians).
     *
     * Both contributions are applied the same frame — fling decays away naturally
     * while idle ramps in, so the transitions are smooth and continuous.
     *
     * ─── Why not implement idle via angularVelocity + impulse? ────────────
     *
     * Setting angularVelocity.y = IDLE_SPIN_SPEED in the impulse-rearming
     * pattern triggers an immediate impulse that the per-frame friction then
     * decays within ~0.7 s, causing a visible pulse/stop/pulse cycle. Separating
     * idle spin from fling physics entirely eliminates that artifact.
     *
     * ─── Why mulLeft (pre-multiply)? ──────────────────────────────────────
     *
     * The angular velocity vector and idle axis are defined in world space.
     * Pre-multiplying ensures the rotation always acts on world axes, consistent
     * with the pan handler. Post-multiplying would rotate in the sphere's local
     * space, causing the auto-spin axis to drift as orientation accumulates.
     *
     * @param delta Frame time in seconds (1/120 at 120 FPS)
     */
    private void updatePhysics(float delta) {
        // ─── 0. Launcher-claimed gesture revert (issue #14) ──────────────
        //
        // Check whether we should ARM a new revert, then advance any active revert.
        //
        // ARM condition: the snapshot is valid (one-finger gesture was started),
        // no revert is running yet, wallpaperZoom has exceeded ZOOM_CLAIM_THRESHOLD
        // (launcher claimed the gesture), AND the gesture is either still in
        // progress OR ended within the CLAIM_WINDOW_NS window (zoom can arrive
        // after finger-lift).
        //
        // In activity mode: no launcher conflict exists — skip revert entirely.
        if (!activityMode && gestureSnapshotValid && !revertActive && wallpaperZoom > ZOOM_CLAIM_THRESHOLD) {
            boolean gestureInProgress = panInProgress;
            boolean withinWindow = (System.nanoTime() - lastGestureEndNanos) < CLAIM_WINDOW_NS;
            if (gestureInProgress || withinWindow) {
                // Launcher claimed the gesture — arm the revert.
                revertActive = true;
                revertTimer = 0f;
                // Zero fling momentum: the sphere should un-spin, not coast.
                angularVelocity.setZero();
                // Reset idle so it ramps in cleanly after the revert.
                idleTimer = 0f;
                idleBlend = 0f;
                Log.d(TAG, "Gesture revert armed: wallpaperZoom=" + wallpaperZoom
                        + " inProgress=" + gestureInProgress);
            }
        }

        // ─── REVERT ANIMATION: slerp back to pre-gesture orientation ─────
        if (revertActive) {
            revertTimer += delta;
            // Exponential slerp: each frame we move 12× delta fraction toward the
            // target, clamped to 1.  This gives a fast initial convergence that
            // naturally slows as the angle shrinks — no per-frame allocations.
            float alpha = Math.min(1f, delta * 12f);
            // Quaternion.slerp(target, alpha) mutates THIS quaternion toward target
            // by alpha.  No allocation — gestureStartRotation is a field.
            sphereRotation.slerp(gestureStartRotation, alpha);
            sphereRotation.nor();

            // Convergence check: dot product of two unit quaternions equals cos(half-angle).
            // When > 0.99995 the remaining angle is < ~0.6° — visually complete.
            float dot = sphereRotation.dot(gestureStartRotation);
            boolean converged = Math.abs(dot) > 0.99995f || revertTimer >= REVERT_DURATION * 2f;
            if (converged) {
                // Snap to exact target to eliminate any residual float drift.
                sphereRotation.set(gestureStartRotation);
                sphereRotation.nor();
                revertActive = false;
                gestureSnapshotValid = false;
                Log.d(TAG, "Gesture revert complete (timer=" + revertTimer + "s)");
            }
            // While reverting: skip fling and idle spin to avoid fighting the slerp.
            return;
        }

        // ─── 1. Fling momentum (with friction) ──────────────────────────
        float speed = angularVelocity.len();
        if (speed > VELOCITY_EPSILON) {
            // Apply fling rotation: angle = speed * delta radians this frame.
            float angle = speed * delta;
            tmpVec.set(angularVelocity).nor();
            tmpQuat.setFromAxis(tmpVec, (float) Math.toDegrees(angle));

            // Pre-multiply: apply in WORLD space.
            sphereRotation.mulLeft(tmpQuat);

            // Normalize to prevent floating-point drift.
            sphereRotation.nor();

            // Exponential friction: v *= friction^(delta * 120).
            // The exponent normalizes friction to feel consistent at any frame rate.
            float frictionThisFrame = (float) Math.pow(FRICTION, delta * 120.0);
            angularVelocity.scl(frictionThisFrame);

            // Snap to zero below epsilon to avoid eternal micro-spinning.
            if (angularVelocity.len2() < VELOCITY_EPSILON * VELOCITY_EPSILON) {
                angularVelocity.setZero();
            }
        }

        // ─── 2. Idle spin (friction-free, separate from fling physics) ──
        // Only runs when user is not touching the screen.
        if (!userInteracting) {
            idleTimer += delta;

            if (idleTimer > IDLE_DELAY) {
                // Smooth ramp-in over 0.5 s so there is no visible jump when
                // idle spin first engages (e.g. just after a fling decays).
                idleBlend = Math.min(1f, idleBlend + delta / 0.5f);

                if (idleBlend > 0f) {
                    // Constant Y-axis rotation, scaled by user speed preference.
                    // angle in radians = IDLE_SPIN_SPEED * speedFactor * blend * delta.
                    float idleAngleRad = IDLE_SPIN_SPEED * rotationSpeedFactor * idleBlend * delta;
                    tmpQuat.setFromAxis(Vector3.Y, (float) Math.toDegrees(idleAngleRad));
                    // Pre-multiply: world-space Y so it never drifts.
                    sphereRotation.mulLeft(tmpQuat);
                    sphereRotation.nor();
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Page Visibility — Animate sphere based on home screen position
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Smoothly transitions sphere visibility based on which home screen
     * page the user is on.
     *
     * When the user is on the configured "active page", pageVisibility
     * lerps toward 1.0 (full render). On other pages, it lerps toward
     * 0.0 (fully hidden) so the sphere completely disappears — saving GPU
     * cycles and ensuring the wallpaper only occupies the designated page.
     *
     * The lerp speed (8.0) gives a snappy ~150ms transition at 120 FPS.
     *
     * ─── Offset-silent launcher path (Samsung One UI) ─────────────────────
     *
     * When offsets are not live (see {@link #offsetEverSeen} /
     * {@link #lastOffsetTimeNanos}), this method uses the dead-reckoning
     * {@link #inferredPage} counter maintained by {@link #commitPageSwipe()}.
     * The same falloff formula is applied so behaviour is identical to the
     * offset path at the page level.
     *
     * RELATIVE anchor: {@link #inferredPage} is re-anchored to {@link #activePage}
     * in every {@link #applyConfig} call (fresh start / settings change) AND in
     * every {@link #setVisible(boolean) setVisible(true)} call (home-screen return).
     * This means any drift accumulated within a single home-screen session is cleared
     * the moment the user leaves and comes back.  Swiping N pages away then hides the
     * sphere; swiping back shows it.  On offset-reporting launchers (Pixel Launcher
     * etc.) offsets are live and the inferred counter is not used.
     *
     * When offsets are live but the current step happens to be zero (transient state
     * during launcher animations), we stay fully visible rather than snapping to an
     * inferred page — this is the least disruptive behaviour for the brief moment the
     * step is absent.
     *
     * Preview mode: A hard guard at the top of this method returns early with
     * {@code targetVisibility = 1f}, bypassing all page math.  This prevents the
     * dead-reckoning branch from fading the sphere in the wallpaper-picker preview
     * (where there are no pages and inferredPage/activePage may differ).
     */
    private void updatePageVisibility(float delta) {
        float targetVisibility;

        // ─── Live-debug state dump (throttled to 1 Hz) ───────────────────────
        // Owner-requested instrumentation: logs every input to the visibility
        // decision so on-device fades can be diagnosed from logcat in real time.
        visDebugTimer += delta;
        final boolean dbg = visDebugTimer >= 1f;
        if (dbg) visDebugTimer = 0f;

        // ─── Activity-mode hard guard ─────────────────────────────────────────
        // In activity mode the sphere is always fully visible — there are no
        // In activity mode the sphere animates in/out, bypassing page math.
        if (isPreviewMode) {
            targetVisibility = 1f;
            pageVisibility = MathUtils.lerp(pageVisibility, targetVisibility, delta * 8f);
            if (dbg) logVisDebug("PREVIEW", targetVisibility);
            return;
        }

        if (activityMode) {
            targetVisibility = fanOutPending ? 0f : 1f;
            pageVisibility = MathUtils.lerp(pageVisibility, targetVisibility, delta * (fanOutPending ? 15f : 10f));
            if (dbg) logVisDebug("ACTIVITY", targetVisibility);
            
            if (fanOutPending && pageVisibility < 0.02f) {
                Gdx.app.postRunnable(() -> {
                    if (context instanceof android.app.Activity) {
                        ((android.app.Activity) context).finish();
                    }
                });
            }
            return;
        }

        if (!activityMode && userInteracting) {
            targetVisibility = 1f;
            pageVisibility = MathUtils.lerp(pageVisibility, targetVisibility, delta * 8f);
            if (dbg) logVisDebug("USER-INTERACTING", targetVisibility);
            return;
        }


        // Fetch preference values
        SharedPreferences sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        int totalPages = sharedPrefs.getInt("pref_total_pages", 3);
        int targetActivePage = activePage;

        boolean offsetsLive = offsetEverSeen;

        if (LauncherStateService.LauncherState.serviceConnected) {
            int a11yPage = LauncherStateService.LauncherState.page;
            if (a11yPage >= 1) {
                inferredPage = a11yPage - 1; // convert back to 0-based
                float pageDistance = Math.abs(a11yPage - 1 - targetActivePage);
                targetVisibility = MathUtils.clamp(1f - (pageDistance - 0.3f) * 1.5f, 0f, 1f);
                pageVisibility = MathUtils.lerp(pageVisibility, targetVisibility, delta * 8f);
                if (dbg) logVisDebug("A11Y", targetVisibility);
                return;
            }
        }

        float step = xOffsetStep > 0f ? xOffsetStep : (totalPages > 1 ? 1f / (totalPages - 1) : 0f);
        if (step > 0f && offsetsLive) {
            float currentPage = currentXOffset / step;
            float pageDistance = Math.abs(currentPage - targetActivePage);
            targetVisibility = MathUtils.clamp(1f - (pageDistance - 0.3f) * 1.5f, 0f, 1f);
        } else {
            float pageDistance = Math.abs(inferredPage - targetActivePage);
            targetVisibility = MathUtils.clamp(1f - (pageDistance - 0.3f) * 1.5f, 0f, 1f);
        }

        // Smooth lerp to target
        pageVisibility = MathUtils.lerp(pageVisibility, targetVisibility, delta * 8f);

        if (dbg) {
            logVisDebug(step > 0f && offsetsLive ? "OFFSETS" : "DEAD-RECKONING", targetVisibility);
        }

        // ─── Touch Overlay Update ──────────────────────────────────────────
        boolean isSysUiOpen = LauncherStateService.LauncherState.systemUiVisible 
            && (System.nanoTime() - LauncherStateService.LauncherState.updatedNanos) < 5_000_000_000L;
        boolean interactive = isSphereFeatureEnabled() && (pageVisibility > 0.8f) && (returnAnim > 0.8f) && !isA11yDrawerOpenFresh() && !isPreviewMode && !isSysUiOpen && (wallpaperZoom < 0.05f);
        int size = 0;
        int centerX = Gdx.graphics.getWidth() / 2;
        int centerY = Gdx.graphics.getHeight() / 2;
        if (interactive) {
            float multiplier = sharedPrefs.getInt("pref_gesture_capture_scale_percent", 100) / 100f;
            float effRadius = (sphereRadius + iconSize * 0.75f) * multiplier;

            tmpVec.set(0f, 0f, 0f);
            camera.project(tmpVec);
            centerX = (int) tmpVec.x;
            centerY = (int) (Gdx.graphics.getHeight() - tmpVec.y);

            tmpVec2.set(effRadius, 0f, 0f);
            camera.project(tmpVec2);
            size = (int) Math.abs(tmpVec2.x - tmpVec.x) * 2;
        }

        if (interactive != lastOverlayInteractive || Math.abs(size - lastOverlaySize) > 5) {
            lastOverlayInteractive = interactive;
            lastOverlaySize = size;
            if (LauncherStateService.LauncherState.serviceConnected) {
                LauncherStateService.updateOverlayState(interactive, size);
            }
            if (!activityMode && context instanceof MyWallpaperService) {
                ((MyWallpaperService) context).updateOverlay(interactive, centerX, centerY, size);
            }
        }
    }

    /**
     * Owner-requested live-debug dump of every input feeding the page-visibility
     * decision. Called at most once per second from updatePageVisibility (GL thread).
     * String building only happens when actually logging.
     */
    private void logVisDebug(String branch, float target) {
        Log.d(TAG, "VIS branch=" + branch
                + " target=" + target
                + " pv=" + pageVisibility
                + " | a11y[conn=" + LauncherStateService.LauncherState.serviceConnected
                + " page=" + LauncherStateService.LauncherState.page
                + " of=" + LauncherStateService.LauncherState.pageCount
                + " drawer=" + LauncherStateService.LauncherState.drawerOpen
                + " ageMs=" + ((System.nanoTime() - LauncherStateService.LauncherState.updatedNanos) / 1_000_000L)
                + "] | inferredPage=" + inferredPage
                + " activePage=" + activePage
                + " offsetsEver=" + offsetEverSeen
                + " xStep=" + xOffsetStep
                + " xOff=" + currentXOffset
                + " | preview=" + isPreviewMode
                + " visible=" + isVisible
                + " zoom=" + wallpaperZoom
                + " returnAnim=" + returnAnim
                + " launchIdx=" + launchingNodeIdx);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Render Layer 1 — Background (photo or gradient)
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Renders the background as a full-screen 2D sprite. Always draws
     * something — applying the priority chain:
     *   1. Custom photo (BackgroundStore) if one has been uploaded.
     *   2. System wallpaper mirror (WallpaperManager) to approximate transparency
     *      when no custom photo is set.
     *   3. Procedural gradient (gradientTexture) as the final fallback.
     *
     * backgroundTexture holds whichever of (1) or (2) was loaded by applyConfig();
     * when null, the gradient is used. showBackground=false keeps backgroundTexture
     * null so only the gradient is drawn.
     *
     * Uses SpriteBatch which internally sets up an orthographic projection,
     * unaffected by our 3D PerspectiveCamera. The depth buffer is temporarily
     * disabled so the background is always behind everything.
     *
     * The gradient texture (1×256) is always stretched full-screen — that is
     * correct since it is a uniform gradient with no meaningful aspect ratio.
     * The backgroundTexture (custom photo or system wallpaper) is center-cropped
     * (aspect-fill) so
     * it fills the screen without distortion regardless of photo dimensions.
     */
    private void renderBackground() {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);

        float screenW = Gdx.graphics.getWidth();
        float screenH = Gdx.graphics.getHeight();

        spriteBatch.begin();

        if (backgroundTexture != null) {
            // ─── Center-crop (aspect-fill) for user photo ────────────────
            // Scale uniformly so the photo covers the entire screen, then
            // center it. This avoids the stretch/distortion that would occur
            // when the photo's aspect ratio differs from the screen's.
            float texW = backgroundTexture.getWidth();
            float texH = backgroundTexture.getHeight();

            float scale  = Math.max(screenW / texW, screenH / texH);
            float drawW  = texW * scale;
            float drawH  = texH * scale;
            float drawX  = (screenW - drawW) / 2f;
            float drawY  = (screenH - drawH) / 2f;

            spriteBatch.draw(backgroundTexture, drawX, drawY, drawW, drawH);
        } else {
            // Gradient is a 1×256 stripe — stretching is correct here.
            spriteBatch.draw(gradientTexture, 0, 0, screenW, screenH);
        }

        spriteBatch.end();

        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Render Layer 2 — Group Convex-Hull Polygon Patches
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Renders the translucent colored convex-hull polygon patches behind grouped
     * app clusters.
     *
     * Each patch's transform is the sphere rotation matrix scaled by pageVisibility.
     * No per-patch base-orientation matrix is needed because the patch geometry is
     * built in sphere-local coordinates (actual 3D positions) — the rotation
     * matrix alone is sufficient to rotate them with the sphere.
     *
     * ─── Front/Back Depth Cue ─────────────────────────────────────────────
     *
     * Opacity is modulated per instance each frame so groups on the front of the
     * sphere appear vivid (alpha 0.35) while groups on the far side appear faint
     * (alpha 0.12). This gives the user a clear visual signal to rotate the sphere
     * toward a group that is currently on the back side.
     *
     * The rotated centroid z-component (in [-1, 1], +z = facing camera) is mapped
     * to opacity via a lerp: alpha = lerp(0.12, 0.35, (z+1)*0.5).
     *
     * ModelInstance copies materials at construction time, so mutating the
     * BlendingAttribute on an instance is safe and affects only that instance.
     * No allocations occur in this path — tmpVec is a reusable field.
     *
     * pageVisibility < 0.01 skips rendering entirely (checked before this method
     * is called), so no additional guard is needed here.
     */
    private void renderGroupBackdrops() {
        // Build the sphere-rotation matrix once per frame (avoids per-patch alloc).
        tmpMat.set(sphereRotation);

        // ─── Launch animation: non-launching icons fade out ───────────────
        // When a launch is in progress, other icons (and backdrops) fade out
        // by (1 - easeOut(t)). t==0 means full visibility; t==1 means invisible.
        // easeOut(t) = 1 - (1-t)^2 (no allocations, inline computation below).
        float otherFade = 1f; // multiplier for non-launching elements
        if (launchingNodeIdx >= 0) {
            float eased = 1f - (1f - launchAnim) * (1f - launchAnim);
            otherFade = 1f - eased; // 1→0 as animation progresses
        }

        modelBatch.begin(camera);

        for (int i = 0; i < groupBackdrops.size; i++) {
            ModelInstance instance = groupBackdrops.get(i);

            // Compose: sphereRotation, then scale for page visibility × return animation.
            // returnScaleFactor: lerp(0.85, 1.0, easeOut(returnAnim)) — sphere grows back.
            // Identity base — geometry is already in sphere-local coordinates.
            instance.transform.set(tmpMat).scl(pageVisibility * returnScaleFactor);

            // ── Front/back depth-cue opacity ──────────────────────────────
            // Rotate the patch's centroid unit direction by the current sphere
            // rotation to find its z in camera space (+z = facing camera).
            // tmpVec reuse: set() then transform() — no allocation.
            if (groupPatchDirs != null && i < groupPatchDirs.size) {
                tmpVec.set(groupPatchDirs.get(i));
                sphereRotation.transform(tmpVec);
                // z in [-1, 1]: map to alpha in [0.35, 0.75], then multiply otherFade and returnAlphaFactor
                float alpha = MathUtils.lerp(0.35f, 0.75f, (tmpVec.z + 1f) * 0.5f) * otherFade * returnAlphaFactor;

                // Mutate this instance's BlendingAttribute (safe: ModelInstance
                // copies materials, so this only affects this instance).
                com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute ba =
                        (com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute)
                        instance.materials.get(0).get(
                                com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute.Type);
                if (ba != null) {
                    ba.opacity = alpha;
                }
            }

            modelBatch.render(instance);
        }

        modelBatch.end();
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Render Layer 3 — Billboarded App Icon Decals with depth scale/alpha
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Renders all app icon decals with billboarding (face-the-camera) and
     * depth-based scale/alpha so icons on the far side of the sphere appear
     * smaller and dimmer, creating a natural parallax depth illusion.
     *
     * ─── Depth Scaling Math ───────────────────────────────────────────────
     *
     * After applying sphereRotation, each node's Z coordinate in
     * camera-relative space lies in [-effectiveRadius, +effectiveRadius].
     * The camera sits at +Z, so a high rotatedPos.z means "facing the camera".
     *
     * nd (normalized depth) maps that Z range to [0, 1]:
     *   nd = clamp((z/effectiveRadius + 1) * 0.5, 0, 1)
     *
     * depthScale ∈ [0.5, 1.0] — far icons at half visual size.
     * depthAlpha ∈ [0.35, 1.0] — far icons at 35% opacity.
     *
     * ─── Depth Sorting ───────────────────────────────────────────────────
     *
     * CameraGroupStrategy (set in create()) automatically sorts decals
     * by distance from the camera. This is critical for correct alpha
     * blending — transparent decals must be rendered back-to-front.
     *
     * ─── Billboarding ────────────────────────────────────────────────────
     *
     * Decal.lookAt() rotates the decal quad to face the camera position.
     * The camera.up vector prevents the decal from rolling. This creates
     * the illusion of flat 2D icons floating in 3D space.
     */
    private void renderDecals() {
        // ─── Launch animation pre-computation (no allocations) ───────────
        // easeOut(t) = 1 - (1-t)^2; gives fast-start, slow-finish feel.
        // launchScale: launching icon grows from 1 → 2.2 as t goes 0 → 1.
        // otherFade:   all other icons fade from 1 → 0 as t goes 0 → 1.
        float launchScaleMult = 1f;
        float otherFade = 1f;
        if (launchingNodeIdx >= 0) {
            float eased = 1f - (1f - launchAnim) * (1f - launchAnim);
            launchScaleMult = 1f + 1.2f * eased;  // lerp(1, 2.2, eased)
            otherFade = 1f - eased;                 // 1→0 as animation progresses
        }

        for (int i = 0; i < decals.size; i++) {
            Decal decal = decals.get(i);

            // ─── Apply sphere rotation to this node's position ──────────
            // Use decalNodeIndex to get the correct nodePositions entry; icons can
            // fail to rasterize so decals[] may be shorter than nodePositions[].
            int nodeIdx = decalNodeIndex.get(i);
            Vector3 rotatedPos = getRotatedPosition(nodeIdx);

            // ─── Depth-based scale and alpha ─────────────────────────────
            float depthScale;
            float depthAlpha;
            if (inverseSphere) {
                float forwardDot = SphereMath.computeForwardDot(
                        rotatedPos.x, rotatedPos.y, rotatedPos.z,
                        camera.direction.x, camera.direction.y, camera.direction.z,
                        effectiveRadius);
                if (!SphereMath.isInverseIconVisible(forwardDot)) {
                    continue;
                }
                depthScale = SphereMath.computeInverseDepthScale(forwardDot);
                depthAlpha = SphereMath.computeInverseEdgeAlpha(forwardDot);
            } else {
                // Compute BEFORE scaling by pageVisibility (rotatedPos.z must be
                // in the raw sphere-space range [-R, +R] for the formula to hold).
                // Camera is at +Z; higher z = closer to camera = larger/brighter.
                // Uses effectiveRadius so the depth formula matches actual node placement.
                float nd = MathUtils.clamp((rotatedPos.z / effectiveRadius + 1f) * 0.5f, 0f, 1f);
                depthScale = 0.5f + 0.5f * nd;    // far icons half size
                depthAlpha = 0.35f + 0.65f * nd;  // far icons dimmed
            }

            // ─── Per-icon launch animation multipliers ───────────────────
            // isLaunching: only true for the icon whose index matches launchingNodeIdx.
            // We check nodeIdx (the appNodes index) against launchingNodeIdx which was
            // set in raycastAndLaunch using the appNodes index.
            boolean isLaunching = (launchingNodeIdx >= 0 && nodeIdx == launchingNodeIdx);
            float animScaleMult = isLaunching ? launchScaleMult : otherFade;
            float animAlphaMult = isLaunching ? 1f : otherFade;

            // ─── Apply page visibility + return animation scale ──────────
            // Scale position toward origin when page visibility < 1.
            // returnScaleFactor: lerp(0.85, 1.0, easeOut(returnAnim)) for the scale effect.
            // returnAlphaFactor: easeOut(returnAnim) for the alpha effect (0→1).
            float pageScaleFactor = pageVisibility * returnScaleFactor;
            rotatedPos.scl(pageScaleFactor);

            // ─── Update decal transform ─────────────────────────────────
            decal.setPosition(rotatedPos.x, rotatedPos.y, rotatedPos.z);

            // Icon size: depth × page-visibility-scale × return-scale × launch-anim.
            // effectiveIconSize is used here (not raw iconSize) so per-frame
            // sizing matches the spacing-preserving decal size from createDecals().
            decal.setDimensions(
                    effectiveIconSize * depthScale * pageScaleFactor * animScaleMult,
                    effectiveIconSize * depthScale * pageScaleFactor * animScaleMult
            );

            // Apply depth alpha combined with page-visibility, return-anim-alpha, and launch-anim.
            decal.setColor(1f, 1f, 1f, depthAlpha * pageVisibility * returnAlphaFactor * animAlphaMult);

            // ─── Billboard: always face the camera ──────────────────────
            decal.lookAt(camera.position, camera.up);

            // ─── Add to batch (CameraGroupStrategy handles depth sort) ──
            decalBatch.add(decal);
        }

        // ─── Flush all decals to GPU in one draw call ───────────────────
        decalBatch.flush();
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Render Layer 4 — Empty-state hint text
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Renders a centered multi-line hint message when no apps have been
     * selected by the user.
     *
     * The GlyphLayout was built with Align.center in create(), so passing
     * screen-center X to hintFont.draw() produces a horizontally centered
     * result. Vertical centering positions the text mid-screen accounting
     * for the layout's measured height.
     *
     * The font color is white at 85% opacity for a subtle, non-intrusive look.
     */
    private void renderEmptyHint() {
        spriteBatch.begin();
        hintFont.setColor(1f, 1f, 1f, 0.85f);
        hintFont.draw(spriteBatch, hintLayout,
                Gdx.graphics.getWidth() / 2f,
                (Gdx.graphics.getHeight() + hintLayout.height) / 2f);
        spriteBatch.end();
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Utility — Get rotated position of a node
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Returns the current world-space position of the node at the given index,
     * after applying the sphere's rotation quaternion.
     *
     * The rotation is applied by libGDX's Quaternion.transform(), which
     * computes v' = q * v * q⁻¹ efficiently without constructing a matrix.
     *
     * This preserves the original positions (important for group cap
     * calculations) while giving us the visually correct rotated positions.
     *
     * @param index Index into nodePositions and appNodes
     * @return The rotated position (reuses tmpVec2, not safe to store)
     */
    private Vector3 getRotatedPosition(int index) {
        tmpVec2.set(nodePositions[index]);

        // Apply quaternion rotation: v' = q * v * q^-1
        // libGDX's Quaternion.transform() does this efficiently
        sphereRotation.transform(tmpVec2);

        return tmpVec2;
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Camera Distance — fits sphere + icon overhang inside both dimensions
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Computes the camera Z distance so the entire sphere — including the
     * billboarded icon quads that overhang the surface tangentially — projects
     * inside both screen dimensions. Owner requirement: the sphere's projected
     * diameter must never exceed the screen width.
     *
     * Geometry: a sphere of effective radius R' viewed from distance D has a
     * silhouette half-angle of asin(R'/D). It fits inside a view cone of
     * half-angle θ when D ≥ R'/sin(θ). We evaluate the horizontal cone
     * (θ_h = atan(tan(θ_v) × aspect), the narrow cone in portrait) and the
     * vertical cone, then take the larger distance, plus a 5 % safety margin.
     *
     * Billboards extend up to ~iconSize × 0.75 beyond the sphere surface
     * diagonally; they are enclosed in a slightly larger effective sphere.
     *
     * NOTE: This method intentionally uses sphereRadius (the slider value),
     * NOT effectiveRadius. The camera is a fixed reference — a small effective
     * sphere appears proportionally small/dense inside the camera envelope;
     * a full sphere fills screen width exactly. This is the intended UX.
     *
     * @param viewportW  Current viewport width  in pixels (must be > 0)
     * @param viewportH  Current viewport height in pixels (must be > 0)
     * @return Camera Z coordinate that keeps sphere + icons on-screen
     */
    private float computeCameraDistance(float viewportW, float viewportH) {
        // Effective radius encloses the sphere plus billboarded icon overhang.
        float effRadius = sphereRadius + iconSize * 0.75f;

        // camera.fieldOfView is the VERTICAL fov in libGDX PerspectiveCamera.
        double halfV = Math.toRadians(camera.fieldOfView / 2.0);

        // Derive horizontal half-fov from vertical half-fov and aspect ratio.
        float aspect = viewportW / viewportH;
        double halfH = Math.atan(Math.tan(halfV) * aspect);

        // Minimum distance so the sphere's silhouette fits inside each cone.
        // D ≥ R' / sin(θ) ensures the silhouette subtends at most θ half-angle.
        float distH = (float) (effRadius / Math.sin(halfH));
        float distV = (float) (effRadius / Math.sin(halfV));

        // Take the larger of the two (portrait → distH dominates),
        // then add a 5 % safety margin.
        return Math.max(distH, distV) * 1.05f;
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Public — Visual Sphere Pixel Radius (shared by blur editors)
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Converts the 3D sphere world-radius into an on-screen pixel radius using
     * the same perspective math as {@link #computeCameraDistance}.
     *
     * This is the single source of truth used by {@link SphereBlurEditorActivity}
     * and {@link SphereModeActivity} to size the background-blur oval so it
     * exactly matches the visible sphere circle on screen.
     *
     * Formula derivation (portrait device, horizontal FOV dominates):
     * <pre>
     *   camDist  = effRadius / sin(halfH) × 1.05          (same as computeCameraDistance)
     *   pixelR   = (worldRadius / camDist) × (screenW/2) / tan(halfH)
     *            = worldRadius × cos(halfH) / (effRadius × 1.05) × (screenW/2)
     * </pre>
     *
     * @param worldRadius  Sphere radius in world units (no icon overhang, = pref-driven)
     * @param effRadius    Sphere radius + icon overhang used for camera placement
     * @param fovDegrees   Vertical field-of-view in degrees (engine uses 67°)
     * @param screenW      Screen width in pixels
     * @param screenH      Screen height in pixels
     * @param scale        Sphere scale factor from position-editor (1.0 = default)
     * @return On-screen pixel radius of the sphere silhouette
     */
    public static float computeVisualSpherePixelRadius(
            float worldRadius, float effRadius, float fovDegrees,
            int screenW, int screenH, float scale) {
        double halfV = Math.toRadians(fovDegrees / 2.0);
        float aspect = (float) screenW / screenH;
        double halfH = Math.atan(Math.tan(halfV) * aspect);

        // Camera Z distance (mirrors computeCameraDistance, portrait path)
        double camDist = effRadius / Math.sin(halfH) * 1.05;

        // Perspective projection onto screen pixels
        double pixelRadius = (worldRadius / camDist) * (screenW / 2.0) / Math.tan(halfH);
        return (float) (pixelRadius * scale);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Color Parsing Utility
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Parses a hex color string (e.g., "#FF6B6B") into a libGDX Color
     * with the specified alpha.
     *
     * @param hex   Hex color string with # prefix
     * @param alpha Alpha value 0.0–1.0
     * @return libGDX Color
     */
    private Color parseHexColor(String hex, float alpha) {
        try {
            hex = hex.replace("#", "");
            float r = Integer.parseInt(hex.substring(0, 2), 16) / 255f;
            float g = Integer.parseInt(hex.substring(2, 4), 16) / 255f;
            float b = Integer.parseInt(hex.substring(4, 6), 16) / 255f;
            return new Color(r, g, b, alpha);
        } catch (Exception e) {
            return new Color(1f, 1f, 1f, alpha); // Fallback: white
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  AndroidWallpaperListener — Home screen offset callbacks
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Called by libGDX's AndroidWallpaperEngine when the launcher broadcasts
     * page offset changes. This is the AndroidWallpaperListener interface
     * method — note it has a different signature than WallpaperService.Engine's
     * onOffsetsChanged.
     */
    @Override
    public void offsetChange(float xOffset, float yOffset,
                             float xOffsetStep, float yOffsetStep,
                             int xPixelOffset, int yPixelOffset) {
        this.currentXOffset = xOffset;
        this.xOffsetStep = xOffsetStep;
        // Update liveness timestamp whenever a real step arrives.
        // On real offset-reporting launchers this fires continuously while swiping,
        // keeping offsets live indefinitely.  A single spurious OEM transition event
        // expires after 10 s so dead-reckoning resumes on offset-silent launchers.
        if (xOffsetStep > 0f) {
            offsetEverSeen = true;
            lastOffsetTimeNanos = System.nanoTime();
        }
    }

    @Override
    public void previewStateChange(boolean isPreview) {
        // libGDX path — best-effort, may be missed on engine-swap (One UI Apply flow).
        // Route through the authoritative method to avoid divergent logic.
        // The VISIBLE engine's WallpaperService.Engine.isPreview() is the true source
        // of truth; see setPreviewModeAuthoritative() for the authoritative path.
        setPreviewModeAuthoritative(isPreview);
    }

    /**
     * Authoritatively sets the preview-mode flag and re-anchors related state.
     *
     * <p><b>Source of truth</b>: the VISIBLE engine's
     * {@code WallpaperService.Engine.isPreview()} is the only reliable indicator of
     * whether the current rendering engine is a preview engine.  libGDX's
     * {@link #previewStateChange} is best-effort: on Samsung One UI's Apply flow,
     * the preview engine may be torn down without the libGDX
     * {@code previewStateChange(false)} notification reaching this listener (the
     * {@code linkedEngine} swap and the preview-engine teardown races).  This leaves
     * {@link #isPreviewMode} stuck at {@code true} on the new home engine, causing
     * {@link #updatePageVisibility}'s preview hard-guard to lock
     * {@code pageVisibility = 1f} on every page — the root cause of GitHub issue #9.
     *
     * <p><b>Call site</b>: {@code AuraOrbitEngine.onVisibilityChanged(true)} calls
     * this BEFORE forwarding {@link #setVisible(true)} so that the preview flag is
     * correct before dead-reckoning re-anchoring happens inside {@code setVisible}.
     * {@code onSurfaceCreated} calls it as belt-and-suspenders for the engine's first
     * frame.
     *
     * <p><b>Transition preview→non-preview</b>: re-anchors dead-reckoning state as
     * if starting fresh from the home screen — {@link #inferredPage} = {@link #activePage}
     * and {@link #wallpaperZoom} = 0 — so the new home engine always greets the user
     * with the sphere visible on the configured page.
     *
     * <p><b>Thread</b>: must be called on the GL thread (or before the GL thread
     * starts for the engine, which is the case from {@code onSurfaceCreated}).
     * All fields touched here are GL-thread-owned except the {@code volatile}
     * {@link #wallpaperZoom}.
     *
     * @param preview {@code true} if this engine is in the wallpaper-picker preview,
     *                {@code false} if it is the live home-screen engine.
     */
    public void setPreviewModeAuthoritative(boolean preview) {
        boolean wasPreview = this.isPreviewMode;
        this.isPreviewMode = preview;

        if (preview) {
            // In preview mode (wallpaper picker), always render at full visibility.
            // Page inference must never run in preview — the sphere is always visible.
            pageVisibility = 1f;
        } else if (wasPreview) {
            // Transitioning preview → non-preview (home engine taking over after Apply).
            // Re-anchor dead-reckoning as if starting fresh so the home engine always
            // shows the sphere on the configured page immediately, without inheriting
            // any stale inferredPage from the preview session.
            inferredPage = activePage;
            // Reset zoom to zero — entering the home screen fresh; any residual preview
            // zoom would incorrectly suppress the direct-tap fallback path.
            wallpaperZoom = 0f;
            Log.d(TAG, "setPreviewModeAuthoritative: preview→home transition, "
                    + "re-anchored inferredPage=" + inferredPage
                    + " (activePage=" + activePage + ")");
        }

        // Zoom lifecycle hardening: reset stale zoom on both preview transitions.
        // A lock-screen or recents animation can leave wallpaperZoom at 1.0; resetting
        // here ensures the direct-tap fallback is not suppressed after the transition.
        // The launcher will re-send the correct value if it is genuinely zoomed.
        wallpaperZoom = 0f;

        // Force returnAnim to 1 so the sphere never wedges invisible in the
        // wallpaper-picker preview (no launch → no return cycle in preview).
        returnAnim = 1f;
        returnScaleFactor = 1f;
        returnAlphaFactor = 1f;
        returnAnimPending = false;

        Log.d(TAG, "setPreviewModeAuthoritative: isPreviewMode=" + preview
                + " (wasPreview=" + wasPreview + ")");
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Public callbacks from MyWallpaperService
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Called from MyWallpaperService.AuraOrbitEngine.onOffsetsChanged().
     * This provides the raw WallpaperService.Engine offset values before
     * libGDX's AndroidWallpaperListener processes them.
     *
     * Updates {@link #offsetEverSeen} and {@link #lastOffsetTimeNanos} whenever a
     * positive xOffsetStep is received.  {@link #updatePageVisibility} considers
     * offsets "live" only if an offset with step &gt; 0 arrived within the last
     * 10 seconds, preventing a single spurious OEM transition event from permanently
     * switching the engine to the offset path with stale values.
     */
    public void onOffsetsChanged(float xOffset, float yOffset,
                                 float xOffsetStep, float yOffsetStep) {
        this.currentXOffset = xOffset;
        this.xOffsetStep = xOffsetStep;
        // Update liveness timestamp whenever a real step arrives.
        // volatile writes — cross-thread: written on main thread, read on GL thread.
        if (xOffsetStep > 0f) {
            if (!offsetEverSeen) {
                Log.d(TAG, "onOffsetsChanged: launcher reports real offsets (step=" + xOffsetStep + ")");
            }
            offsetEverSeen = true;
            lastOffsetTimeNanos = System.nanoTime();
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Accessibility service helpers — LauncherStateService integration
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Returns {@code true} when the accessibility service is connected, its
     * last update is fresh (within 5 seconds), AND it reports the app drawer
     * as open.
     *
     * <p>Used in three places:
     * <ol>
     *   <li>{@link #tap} direct-tap fallback — suppresses launches when the
     *       drawer is open over the wallpaper (fixes issue #10).</li>
     *   <li>{@link #onWallpaperTapCommand} — belt-and-suspenders guard for the
     *       command path (One UI's drawer can be open even when a command fires
     *       if the zoom signal was missed).</li>
     *   <li>{@link #commitPageSwipe} — prevents drawer page swipes from
     *       incrementing the home-screen dead-reckoning counter.</li>
     * </ol>
     *
     * <p>All reads are on the GL thread (GestureDetector callbacks, Gdx.app
     * postRunnable).  {@link LauncherStateService.LauncherState} fields are
     * {@code volatile} so no explicit synchronization is needed.
     *
     * @return true if a fresh a11y report says the drawer is open.
     */
    private boolean isA11yDrawerOpenFresh() {
        if (!LauncherStateService.LauncherState.serviceConnected) return false;
        long ageNs = System.nanoTime() - LauncherStateService.LauncherState.updatedNanos;
        if (ageNs > 5_000_000_000L) return false; // stale → fall through
        return LauncherStateService.LauncherState.drawerOpen;
    }

    public boolean isOverlayInteractive() {
        if (!isSphereFeatureEnabled()) return false;
        if (isPreviewMode) return false;
        if (pageVisibility < 0.5f) return false;
        if (returnAnim < 0.5f) return false;
        if (wallpaperZoom > 0.20f) return false;
        if (isA11yDrawerOpenFresh()) return false;
        if (LauncherStateService.LauncherState.drawerOpen) return false;
        if (LauncherStateService.LauncherState.systemUiVisible &&
                (System.nanoTime() - LauncherStateService.LauncherState.updatedNanos) < 3_000_000_000L) {
            return false;
        }
        return true;
    }

    /**
     * Triggers a 3D raycast and app launch for quick taps originating from TouchOverlayView.
     *
     * @param x Screen-relative X coordinate in pixels
     * @param y Screen-relative Y coordinate in pixels
     * @return true if overlay is interactive and tap was posted, false otherwise
     */
    public boolean performTapLaunch(float x, float y) {
        Log.d(TAG, "performTapLaunch called at raw (" + x + ", " + y + ")");
        if (!isSphereFeatureEnabled()) {
            return false;
        }
        if (!isOverlayInteractive()) {
            Log.d(TAG, "performTapLaunch: isOverlayInteractive returned false (pageVis=" + pageVisibility + ", returnAnim=" + returnAnim + ", zoom=" + wallpaperZoom + ")");
            return false;
        }
        if (Gdx.app != null) {
            final float fx = x;
            final float fy = y;
            Gdx.app.postRunnable(() -> {
                if (!isSphereFeatureEnabled()) {
                    return;
                }
                if (isA11yDrawerOpenFresh()) {
                    Log.d(TAG, "performTapLaunch: suppressed by a11y drawer open");
                    return;
                }
                boolean launched = raycastAndLaunch(fx, fy);
                Log.d(TAG, "performTapLaunch: raycastAndLaunch result=" + launched + " for raw (" + fx + ", " + fy + ")");
            });
            return true;
        }
        return false;
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Launch Logic — shared by command path and preview tap path
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Raycasts from the camera through screen point (x, y) and launches the
     * closest intersected app icon, if any.
     *
     * <p>Must be called on the GL thread — it reads {@link #camera},
     * {@link #appNodes}, {@link #nodePositions}, and {@link #sphereRotation}
     * which are all GL-thread-owned.
     *
     * <p>The debounce guard ({@link #LAUNCH_DEBOUNCE_MS}) prevents double-fires
     * that could theoretically occur if the same tap triggers both this method
     * (via {@link #onWallpaperTapCommand}) and the preview GestureDetector path.
     *
     * @param x  Screen-space X coordinate (pixels, origin top-left)
     * @param y  Screen-space Y coordinate (pixels, origin top-left)
     * @return   {@code true} if an app was launched, {@code false} otherwise
     */
    private boolean raycastAndLaunch(float x, float y) {
        if (!isSphereFeatureEnabled()) return false;
        if (appNodes == null || appNodes.isEmpty()) return false;

        // ─── Ignore taps when sphere is mostly invisible ──────────────
        // The sphere fully fades to 0 on non-active pages; tapping through
        // it would silently launch apps the user cannot see.
        if (pageVisibility < 0.5f) return false;

        // ─── Debounce: ignore rapid double-fire within 500 ms ─────────
        long now = System.currentTimeMillis();
        if (now - lastLaunchTime < LAUNCH_DEBOUNCE_MS) return false;

        // ─── Guard: launch animation already in flight ─────────────────
        // Prevents stacking animations or double-launching while the icon
        // is already animating out.
        if (launchingNodeIdx >= 0) return false;

        // ─── Cast a pick ray from camera through screen point ─────────
        // camera.getPickRay expects screen coordinates with origin top-left.
        // GestureDetector and wallpaper tap commands both provide surface-
        // relative pixels with the same origin, so no conversion is needed.
        Ray pickRay = camera.getPickRay(x, y);

        int closestIdx = -1;
        float closestDist = Float.MAX_VALUE;

        // ─── Test intersection with each app node ──────────────────────
        // Each node is treated as a sphere with radius = effectiveIconSize * 0.6f
        // (slightly larger than the visual for forgiving tap targets).
        // effectiveIconSize keeps the hit radius proportional to the actual
        // rendered icon size when the screen-width cap is active.
        float hitRadius = effectiveIconSize * 0.6f;

        for (int i = 0; i < appNodes.size(); i++) {
            Vector3 rotatedPos = getRotatedPosition(i);

            if (inverseSphere) {
                float forwardDot = SphereMath.computeForwardDot(
                        rotatedPos.x, rotatedPos.y, rotatedPos.z,
                        camera.direction.x, camera.direction.y, camera.direction.z,
                        effectiveRadius);
                if (!SphereMath.isInverseIconVisible(forwardDot)) {
                    continue;
                }
            }

            if (Intersector.intersectRaySphere(pickRay, rotatedPos, hitRadius, tmpVec)) {
                // Squared distance avoids sqrt per node.
                float dist = pickRay.origin.dst2(tmpVec);
                if (dist < closestDist) {
                    closestDist = dist;
                    closestIdx = i;
                }
            }
        }

        // ─── Start launch animation for the tapped app ────────────────
        if (closestIdx >= 0) {
            if (!isPreviewMode) {
                android.view.View targetView = null;
                if (context instanceof android.app.Activity) {
                    targetView = ((android.app.Activity) context).findViewById(android.R.id.content);
                } else if (context instanceof MyWallpaperService) {
                    targetView = ((MyWallpaperService) context).getOverlayView();
                }
                HapticHelper.tickIconHit(targetView, context);
            }
            AppFetcher.AppNode tappedNode = appNodes.get(closestIdx);
            Log.i(TAG, "Starting launch animation for: " + tappedNode.appName
                    + " (" + tappedNode.packageName + ")");

            lastLaunchTime = now;

            // Begin in-sphere animation — actual startActivity fires when
            // launchAnim reaches 1.0 (after LAUNCH_ANIM_DURATION seconds).
            launchingNodeIdx = closestIdx;
            launchAnim = 0f;
            pendingLaunchPkg = tappedNode.packageName;

            return true;
        }

        return false;
    }

    /**
     * Called from {@code MyWallpaperService.AuraOrbitEngine.onCommand} when
     * the launcher sends an {@code android.wallpaper.tap} command.
     *
     * <p>Launchers send {@code android.wallpaper.tap} exclusively for taps on
     * empty workspace — taps consumed by the app drawer, icon grid, widgets,
     * or the search bar never produce this command.  Gating launching on this
     * command therefore prevents the sphere from launching apps when the user
     * taps on drawer UI layered over the wallpaper.
     *
     * <p><b>Preview mode isolation (One UI bug fix):</b> Samsung One UI's
     * wallpaper-preview screen sends {@code android.wallpaper.tap} on EVERY
     * finger-up, including at the end of rotation drags.  More critically, the
     * WallpaperService creates multiple Engine instances that share this single
     * SphereEngine application listener — if a preview command were allowed to
     * set {@link #launcherSendsCommands} to {@code true}, the home engine would
     * see that flag and suppress the direct-tap fallback, even though One UI's
     * home launcher never sends these commands.  The fix: ignore this method
     * entirely when {@link #isPreviewMode} is {@code true}.  Preview launching
     * is handled exclusively by the GestureDetector tap() path, which correctly
     * distinguishes taps from drag releases.
     *
     * <p>The command arrives on the Android main thread; the raycast must run
     * on the libGDX GL thread.  {@code Gdx.app.postRunnable} performs that
     * marshal safely.
     *
     * <p>Coordinate spaces: the command x/y are surface-relative pixels with
     * top-left origin, identical to the coordinates that GestureDetector passes
     * to {@code tap()} — both are directly suitable for
     * {@code camera.getPickRay(x, y)}.
     *
     * @param x  Surface-relative X coordinate in pixels (top-left origin)
     * @param y  Surface-relative Y coordinate in pixels (top-left origin)
     */
    public void onWallpaperTapCommand(int x, int y) {
        if (!isSphereFeatureEnabled()) {
            return;
        }
        // ─── Preview isolation: ignore commands from the preview engine ───
        // One UI fires android.wallpaper.tap on every finger-up in preview,
        // including releases of rotation drags.  More critically, allowing a
        // preview command to set launcherSendsCommands=true would permanently
        // suppress the direct-tap fallback on the home screen, where One UI
        // home NEVER sends these commands (see class-level javadoc).
        if (isPreviewMode) {
            Log.d(TAG, "onWallpaperTapCommand: ignored in preview mode (One UI fires on every finger-up)");
            return;
        }

        // ─── Proof of command support: mark this launcher as command-capable ──
        // The very first home-screen command proves this launcher sends
        // android.wallpaper.tap.  Flip the flag now (on the main thread, before
        // posting) so that if the GestureDetector tap() fires on the GL thread
        // before the runnable runs, it sees launcherSendsCommands == true and
        // suppresses itself.  volatile write — visible to GL thread immediately.
        launcherSendsCommands = true;

        // Marshal from main thread to GL thread for raycast safety.
        // Also pass a snapshot of the a11y drawer-open flag so the GL thread
        // can apply the same guard even for command-path launchers (belt-and-
        // suspenders: on One UI the drawer can be open when this fires).
        final float fx = x;
        final float fy = y;
        Gdx.app.postRunnable(() -> {
            if (!isSphereFeatureEnabled()) {
                return;
            }
            // Safety guard: if the accessibility service says the drawer is
            // open (fresh), suppress this tap to avoid launching through overlay.
            if (isA11yDrawerOpenFresh()) {
                Log.d(TAG, "onWallpaperTapCommand: suppressed — a11y reports drawer open");
                return;
            }
            raycastAndLaunch(fx, fy);
        });
    }

    /**
     * Called from {@code MyWallpaperService.AuraOrbitEngine.onZoomChanged} when
     * the launcher zooms the wallpaper surface.
     *
     * <p>On Samsung One UI, the launcher zooms the wallpaper out ({@code zoom → 1})
     * whenever the user leaves the plain home screen view — opening the app drawer,
     * recents, or widget edit mode.  This is the only reliable "not home" signal
     * available on One UI because it never sends {@code android.wallpaper.tap}
     * commands.
     *
     * <p>The value is clamped to [0, 1].  0 = home screen (fully visible);
     * 1 = fully zoomed out (drawer or other overlay is open).
     *
     * <p>Reads occur on the GL thread (in tap()); writes occur on the main
     * thread (forwarded from {@code AuraOrbitEngine.onZoomChanged}).
     * The field is {@code volatile} for safe cross-thread visibility.
     *
     * @param zoom Raw zoom value from {@code WallpaperService.Engine.onZoomChanged}
     */
    public void onWallpaperZoom(float zoom) {
        // Clamp to [0, 1] in case a launcher sends out-of-range values.
        wallpaperZoom = Math.max(0f, Math.min(1f, zoom));
    }

    /**
     * Called from MyWallpaperService when wallpaper visibility changes.
     * When not visible, we skip the render loop entirely.
     *
     * Fix 1c: gesture state must not survive visibility edges.  A two-finger
     * drag that was in progress when the wallpaper became invisible will never
     * receive a touchCancelled or pinchStop on some devices (the events are
     * swallowed by the system).  Clearing here prevents pinchActive from
     * getting stuck true across a visibility change.
     *
     * Zoom lifecycle hardening: wallpaperZoom is reset to 0 when the wallpaper
     * becomes visible again.  On One UI, lock-screen/recents transitions leave
     * wallpaperZoom at 1.0; without this reset the direct-tap fallback would be
     * suppressed indefinitely (wallpaperZoom > 0.4f) until the launcher happens
     * to send another onZoomChanged(0) call, which it may never do on resume.
     */
    public void setVisible(boolean visible) {
        this.isVisible = visible;
        if (!visible) {
            // Forcefully hide the touch overlay when wallpaper becomes invisible (e.g. entering an app).
            // Since render() pauses, it won't update the overlay, leaving a dead zone if we don't clear it here.
            if (LauncherStateService.LauncherState.serviceConnected) {
                LauncherStateService.updateOverlayState(false, 0);
                lastOverlayInteractive = false;
            }

            // Gesture state must not survive across visibility edges (Fix 1c).
            pinchActive = false;
            userInteracting = false;
            // Revert state must not survive visibility edges — if the wallpaper
            // goes invisible mid-revert (e.g. lock screen), cancel cleanly.
            revertActive = false;
            revertTimer = 0f;
            gestureSnapshotValid = false;

            // ─── Abort any in-flight launch animation (QA finding) ─────────
            // If the wallpaper loses visibility mid-launch-animation, render()
            // stops advancing it and the deferred startActivity would otherwise
            // fire at an arbitrary future visibility regain — a surprise app
            // launch minutes later. Drop the pending launch entirely; the user
            // can simply tap again.
            if (launchingNodeIdx >= 0) {
                launchingNodeIdx = -1;
                launchAnim = 0f;
                pendingLaunchPkg = null;
                Log.d(TAG, "setVisible(false): aborted in-flight launch animation");
            }
        } else {
            // Zoom lifecycle hardening: reset stale zoom from lock/recents transitions.
            // The launcher will re-send the correct value if still zoomed; until then
            // assume home-screen view (zoom = 0) so direct-tap works immediately.
            wallpaperZoom = 0f;

            // ─── Re-anchor dead-reckoning page counter on every visibility regain ──
            // Every return to the home screen (from lock, recents, or any app) is a
            // natural synchronisation point.  By resetting inferredPage to activePage
            // here we bound drift to at most one home-screen session: any missed or
            // extra page count can only misbehave until the user opens any app or
            // locks the phone — after that the counter resets.  On offset-silent
            // launchers this means the sphere always greets you on whatever page you
            // return to, and hides when you swipe ≥1 page away within that session.
            // On offset-reporting launchers (Pixel Launcher, etc.) this field is
            // unused — the assignment is harmless.
            if (!LauncherStateService.LauncherState.serviceConnected) {
                int targetActivePage = activePage;

                inferredPage = targetActivePage;
                Log.d(TAG, "setVisible: re-anchored inferredPage=" + inferredPage
                        + " (activePage=" + targetActivePage + ")");
            } else {
                Log.d(TAG, "setVisible: skipped re-anchor, relying on LauncherStateService");
            }

            // ─── Return animation: sphere fades/scales back in after a launch ──
            // If a launch was the reason the wallpaper became invisible, arm the
            // sphere-return animation (starts from 0.85 scale + alpha 0, grows to 1).
            // Normal resume (e.g. lock screen) has returnAnimPending = false, so
            // returnAnim stays at 1 and the sphere appears at full visibility.
            if (returnAnimPending) {
                returnAnim = 0f;
                returnAnimPending = false;
                Log.d(TAG, "setVisible: return animation armed");
            }

            // Force immediate spin resume when the sphere becomes visible
            idleTimer = IDLE_DELAY;
            idleBlend = 1f;
        }
        updateTiltSensorRegistration();
    }

    private void updateCameraForCurrentMode(float vpW, float vpH) {
        if (camera == null) return;
        camera.fieldOfView = SphereMath.getFovDegrees(inverseSphere);
        if (inverseSphere) {
            sphereScale = 1.0f;
            baseCamPos.set(0f, 0f, 0f);
            camera.far = Math.max(100f, sphereRadius * 2f + 10f);
        } else {
            float[] dxDyScale = new float[3];
            getActivePositionAndScale(dxDyScale);
            float dx = dxDyScale[0];
            float dy = dxDyScale[1];
            float scale = dxDyScale[2];
            sphereScale = scale;
            float camDist = computeCameraDistance(vpW, vpH) / scale;
            baseCamPos.set(-dx, -dy, camDist);
            camera.far = 100f;
        }
        applyTiltToCamera();
    }

    private void updateTiltCamera(float delta) {
        if (!tiltToLookEnabled || !sensorRegistered || !hasTiltBaseline) {
            return;
        }
        if (userInteracting) {
            // Re-anchor neutral posture while user is actively dragging
            tiltBaselineQuat.slerp(rawSensorQuat, Math.min(1f, delta * 2.0f));
            return;
        }
        if (revertActive || launchingNodeIdx >= 0) {
            return;
        }
        if (Math.abs(tiltSpinX) > 0.001f || Math.abs(tiltSpinY) > 0.001f) {
            float dragSign = SphereMath.getDragRotationSign(inverseSphere);
            float maxRadPerSec = SphereMath.TILT_MAX_SPIN_RAD_PER_SEC * rotationSpeedFactor;
            float degY = (float) Math.toDegrees(tiltSpinY * maxRadPerSec * delta * dragSign);
            float degX = (float) Math.toDegrees(-tiltSpinX * maxRadPerSec * delta * dragSign);

            if (Math.abs(degY) > 1e-4f) {
                tmpQuat.setFromAxis(Vector3.Y, degY);
                sphereRotation.mulLeft(tmpQuat);
            }
            if (Math.abs(degX) > 1e-4f) {
                tmpQuat.setFromAxis(Vector3.X, degX);
                sphereRotation.mulLeft(tmpQuat);
            }
            // Suppress idle auto-spin while actively tilting so it spins only in the tilted direction
            idleTimer = 0f;
            idleBlend = 0f;
        }
    }

    private void applyTiltToCamera() {
        if (camera == null) return;
        if (inverseSphere) {
            camera.position.set(0f, 0f, 0f);
            camera.direction.set(0f, 0f, -1f);
            camera.up.set(0f, 1f, 0f);
        } else {
            camera.position.set(baseCamPos.x, baseCamPos.y, baseCamPos.z);
            camera.up.set(0f, 1f, 0f);
            camera.lookAt(baseCamPos.x, baseCamPos.y, 0f);
        }
        camera.update();
    }

    private void updateTiltSensorRegistration() {
        boolean shouldListen = tiltToLookEnabled && isVisible && isSphereFeatureEnabled();
        if (shouldListen && !sensorRegistered) {
            if (sensorManager == null) {
                sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
                if (sensorManager != null) {
                    rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                }
            }
            if (sensorManager != null && rotationSensor != null) {
                hasTiltBaseline = false;
                tiltSpinX = 0f;
                tiltSpinY = 0f;
                sensorRegistered = sensorManager.registerListener(
                        tiltSensorListener, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
            }
        } else if (!shouldListen && sensorRegistered) {
            if (sensorManager != null) {
                sensorManager.unregisterListener(tiltSensorListener);
            }
            sensorRegistered = false;
            hasTiltBaseline = false;
            tiltSpinX = 0f;
            tiltSpinY = 0f;
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  ApplicationListener — Lifecycle methods
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public void resize(int width, int height) {
        // Update camera viewport when screen dimensions change
        // (e.g., orientation change, though wallpapers usually stay portrait)
        if (camera != null) {
            camera.viewportWidth = width;
            camera.viewportHeight = height;
            // Recompute the camera Z distance with the new aspect ratio.
            // In portrait (narrow), the horizontal half-fov is the binding cone;
            // after an orientation change the binding dimension may flip, so we
            // always recalculate to keep the sphere+icons inside the screen.
            if (width > 0 && height > 0) {
                updateCameraForCurrentMode(width, height);
            } else {
                camera.update();
            }
        }

        Log.i(TAG, "Resized to " + width + "x" + height);
    }

    @Override
    public void pause() {
        // Live wallpaper is going to background — reduce state.
        // Fix 1c: clear gesture state so pinchActive cannot survive a pause/resume
        // cycle (the paired finger-up events are dropped when the window loses focus).
        pinchActive = false;
        userInteracting = false;
        if (sensorRegistered && sensorManager != null) {
            sensorManager.unregisterListener(tiltSensorListener);
            sensorRegistered = false;
            hasTiltBaseline = false;
        }
        Log.d(TAG, "Paused");
    }

    @Override
    public void resume() {
        // Live wallpaper returning to foreground — rebuild if settings changed.
        // The snapshot deduplication in applyConfig() makes this a no-op when
        // nothing has changed, so it is safe to call on every resume.
        Log.d(TAG, "Resumed");
        Gdx.app.postRunnable(this::applyConfig);
    }

    @Override
    public void dispose() {
        Log.i(TAG, "Disposing SphereEngine...");
        if (sensorRegistered && sensorManager != null) {
            sensorManager.unregisterListener(tiltSensorListener);
            sensorRegistered = false;
        }

        // ─── Unregister preference listener ────────────────────────────
        // Must be unregistered explicitly — SharedPreferences.WeakHashMap will
        // eventually GC the entry, but we want deterministic unregistration
        // and the field keeps the listener alive until dispose().
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (prefListener != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
            prefListener = null;
        }

        // ─── Dispose rendering systems ──────────────────────────────────
        if (spriteBatch != null) spriteBatch.dispose();
        if (decalBatch != null) decalBatch.dispose();
        if (modelBatch != null) modelBatch.dispose();

        // ─── Dispose textures ───────────────────────────────────────────
        if (backgroundTexture != null) backgroundTexture.dispose();
        if (gradientTexture != null) gradientTexture.dispose();

        // Dispose all app icon textures
        if (appNodes != null) {
            for (AppFetcher.AppNode node : appNodes) {
                if (node.iconTexture != null) {
                    node.iconTexture.dispose();
                }
            }
        }

        // ─── Dispose group models ───────────────────────────────────────
        if (groupModels != null) {
            for (Model model : groupModels) {
                model.dispose();
            }
        }

        // ─── Dispose hint font ──────────────────────────────────────────
        if (hintFont != null) hintFont.dispose();

        Log.i(TAG, "SphereEngine disposed");
    }

    @Override
    public void iconDropped(int x, int y) {
        // Required by AndroidWallpaperListener but not used
    }
}
