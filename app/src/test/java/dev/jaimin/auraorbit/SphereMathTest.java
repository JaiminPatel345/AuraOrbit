package dev.jaimin.auraorbit;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SphereMathTest {

    private static final float EPS = 1e-4f;

    @Test
    public void tiltMasterKillSwitch_disablesEvenWhenSphereEnabled() {
        assertFalse(SphereMath.isTiltToLookEffective(false, true));
        assertFalse(SphereMath.isTiltToLookEffective(false, false));
        assertFalse(SphereMath.isTiltToLookEffective(true, false));
        assertTrue(SphereMath.isTiltToLookEffective(true, true));
    }

    @Test
    public void fovAndDragSign_switchForInverseMode() {
        assertEquals(67f, SphereMath.getFovDegrees(false), EPS);
        assertEquals(118f, SphereMath.getFovDegrees(true), EPS);

        assertEquals(1f, SphereMath.getDragRotationSign(false), EPS);
        assertEquals(-1f, SphereMath.getDragRotationSign(true), EPS);
    }

    @Test
    public void inverseDepthScale_makesEdgesLargerThanCenterWithoutBlowup() {
        float centerApparent = SphereMath.computeInverseDepthScale(1.0f) / 1.0f;
        float edgeApparent = SphereMath.computeInverseDepthScale(0.2f) / 0.2f;
        assertEquals(0.55f, centerApparent, EPS);
        assertEquals(0.95f, edgeApparent, EPS);
        assertTrue(edgeApparent > centerApparent);
    }

    @Test
    public void forwardDotAndCulling_hideIconsBehindOrAtHorizon() {
        float radius = 5f;
        // Dead center in front of camera looking along -Z
        float centerDot = SphereMath.computeForwardDot(0f, 0f, -5f, 0f, 0f, -1f, radius);
        assertEquals(1f, centerDot, EPS);
        assertTrue(SphereMath.isInverseIconVisible(centerDot));
        assertEquals(1f, SphereMath.computeInverseEdgeAlpha(centerDot), EPS);

        // At horizon / behind camera
        float horizonDot = SphereMath.computeForwardDot(5f, 0f, 0f, 0f, 0f, -1f, radius);
        assertEquals(0f, horizonDot, EPS);
        assertFalse(SphereMath.isInverseIconVisible(horizonDot));
        assertEquals(0f, SphereMath.computeInverseEdgeAlpha(horizonDot), EPS);

        float behindDot = SphereMath.computeForwardDot(0f, 0f, 5f, 0f, 0f, -1f, radius);
        assertEquals(-1f, behindDot, EPS);
        assertFalse(SphereMath.isInverseIconVisible(behindDot));
        assertEquals(0f, SphereMath.computeInverseEdgeAlpha(behindDot), EPS);

        // Midpoint of soft edge fade [0.05, 0.25] -> 0.15 gives 0.5 alpha
        assertTrue(SphereMath.isInverseIconVisible(0.15f));
        assertEquals(0.5f, SphereMath.computeInverseEdgeAlpha(0.15f), EPS);

        // Zero radius guard
        assertEquals(0f, SphereMath.computeForwardDot(0f, 0f, -5f, 0f, 0f, -1f, 0f), EPS);
    }

    @Test
    public void tiltSpinRates_returnZeroWithinDeadzone() {
        float[] out = new float[2];
        float half3 = (float) Math.toRadians(3f) * 0.5f;
        float qx = (float) Math.sin(half3);
        float qw = (float) Math.cos(half3);

        SphereMath.computeTiltSpinRates(qx, 0f, 0f, qw, 0f, 0f, 0f, 1f, out);
        assertEquals(0f, out[0], EPS);
        assertEquals(0f, out[1], EPS);
    }

    @Test
    public void tiltSpinRates_produceSignedContinuousRateBeyondDeadzone() {
        float[] out = new float[2];
        // +20 deg pitch (halfway between 5 deg deadzone and 35 deg full tilt -> +0.5)
        float half20 = (float) Math.toRadians(20f) * 0.5f;
        SphereMath.computeTiltSpinRates(
                (float) Math.sin(half20), 0f, 0f, (float) Math.cos(half20),
                0f, 0f, 0f, 1f,
                out);
        assertEquals(0.5f, out[0], 0.01f);
        assertEquals(0f, out[1], EPS);

        // -50 deg bank (saturates at -1.0)
        float halfNeg50 = (float) Math.toRadians(-50f) * 0.5f;
        SphereMath.computeTiltSpinRates(
                0f, (float) Math.sin(halfNeg50), 0f, (float) Math.cos(halfNeg50),
                0f, 0f, 0f, 1f,
                out);
        assertEquals(0f, out[0], EPS);
        assertEquals(-1.0f, out[1], EPS);
    }

    @Test
    public void tiltSpinRates_handleAntipodalBaseline() {
        float[] out = new float[2];
        SphereMath.computeTiltSpinRates(0f, 0f, 0f, -1f, 0f, 0f, 0f, 1f, out);
        assertEquals(0f, out[0], EPS);
        assertEquals(0f, out[1], EPS);
    }

    @Test
    public void sphereFeatureEnabled_respectsWallpaperToggleAndWidgetModes() {
        assertFalse(SphereMath.isSphereFeatureEnabled(false, null, false));
        assertTrue(SphereMath.isSphereFeatureEnabled(false, null, true));
        assertTrue(SphereMath.isSphereFeatureEnabled(true, null, false));
        assertTrue(SphereMath.isSphereFeatureEnabled(true, "Work", false));
        assertTrue(SphereMath.isSphereFeatureEnabled(false, "Work", false));
    }
}
