package com.drivehub.kamera.parking;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The guide's top-view marks leave when the manoeuvre is over: a shift into P, or driving off in D. */
public class GuideEndTest {
    @Test public void shiftIntoParkEndsIt() {
        assertTrue(GuidedParkingView.finished(2, 1, 0, true));
        assertTrue(GuidedParkingView.finished(4, 1, Float.NaN, true));
    }

    @Test public void switchedOnInParkDoesNotEndAtOnce() {
        assertFalse(GuidedParkingView.finished(0, 1, 0, true));
        assertFalse(GuidedParkingView.finished(1, 1, 0, true));
    }

    @Test public void passingThroughParkBeforeTheCarMovedDoesNotEndIt() {
        assertFalse(GuidedParkingView.finished(3, 1, 0, false));
        assertTrue(GuidedParkingView.finished(4, 4, 20, false));
    }

    @Test public void drivingOffInDEndsItButAReprisMoveDoesNot() {
        assertTrue(GuidedParkingView.finished(4, 4, 20, true));
        assertFalse(GuidedParkingView.finished(2, 4, 5, true));
        assertFalse(GuidedParkingView.finished(4, 4, Float.NaN, true));
    }

    @Test public void reverseAndUnreadGearNeverEndIt() {
        assertFalse(GuidedParkingView.finished(4, 2, 30, true));
        assertFalse(GuidedParkingView.finished(2, 0, 30, true));
    }
}
