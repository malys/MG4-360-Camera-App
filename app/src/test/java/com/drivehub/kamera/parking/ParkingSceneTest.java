package com.drivehub.kamera.parking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.drivehub.kamera.steering.VehicleGeometry;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class ParkingSceneTest {
    private static final double REAR = VehicleGeometry.MG4.lengthMm / 2, HALF_W = VehicleGeometry.MG4.widthMm / 2;

    private static List<double[]> point(double x, double y) {
        return Collections.singletonList(new double[] { x, y });
    }

    @Test public void straightBackTouchesAWallAtItsDistance() {
        assertEquals(800, ParkingScene.contactMm(0, point(0, REAR + 800), 3000), ParkingScene.STEP_MM);
    }

    @Test public void straightBackPassesAPostBesideTheCar() {
        assertTrue(Double.isNaN(ParkingScene.contactMm(0, point(HALF_W + 150, REAR + 500), 3000)));
    }

    @Test public void steeringRightBringsThePostBehindTheRightCornerIntoContact() {
        // Wheels to the right: reversing swings the rear to the right, onto a post 150 mm outside the body line.
        assertTrue(ParkingScene.contactMm(1 / 6000.0, point(HALF_W + 150, REAR + 500), 3000) < 1500);
        // Wheels left: the rear swings away; within 1.5 m nothing touches (further on, the right flank would).
        assertTrue(Double.isNaN(ParkingScene.contactMm(-1 / 6000.0, point(HALF_W + 150, REAR + 500), 1500)));
    }

    @Test public void theFrontCornerSwingingOutIsAContactToo() {
        // Wheels to the right in reverse: the front swings left; a car parked close on the left is hit by the nose.
        double frontY = -VehicleGeometry.MG4.lengthMm / 2 + 200;
        assertTrue(ParkingScene.contactMm(1 / 5000.0, point(-HALF_W - 50, frontY), 3000) < 3000);
        assertTrue(Double.isNaN(ParkingScene.contactMm(0, point(-HALF_W - 50, frontY), 3000)));
    }

    @Test public void aRememberedObstacleStaysWhereItWasWhileTheCarReverses() {
        ParkingScene scene = new ParkingScene();
        scene.sense(point(HALF_W + 300, REAR + 400));
        long t = 1000;
        scene.move(t, 0, 0);
        for (int i = 0; i < 20; i++)
            scene.move(t += 100, 3.6f, 0); // 1 m/s straight back for 2 s
        double[] seen = scene.remembered().get(0);
        assertEquals(2000, scene.travelledMm(), 1);
        assertEquals(HALF_W + 300, seen[0], 1);
        assertEquals(REAR + 400 - 2000, seen[1], 1);
    }

    @Test public void nearDuplicatePointsAreKeptOnce() {
        ParkingScene scene = new ParkingScene();
        scene.sense(point(0, 2600));
        scene.sense(point(10, 2610));
        assertEquals(1, scene.remembered().size());
    }

    @Test public void theContactSaysWhetherTheNoseOrTheRearMeetsTheObstacle() {
        double[] rearHit = ParkingScene.contact(0, point(0, REAR + 800), 3000);
        assertEquals(0, rearHit[3], 0);
        // A post beside the front corner on the outside of the swing: reversing with the wheel
        // turned right swings the nose left into it.
        double frontY = -VehicleGeometry.MG4.lengthMm / 2 + 200;
        double[] noseHit = ParkingScene.contact(1 / 5000.0, point(-HALF_W - 50, frontY), 3000);
        assertEquals(1, noseHit[3], 0);
        assertEquals(-HALF_W - 50, noseHit[1], 0);
        assertNull(ParkingScene.contact(0, point(-HALF_W - 50, frontY), 3000));
    }

    private static final double SWEEP_AXLE = 1400, SWEEP_REAR = 2143;

    @Test public void straightWheelsReverseStraightBack() {
        double[] p = ParkingScene.reverseSweep(0, -918, SWEEP_REAR, SWEEP_AXLE, 3000, 3);
        assertEquals(-918, p[6], 1e-9);
        assertEquals(SWEEP_REAR + 3000, p[7], 1e-9);
    }

    @Test public void theRearAxleCentreRunsOnItsCircle() {
        double k = 1 / 6000.0;
        double[] p = ParkingScene.reverseSweep(k, 0, SWEEP_AXLE, SWEEP_AXLE, 3000, 10);
        for (int i = 0; i <= 10; i++)
            assertEquals(6000, Math.hypot(p[2 * i] - 6000, p[2 * i + 1] - SWEEP_AXLE), 1e-6);
        // Wheels turned right (k > 0): reversing moves the rear back and to the right, like driving forward.
        assertTrue(p[20] > 0);
        assertTrue(p[21] > SWEEP_AXLE + 2500);
    }

    @Test public void leftLockMirrorsRightLock() {
        double[] right = ParkingScene.reverseSweep(1 / 5000.0, 900, SWEEP_REAR, SWEEP_AXLE, 2000, 4);
        double[] left = ParkingScene.reverseSweep(-1 / 5000.0, -900, SWEEP_REAR, SWEEP_AXLE, 2000, 4);
        for (int i = 0; i <= 4; i++) {
            assertEquals(right[2 * i], -left[2 * i], 1e-9);
            assertEquals(right[2 * i + 1], left[2 * i + 1], 1e-9);
        }
    }
}
