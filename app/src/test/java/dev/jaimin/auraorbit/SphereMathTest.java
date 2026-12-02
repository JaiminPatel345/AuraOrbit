package dev.jaimin.auraorbit;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SphereMathTest {

    private static final float EPS = 1e-4f;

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
}
