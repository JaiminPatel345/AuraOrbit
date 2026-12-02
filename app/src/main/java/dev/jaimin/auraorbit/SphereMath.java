package dev.jaimin.auraorbit;

/**
 * Pure-Java mathematical and preference-resolution helpers for Inverse Sphere
 * and Tilt-to-Look. Kept free of Android and LibGDX dependencies so all core
 * invariants can be verified in JVM unit tests.
 */
public final class SphereMath {

    public static final String PREF_INVERSE_SPHERE = "pref_inverse_sphere";

    public static final float NORMAL_FOV_DEGREES = 67f;
    public static final float INVERSE_FOV_DEGREES = 118f;

    public static final float INVERSE_CULL_DOT = 0.05f;
    public static final float INVERSE_FADE_END_DOT = 0.25f;

    private SphereMath() {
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
}
