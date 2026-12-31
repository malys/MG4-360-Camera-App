package com.drivehub.kamera.camera;

import android.content.Context;

import com.drivehub.kamera.CameraProbe;
import com.drivehub.kamera.dev.DevRuntimeLog;
import com.drivehub.kamera.dev.SystemPerformanceSampler;

import java.util.Locale;

/**
 * Shows fewer frames while the head unit is busy. Only what is on screen slows down: recordings
 * keep every frame.
 *
 * <p>FULL: every camera frame. LIGHT: the side cameras show every second frame in the top view and
 * the side tiles, and the skipped ones are not even read. LOW: the top view draws every second
 * round of camera images too. The camera shown large never slows down, whichever it is: the driver
 * manoeuvres by it.
 */
public final class DisplayPace {
    static final int FULL = 0, LIGHT = 1, LOW = 2;
    /**
     * Use of all cores together, percent. BUSY is below GuideBudget's 92 so guide vision can resume.
     * With cameras open cars run at 54 to 81 %: slowing down there cost half of the preview frames
     * for about 7 points of CPU.
     */
    static final double BUSY = 90, CALM = 80;
    static final long SAMPLE_MS = 2000;
    /** The performance trace covers five samples: 10 s. */
    private static final int LOG_SAMPLES = 5;
    /** Busy samples in a row before the light pace (6 s), then before the low one (20 s more). */
    static final int BUSY_SAMPLES = 3, LOW_SAMPLES = 10;
    /** Calm samples before speeding up again; doubles each time that brought the load back. */
    static final int CALM_SAMPLES = 3, MAX_CALM_SAMPLES = 12;

    private static volatile int current = FULL;
    private static boolean started;

    private int level = FULL, busy, calm, calmNeeded = CALM_SAMPLES;
    private boolean spedUp;

    /** One reading of the CPU; an unreadable one (NaN) changes nothing. */
    int update(double cpuPercent) {
        if (Double.isNaN(cpuPercent)) return level;
        if (cpuPercent > BUSY) {
            calm = 0;
            if (level < LOW && ++busy >= (level == FULL ? BUSY_SAMPLES : LOW_SAMPLES)) {
                level++;
                busy = 0;
                if (spedUp) calmNeeded = Math.min(MAX_CALM_SAMPLES, calmNeeded * 2);
                spedUp = false;
            }
            return level;
        }
        busy = 0;
        if (cpuPercent >= CALM || level == FULL) {
            calm = 0;
        } else if (++calm >= calmNeeded) {
            level--;
            calm = 0;
            spedUp = true;
        }
        return level;
    }

    /** Least time between two top view frames; 0 draws every round of camera images. */
    static int topViewGapMs(int level) {
        return level == LOW ? 58 : 0;
    }

    /** Between one and two camera periods (33 or 40 ms), so every second frame is shown. */
    static int sideGapMs(int level) {
        return level == FULL ? 0 : 60;
    }

    public static int topViewGapMs() {
        return topViewGapMs(current);
    }

    /** The pace now, for the traces. */
    public static String name() {
        return name(current);
    }

    static synchronized void start(Context context) {
        if (started) return;
        started = true;
        Context app = context.getApplicationContext();
        Thread thread = new Thread(() -> run(app), "DisplayPace");
        thread.setDaemon(true);
        thread.start();
    }

    /** Measures only while a camera is open; each opening starts again at the full pace. */
    private static void run(Context context) {
        SystemPerformanceSampler sampler = null;
        DisplayPace pace = null;
        PaceTrace trace = null;
        int samples = 0;
        while (true) {
            try {
                Thread.sleep(SAMPLE_MS);
                if (CameraProbe.cameraOwnershipSnapshot()[0] == 0) {
                    sampler = null;
                    apply(FULL, Double.NaN);
                    continue;
                }
                if (sampler == null) {
                    sampler = new SystemPerformanceSampler(context);
                    pace = new DisplayPace();
                    trace = new PaceTrace(context);
                    samples = 0;
                }
                double cpu = sampler.cpuPercent();
                trace.sample(cpu, current);
                if (++samples % LOG_SAMPLES == 0) {
                    try {
                        trace.log();
                    } catch (RuntimeException unreadable) {
                        // A trace must never end the pace it describes.
                        DevRuntimeLog.addLoad("Trace failed: " + unreadable);
                    }
                }
                apply(pace.update(cpu), cpu);
            } catch (InterruptedException stop) {
                return;
            } catch (Throwable failure) {
                DevRuntimeLog.add("Performance", "Display pace stopped: " + failure);
                current = FULL;
                try {
                    CameraProbe.setSideGapMs(0);
                } catch (LinkageError noNativeCode) {
                    // Then nothing was slowed down either.
                }
                return;
            }
        }
    }

    private static void apply(int level, double cpu) {
        if (level == current) return;
        CameraProbe.setSideGapMs(sideGapMs(level));
        current = level;
        // With the load readings, where the camera events cannot push it out.
        DevRuntimeLog.addLoad(Double.isNaN(cpu) ? "Pace full: cameras closed" : String.format(Locale.US,
                "Pace %s (CPU %.0f%%): %s", name(level), cpu, effect(level)));
    }

    static String effect(int level) {
        return level == FULL ? "every frame shown"
                : level == LIGHT ? "side cameras at half rate, unless shown large"
                : "side cameras and top view at half rate, the large picture keeps every frame";
    }

    static String name(int level) {
        return level == FULL ? "full" : level == LIGHT ? "light" : "low";
    }
}
