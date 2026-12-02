package dev.jaimin.auraorbit;

/**
 * Pure-Java mathematical and preference-resolution helpers for Inverse Sphere
 * and Tilt-to-Look. Kept free of Android and LibGDX dependencies so all core
 * invariants can be verified in JVM unit tests.
 */
public final class SphereMath {

    public static final String PREF_PERMANENT_SPHERE_ENABLED = "pref_permanent_sphere_enabled";
    public static final String PREF_INVERSE_SPHERE = "pref_inverse_sphere";
    public static final String PREF_TILT_TO_LOOK_GLOBAL = "pref_tilt_to_look_global";
    public static final String PREF_TILT_TO_LOOK_PERMANENT = "pref_tilt_to_look_permanent";

    public static final float NORMAL_FOV_DEGREES = 67f;
    public static final float INVERSE_FOV_DEGREES = 118f;

    public static final float INVERSE_CULL_DOT = 0.05f;
    public static final float INVERSE_FADE_END_DOT = 0.25f;

    public static final float TILT_DEADZONE_DEG = 5f;
    public static final float TILT_FULL_ANGLE_DEG = 35f;
    public static final float TILT_MAX_SPIN_RAD_PER_SEC = 2.4f;

    private SphereMath() {
    }

    /**
     * Returns {@code true} when the 3D sphere subsystem (input, overlay,
     * physics, tilt, icon loading, and raycast launching) should be active.
     * Widgets ({@code activityMode}) and pinned group engines remain active
     * regardless of {@code permanentSphereEnabled}; the regular live
     * wallpaper engine is active only when {@code permanentSphereEnabled} is true.
     */
    public static boolean isSphereFeatureEnabled(
            boolean activityMode,
            String pinnedGroupName,
            boolean permanentSphereEnabled) {
        return activityMode || pinnedGroupName != null || permanentSphereEnabled;
    }

    /**
     * Resolves whether Tilt-to-Look is active for a sphere using master
     * kill-switch semantics: global OFF disables tilt everywhere; global ON
     * defers to the sphere's own toggle.
     */
    public static boolean isTiltToLookEffective(boolean globalMasterEnabled, boolean sphereEnabled) {
        return globalMasterEnabled && sphereEnabled;
    }

    /**
     * Returns the vertical field of view (degrees) for the active mode.
     */
    public static float getFovDegrees(boolean inverseSphere) {
        return inverseSphere ? INVERSE_FOV_DEGREES : NORMAL_FOV_DEGREES;
    }

    /**
     * Returns the drag rotation sign multiplier so that dragging right moves
     * icons right in both normal (outside-in) and inverse (inside-out) modes.
     */
    public static float getDragRotationSign(boolean inverseSphere) {
        return inverseSphere ? -1f : 1f;
    }

    /**
     * Computes normalized dot product between a sphere-surface position and the
     * camera forward direction. In Inverse mode, +1 means dead center in front
     * of the camera, 0 is the 90-degree horizon, and negative values are behind.
     */
    public static float computeForwardDot(
            float posX, float posY, float posZ,
            float dirX, float dirY, float dirZ,
            float radius) {
        if (radius <= 0f) {
            return 0f;
        }
        return (posX * dirX + posY * dirY + posZ * dirZ) / radius;
    }

    /**
     * Returns true if an icon at the given forward dot should be rendered and
     * eligible for raycast tapping in Inverse Sphere mode.
     */
    public static boolean isInverseIconVisible(float forwardDot) {
        return forwardDot > INVERSE_CULL_DOT;
    }

    /**
     * Computes smooth horizon alpha fade for Inverse Sphere icons near the
     * 90-degree edge so icons do not pop in or out abruptly.
     */
    public static float computeInverseEdgeAlpha(float forwardDot) {
        if (forwardDot <= INVERSE_CULL_DOT) {
            return 0f;
        }
        if (forwardDot >= INVERSE_FADE_END_DOT) {
            return 1f;
        }
        return (forwardDot - INVERSE_CULL_DOT) / (INVERSE_FADE_END_DOT - INVERSE_CULL_DOT);
    }

    /**
     * Computes world-space decal scale in Inverse Sphere mode so that after
     * perspective division ({@code 1 / forwardDot}), center icons appear
     * smaller/farther (~0.65x) and top/bottom/edge icons appear moderately
     * larger/closer (~1.10x) without blowing up at steep angles.
     */
    public static float computeInverseDepthScale(float forwardDot) {
        float clamped = Math.max(INVERSE_CULL_DOT, Math.min(1f, forwardDot));
        return clamped * (1.05f - 0.50f * clamped);
    }

    /**
     * Computes normalized joystick-style tilt spin rates {@code [spinX, spinY]}
     * in {@code [-1, 1]} from the relative rotation {@code current * conj(baseline)}.
     * Tilting within {@link #TILT_DEADZONE_DEG} returns 0 so slight hand tremor
     * does not drift the sphere; holding a tilt past the deadzone produces a
     * continuous spin rate up to {@link #TILT_FULL_ANGLE_DEG}.
     */
    public static void computeTiltSpinRates(
            float curX, float curY, float curZ, float curW,
            float baseX, float baseY, float baseZ, float baseW,
            float[] outSpinXy) {
        // qDelta = current * conj(baseline)
        float bx = -baseX;
        float by = -baseY;
        float bz = -baseZ;
        float bw = baseW;

        float dx = curW * bx + curX * bw + curY * bz - curZ * by;
        float dy = curW * by - curX * bz + curY * bw + curZ * bx;
        float dz = curW * bz + curX * by - curY * bx + curZ * bw;
        float dw = curW * bw - curX * bx - curY * by - curZ * bz;

        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz + dw * dw);
        if (len < 1e-6f) {
            outSpinXy[0] = 0f;
            outSpinXy[1] = 0f;
            return;
        }
        dx /= len;
        dy /= len;
        dw /= len;

        // Shortest-path hemisphere
        if (dw < 0f) {
            dx = -dx;
            dy = -dy;
        }

        // Axis-angle approximation for X (pitch) and Y (left/right tilt) in degrees
        float pitchDeg = (float) Math.toDegrees(2.0 * Math.asin(Math.max(-1f, Math.min(1f, dx))));
        float bankDeg = (float) Math.toDegrees(2.0 * Math.asin(Math.max(-1f, Math.min(1f, dy))));

        outSpinXy[0] = applyTiltDeadzone(pitchDeg, TILT_DEADZONE_DEG, TILT_FULL_ANGLE_DEG);
        outSpinXy[1] = applyTiltDeadzone(bankDeg, TILT_DEADZONE_DEG, TILT_FULL_ANGLE_DEG);
    }

    /**
     * Maps an angle in degrees through a deadzone and saturates at {@code fullDeg},
     * returning a signed value in {@code [-1, 1]}.
     */
    public static float applyTiltDeadzone(float angleDeg, float deadzoneDeg, float fullDeg) {
        float abs = Math.abs(angleDeg);
        if (abs <= deadzoneDeg || fullDeg <= deadzoneDeg) {
            return 0f;
        }
        float norm = Math.min(1f, (abs - deadzoneDeg) / (fullDeg - deadzoneDeg));
        return angleDeg >= 0f ? norm : -norm;
    }
}
