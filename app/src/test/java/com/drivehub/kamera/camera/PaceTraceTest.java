package com.drivehub.kamera.camera;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PaceTraceTest {
    @Test public void namesThePaceAndItsTimesWhenItChanged() {
        assertEquals("light", PaceTrace.paces(new int[]{0, 5, 0}, 2000));
        assertEquals("full 6 s + light 4 s", PaceTrace.paces(new int[]{3, 2, 0}, 2000));
    }

    @Test public void tellsHowEachCameraWasTreated() {
        long[] before = new long[24], after = new long[24];
        // Per camera: captured, shown, read, missed, work us, use.
        System.arraycopy(new long[]{100, 100, 100, 7, 1_000_000, 0}, 0, before, 0, 6);
        System.arraycopy(new long[]{400, 250, 250, 7, 2_500_000, 0}, 0, after, 0, 6);
        System.arraycopy(new long[]{300, 150, 300, 0, 3_000_000, 2}, 0, after, 6, 6);
        System.arraycopy(new long[]{300, 0, 0, 0, 30_000, 0}, 0, after, 12, 6);
        System.arraycopy(new long[]{290, 290, 290, 10, 2_900_000, 1}, 0, after, 18, 6);
        assertEquals("fps shown/read/captured L 15/15/30 (5.0 ms), R rec 15/30/30 (10.0 ms), "
                + "F 0/0/30 (0.1 ms), rear main 29/29/29 (10.0 ms, 10 missed)", PaceTrace.cameras(before, after, 10));
        assertEquals("fps shown/read/captured L off, R off, F off, rear off", PaceTrace.cameras(after, after, 10));
    }
}
