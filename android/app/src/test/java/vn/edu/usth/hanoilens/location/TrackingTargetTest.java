package vn.edu.usth.hanoilens.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackingTargetTest {

    private static final double LAT = 21.028511;
    private static final double LNG = 105.835536;
    private static final long NOW = 1_000_000L;

    private static TrackingTarget target(int radius, long expiresAt) {
        return new TrackingTarget("dst_van_mieu", "Văn Miếu", LAT, LNG, radius, expiresAt);
    }

    @Test
    public void defaultDurationIsThreeHours() {
        assertEquals(3L * 60 * 60 * 1000, TrackingTarget.DEFAULT_DURATION_MILLIS);
    }

    @Test
    public void tooSmallRadiusIsRaisedToTheMinimum() {
        assertEquals(TrackingTarget.MIN_RADIUS_METERS, target(30, NOW).getRadiusMeters());
        assertEquals(250, target(250, NOW).getRadiusMeters());
    }

    @Test
    public void expiresExactlyAtTheDeadline() {
        TrackingTarget t = target(150, NOW + 1000);
        assertFalse(t.isExpired(NOW));
        assertFalse(t.isExpired(NOW + 999));
        assertTrue(t.isExpired(NOW + 1000));
        assertTrue(t.isExpired(NOW + 5000));
        assertEquals(1000L, t.remainingMillis(NOW));
        assertEquals(0L, t.remainingMillis(NOW + 5000));
    }

    @Test
    public void containsIsTrueInsideAndFalseOutsideTheCircle() {
        TrackingTarget t = target(150, NOW + 1000);
        assertTrue(t.contains(LAT, LNG));
        assertTrue(t.contains(LAT + 0.0005, LNG));   // about 55 m north
        assertFalse(t.contains(LAT + 0.003, LNG));   // about 333 m north
    }

    @Test
    public void distanceMatchesKnownValues() {
        assertEquals(0d, TrackingTarget.distanceMeters(LAT, LNG, LAT, LNG), 0.001);
        // One degree of latitude is about 111.2 km.
        assertEquals(111_195d, TrackingTarget.distanceMeters(LAT, LNG, LAT + 1, LNG), 300d);
    }
}
