package com.drivehub.kamera.parking;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;
import com.drivehub.kamera.R;
import com.drivehub.kamera.helper.vehiclesensors.VehicleSpeedReader;
import com.drivehub.kamera.settings.UiPrefs;
import com.drivehub.kamera.steering.SteeringModel;
import com.drivehub.kamera.steering.SteeringSnapshot;
import com.drivehub.kamera.steering.VehicleGeometry;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Reversing aids over the 2D top view, in R only: the corridor the rear corners sweep at the
 * current wheel angle (green, red once it meets an obstacle, with a stop bar and the distance
 * left), a mark every metre, the outer front corner's swing, and the PDC obstacles remembered
 * since R was engaged. When the nose is what meets the obstacle first, the obstacle is ringed
 * and the distance the car can still reverse is written next to it.
 *
 * <p>Drawing only: it never takes a touch, so the 2D view's gestures go through it. The obstacle
 * memory is moved by dead reckoning from speed and steering ({@link ParkingScene}).
 */
public final class ReversingAidsView extends View {
    private static final VehicleGeometry CAR = VehicleGeometry.MG4;
    private static final com.drivehub.kamera.rivela.CarFrame BODY =
            new com.drivehub.kamera.rivela.CarFrame(0, 0, CAR.lengthMm, CAR.widthMm);
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF3B30, ORANGE = 0xFFFF9F0A, GREY = 0xFFB0B8C2;
    private static final int SEGMENTS = 24;

    /** Ground the 2D view shows now, {width mm, height mm, centre x mm, centre y mm}, or null. */
    private final Supplier<float[]> span;
    private final ParkingScene scene = new ParkingScene();
    private final SteeringModel steeringModel = new SteeringModel();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private volatile SteeringSnapshot wheel = SteeringSnapshot.EMPTY;
    private boolean enabled, wasReverse;

    public ReversingAidsView(Context context, Supplier<float[]> span) {
        super(context);
        this.span = span;
        d = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(18 * d);
    }

    /** The 2D view is shown (not 3D) and the Dev switch is on. */
    public void setAvailable(boolean available) {
        enabled = available && UiPrefs.isDevReversingAidsEnabled(UiPrefs.getPrefs(getContext()));
        setVisibility(enabled ? VISIBLE : GONE);
    }

    public void setSteering(SteeringSnapshot value) {
        wheel = value;
        if (enabled && reverse())
            postInvalidate();
    }

    /** Main thread, from the PDC reader: moves the memory in R and adds what the sensors see. */
    public void setPdcSnapshot(PdcSnapshot s) {
        boolean r = enabled && reverse();
        if (r && !wasReverse)
            scene.reset();
        wasReverse = r;
        if (!r)
            return;
        long now = SystemClock.elapsedRealtime();
        scene.move(now, VehicleSpeedReader.readSpeedKmhOrNaN(), steeringDegrees(now), true);
        scene.sense(ParkingScene.pdcPoints(s.spatialLevels(), s.closestCm, false));
        scene.sense(ParkingScene.pdcPoints(s.frontSpatialLevels(), s.frontClosestCm, true));
        invalidate();
    }

    /** R engaged, read the way the guidelines read it. */
    static boolean reverse() {
        com.drivehub.kamera.steering.GearSnapshot g = com.drivehub.kamera.signal.SignalService.guidanceGear();
        return g.gear == 2 || g.gear == 0 && com.drivehub.kamera.signal.SignalService.isReverseActive();
    }

    private float steeringDegrees(long now) {
        SteeringSnapshot w = wheel;
        return w.fresh(now) ? w.rawDegrees : Float.NaN;
    }

    private float px(double x, float[] s) {
        return (float) ((0.5 + (x - s[2]) / s[0]) * getWidth());
    }

    private float py(double y, float[] s) {
        return (float) ((0.5 + (y - s[3]) / s[1]) * getHeight());
    }

    @Override protected void onDraw(Canvas canvas) {
        float[] s = span.get();
        if (!enabled || s == null || !reverse())
            return;
        List<double[]> obstacles = scene.remembered();
        fill.setColor(GREY);
        for (double[] p : obstacles)
            canvas.drawCircle(px(p[0], s), py(p[1], s), 3 * d, fill);
        SteeringModel.Solution pose = steeringModel.solve(steeringDegrees(SystemClock.elapsedRealtime()));
        // No wheel angle, no path: drawing a straight one would be a guess.
        if (!pose.valid)
            return;
        double k = pose.curvaturePerMm, travel = ParkingScene.PATH_MM;
        double rear = BODY.rear(), half = CAR.widthMm / 2, axle = CAR.rearAxleY(0);
        int n = SEGMENTS;
        double[] l = ParkingScene.reverseSweep(k, -half, rear, axle, travel, n);
        double[] rt = ParkingScene.reverseSweep(k, half, rear, axle, travel, n);
        double[] touch = ParkingScene.contact(k, obstacles, travel);
        boolean hit = touch != null, nose = hit && touch[3] == 1;
        double contact = hit ? touch[0] : Double.NaN;
        int colour = hit ? RED : GREEN;
        Path corridor = new Path();
        corridor.moveTo(px(l[0], s), py(l[1], s));
        for (int i = 1; i <= n; i++)
            corridor.lineTo(px(l[2 * i], s), py(l[2 * i + 1], s));
        for (int i = n; i >= 0; i--)
            corridor.lineTo(px(rt[2 * i], s), py(rt[2 * i + 1], s));
        corridor.close();
        fill.setColor(colour & 0x33FFFFFF);
        canvas.drawPath(corridor, fill);
        line.setColor(colour);
        line.setStrokeWidth(3 * d);
        for (double[] side : new double[][] { l, rt })
            polyline(canvas, side, s);
        line.setColor(0x99FFFFFF);
        line.setStrokeWidth(1.5f * d);
        for (int m = 1; m * 1000 <= travel; m++) {
            int i = (int) Math.round(n * m * 1000 / travel);
            canvas.drawLine(px(l[2 * i], s), py(l[2 * i + 1], s), px(rt[2 * i], s), py(rt[2 * i + 1], s), line);
        }
        if (k != 0) {
            // The nose swings to the side opposite the turn: its outer front corner's trace, red
            // when that is what meets the obstacle first.
            double[] swing = ParkingScene.reverseSweep(k, k > 0 ? -half : half, BODY.front(), axle, travel, n);
            line.setColor(nose ? RED : ORANGE);
            line.setStrokeWidth((nose ? 4 : 2.5f) * d);
            polyline(canvas, swing, s);
        }
        text.setColor(RED);
        if (nose) {
            line.setColor(RED);
            line.setStrokeWidth(3 * d);
            canvas.drawCircle(px(touch[1], s), py(touch[2], s), 9 * d, line);
            canvas.drawText(getContext().getString(R.string.reversing_aids_nose_contact,
                    String.format(Locale.getDefault(), "%.1f", contact / 1000)), px(touch[1], s), py(touch[2], s) - 14 * d, text);
        } else if (hit) {
            double[] a = ParkingScene.reverseSweep(k, -half, rear, axle, contact, 1);
            double[] b = ParkingScene.reverseSweep(k, half, rear, axle, contact, 1);
            line.setColor(RED);
            line.setStrokeWidth(5 * d);
            canvas.drawLine(px(a[2], s), py(a[3], s), px(b[2], s), py(b[3], s), line);
            canvas.drawText(String.format(Locale.ROOT, "%.1f m", contact / 1000), px((a[2] + b[2]) / 2, s),
                    py((a[3] + b[3]) / 2, s) + 22 * d, text);
        }
        text.setColor(Color.WHITE);
    }

    private void polyline(Canvas canvas, double[] points, float[] s) {
        for (int i = 1; 2 * i + 1 < points.length; i++)
            canvas.drawLine(px(points[2 * i - 2], s), py(points[2 * i - 1], s), px(points[2 * i], s),
                    py(points[2 * i + 1], s), line);
    }
}
