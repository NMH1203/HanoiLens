package vn.edu.usth.hanoilens.location;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LocationSimulatorRouteTest {

    private static final double LAT = 21.028511;
    private static final double LNG = 105.835536;

    private static double distanceToHeritage(double[] fix) {
        return TrackingTarget.distanceMeters(LAT, LNG, fix[0], fix[1]);
    }

    @Test
    public void routeHasRequestedLengthAndEndsAtTheHeritageCentre() {
        double[][] route = LocationSimulator.buildRoute(LAT, LNG, 900d, 12);
        assertEquals(12, route.length);
        assertEquals(LAT, route[11][0], 1e-9);
        assertEquals(LNG, route[11][1], 1e-9);
    }

    @Test
    public void routeStartsAboutTheRequestedDistanceAway() {
        double[][] route = LocationSimulator.buildRoute(LAT, LNG, 900d, 12);
        assertEquals(900d, distanceToHeritage(route[0]), 10d);
    }

    @Test
    public void routeGetsCloserEveryStep() {
        double[][] route = LocationSimulator.buildRoute(LAT, LNG, 900d, 12);
        for (int i = 1; i < route.length; i++) {
            assertTrue(distanceToHeritage(route[i]) < distanceToHeritage(route[i - 1]));
        }
    }

    @Test
    public void routeStartsOutsideAndEndsInsideTheGeofence() {
        TrackingTarget target = new TrackingTarget("dst_van_mieu", "Văn Miếu", LAT, LNG, 150, Long.MAX_VALUE);
        double[][] route = LocationSimulator.buildRoute(LAT, LNG, 900d, 12);
        assertFalse(target.contains(route[0][0], route[0][1]));
        assertTrue(target.contains(route[route.length - 1][0], route[route.length - 1][1]));
    }

    @Test
    public void tooFewStepsStillGiveAStartAndAnEnd() {
        assertEquals(2, LocationSimulator.buildRoute(LAT, LNG, 900d, 1).length);
    }
}
