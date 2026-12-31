package com.drivehub.kamera.camera;

import android.content.Context;
import android.os.SystemClock;

import com.drivehub.kamera.CameraProbe;
import com.drivehub.kamera.MainActivity;
import com.drivehub.kamera.birdseye.BirdseyeRenderer;
import com.drivehub.kamera.dev.DevRuntimeLog;
import com.drivehub.kamera.dev.ThreadLoad;
import com.drivehub.kamera.helper.vehiclesensors.SystemPropertiesHelper;
import com.drivehub.kamera.helper.vehiclesensors.VehicleSpeedReader;
import com.drivehub.kamera.settings.UiPrefs;

import java.util.Locale;

/**
 * What the pictures and the processor did over the last period, in the diagnostic export: which
 * camera was slowed down, by whom, and in what situation. DisplayPace thread only.
 */
final class PaceTrace {
    private static final String[] CAMERAS = {"L", "R", "F", "rear"};
    /** Values per camera in CameraProbe.cameraPace(). */
    private static final int CAPTURED = 0, SHOWN = 1, READ = 2, MISSED = 3, WORK_US = 4, USE = 5, VALUES = 6;

    private final Context context;
    private final ThreadLoad threads = new ThreadLoad();
    private final int[] levels = new int[3];
    private double sum, peak;
    private int readings;
    private long[] previous = CameraProbe.cameraPace();
    private long previousMs = SystemClock.elapsedRealtime();

    PaceTrace(Context context) {
        this.context = context;
        BirdseyeRenderer.takeTrace(1);
        threads.start();
    }

    /** One CPU reading, and the pace held since the one before. */
    void sample(double cpuPercent, int level) {
        levels[level]++;
        if (Double.isNaN(cpuPercent)) return;
        sum += cpuPercent;
        peak = Math.max(peak, cpuPercent);
        readings++;
    }

    /** Writes the period since the last call and starts the next one. */
    void log() {
        long now = SystemClock.elapsedRealtime();
        double seconds = Math.max(1, now - previousMs) / 1000d;
        long[] cameras = CameraProbe.cameraPace();
        threads.log(readings == 0 ? Double.NaN : sum / readings, peak, "pace " + paces(levels, DisplayPace.SAMPLE_MS));
        DevRuntimeLog.addLoad("  " + gear(SystemPropertiesHelper.getInt("arcsoft.avm.mCurCarGear", 0))
                + ", " + speed(VehicleSpeedReader.readSpeedKmhOrNaN())
                + (MainActivity.isMainVisible() ? ", app on screen" : ", app in background")
                + (UiPrefs.isOemAllowed(UiPrefs.getPrefs(context)) ? ", OEM allowed" : ", OEM closed")
                + "; " + cameras(previous, cameras, seconds) + "; " + BirdseyeRenderer.takeTrace(seconds));
        previous = cameras;
        previousMs = now;
        sum = peak = 0;
        readings = 0;
        java.util.Arrays.fill(levels, 0);
    }

    /** "full", or the time at each pace when it changed. */
    static String paces(int[] samples, long sampleMs) {
        StringBuilder text = new StringBuilder();
        int used = 0;
        for (int level = 0; level < samples.length; level++) {
            if (samples[level] == 0) continue;
            used++;
            if (text.length() > 0) text.append(" + ");
            text.append(DisplayPace.name(level)).append(' ').append(samples[level] * sampleMs / 1000).append(" s");
        }
        return used == 1 ? text.substring(0, text.indexOf(" ")) : text.toString();
    }

    /** Frames per second shown, read and captured by each camera, from two totals. */
    static String cameras(long[] before, long[] after, double seconds) {
        StringBuilder text = new StringBuilder("fps shown/read/captured");
        for (int camera = 0; camera < CAMERAS.length; camera++) {
            text.append(camera == 0 ? " " : ", ").append(CAMERAS[camera]);
            long captured = used(before, after, camera, CAPTURED);
            if (captured == 0) {
                text.append(" off");
                continue;
            }
            long use = after[camera * VALUES + USE], missed = used(before, after, camera, MISSED);
            if ((use & 1) != 0) text.append(" main");
            if ((use & 2) != 0) text.append(" rec");
            text.append(String.format(Locale.US, " %.0f/%.0f/%.0f (%.1f ms",
                    used(before, after, camera, SHOWN) / seconds, used(before, after, camera, READ) / seconds,
                    captured / seconds, used(before, after, camera, WORK_US) / 1000d / captured));
            if (missed > 0) text.append(", ").append(missed).append(" missed");
            text.append(')');
        }
        return text.toString();
    }

    private static long used(long[] before, long[] after, int camera, int value) {
        int i = camera * VALUES + value;
        return Math.max(0, after[i] - before[i]);
    }

    private static String gear(int gear) {
        return gear >= 1 && gear <= 4 ? "gear " + "PRND".charAt(gear - 1) : "gear ?";
    }

    private static String speed(float kmh) {
        return Float.isNaN(kmh) ? "speed ?" : Math.round(kmh) + " km/h";
    }
}
