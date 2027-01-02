package com.drivehub.kamera.parking;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import com.drivehub.kamera.BuildConfig;
import com.drivehub.kamera.dev.DevRuntimeLog;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Dev: what the driver saw each time the guide's words changed, the app's screen with the cameras,
 * the path and the space on it. Half size, next to the guide trace, named after the same clock
 * (guide-STAMP-ELAPSEDMS-screen.jpg). Planning thread only, the work is done on its own one.
 *
 * <p>The cameras are separate surfaces that drawing the views would leave out: each is copied, then
 * the window over them. No screencap process: since it was used, every guide ended the app within
 * 5 s (owner, 2027-01-02, malys.86 and 88).
 */
final class GuideScreens {
    private static final String TAG = "GuideScreens";
    static final String SUFFIX = "-screen.jpg";
    static final int KEEP_FILES = 120;
    /** The new words need this long to reach the screen. */
    private static final long DRAWN_MS = 300;
    private static final long COPY_TIMEOUT_MS = 2000;
    /** Why there is no picture: the last reason, for the export. */
    static final String ERROR_FILE = "screen-error.txt";
    /** One line, the build's name first, for each picture under way: what is left here ended the app. */
    static final String PENDING_FILE = "screen-pending.txt";
    /** The app ended this often during a picture: no more of them until the next build. */
    static final int MAX_ENDED = 2;

    /** A surface on the screen and its place in the window. */
    private static final class Part {
        final Surface surface;
        final Rect place;

        Part(Surface surface, Rect place) {
            this.surface = surface;
            this.place = place;
        }
    }

    private interface Copy {
        void request(Bitmap to, PixelCopy.OnPixelCopyFinishedListener done);
    }

    private final View view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean waiting = new AtomicBoolean();
    private ScheduledExecutorService io;
    private File dir;
    private String stamp;
    private long startMs;

    /** view: any one in the window to take. */
    GuideScreens(View view) {
        this.view = view;
    }

    void open(File dir, String stamp, long nowMs) {
        close();
        if (ended(new File(dir, PENDING_FILE), BuildConfig.VERSION_NAME) >= MAX_ENDED) {
            DevRuntimeLog.add("Guide", "no pictures of the screen: the app ended during the last ones");
            return;
        }
        this.dir = dir;
        this.stamp = stamp;
        startMs = nowMs;
        waiting.set(false);
        io = Executors.newSingleThreadScheduledExecutor(job -> new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST);
            job.run();
        }, TAG));
    }

    /** The words changed. One still waiting to be taken shows these as well. */
    void take(long nowMs) {
        if (io == null || !waiting.compareAndSet(false, true))
            return;
        File file = new File(dir, String.format(java.util.Locale.US, "%s%s-%07d%s", GuideTrace.PREFIX, stamp,
                nowMs - startMs + DRAWN_MS, SUFFIX));
        io.schedule(() -> save(file), DRAWN_MS, TimeUnit.MILLISECONDS);
    }

    /** What was asked for is still taken. */
    void close() {
        if (io != null)
            io.shutdown();
        io = null;
    }

    private void save(File file) {
        waiting.set(false);
        File pending = new File(file.getParentFile(), PENDING_FILE);
        try {
            begin(pending, BuildConfig.VERSION_NAME, file.getName());
            Bitmap picture = picture();
            try (FileOutputStream out = new FileOutputStream(file)) {
                picture.compress(Bitmap.CompressFormat.JPEG, 80, out);
            }
            prune(file.getParentFile());
        } catch (Exception | OutOfMemoryError failure) {
            Log.w(TAG, "No picture of the screen", failure);
            DevRuntimeLog.add("Guide", "no picture of the screen: " + failure);
            tell(new File(file.getParentFile(), ERROR_FILE), file.getName() + ": " + failure);
        } finally {
            if (!pending.delete())
                Log.w(TAG, "Cannot delete " + pending);
        }
    }

    /** The window at half size, the surfaces under it included. Any thread but the main one. */
    Bitmap picture() throws Exception {
        List<Part> parts = new ArrayList<>();
        // The views belong to the main thread.
        FutureTask<Activity> look = new FutureTask<>(() -> {
            Activity activity = activity(view.getContext());
            collect(activity.getWindow().getDecorView(), parts);
            return activity;
        });
        main.post(look);
        Activity activity = look.get(COPY_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        View root = activity.getWindow().getDecorView();
        Bitmap all = Bitmap.createBitmap(Math.max(1, root.getWidth() / 2), Math.max(1, root.getHeight() / 2), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(all);
        for (Part part : parts) {
            Rect at = new Rect(part.place.left / 2, part.place.top / 2, part.place.right / 2, part.place.bottom / 2);
            if (at.isEmpty())
                continue;
            Bitmap one = Bitmap.createBitmap(at.width(), at.height(), Bitmap.Config.ARGB_8888);
            // A camera that shows nothing yet, or has just left the screen, stays black.
            try {
                copy(one, (to, done) -> PixelCopy.request(part.surface, to, done, main));
                canvas.drawBitmap(one, at.left, at.top, null);
            } catch (IOException | IllegalArgumentException missing) {
                DevRuntimeLog.add("Guide", "picture without the surface at " + part.place.toShortString() + ": " + missing.getMessage());
            }
        }
        Bitmap window = Bitmap.createBitmap(all.getWidth(), all.getHeight(), Bitmap.Config.ARGB_8888);
        copy(window, (to, done) -> PixelCopy.request(activity.getWindow(), to, done, main));
        canvas.drawBitmap(window, 0, 0, null);
        return all;
    }

    private static void copy(Bitmap to, Copy copy) throws IOException, InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger result = new AtomicInteger();
        copy.request(to, r -> {
            result.set(r);
            done.countDown();
        });
        if (!done.await(COPY_TIMEOUT_MS, TimeUnit.MILLISECONDS))
            throw new IOException("no copy in " + COPY_TIMEOUT_MS + " ms");
        if (result.get() != PixelCopy.SUCCESS)
            throw new IOException("copy error " + result.get());
    }

    private static Activity activity(Context context) {
        while (!(context instanceof Activity) && context instanceof ContextWrapper)
            context = ((ContextWrapper) context).getBaseContext();
        return (Activity) context;
    }

    private static void collect(View at, List<Part> parts) {
        if (at.getVisibility() != View.VISIBLE)
            return;
        if (at instanceof SurfaceView) {
            Surface surface = ((SurfaceView) at).getHolder().getSurface();
            int[] corner = new int[2];
            at.getLocationInWindow(corner);
            if (surface.isValid())
                parts.add(new Part(surface, new Rect(corner[0], corner[1], corner[0] + at.getWidth(), corner[1] + at.getHeight())));
        } else if (at instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) at;
            for (int i = 0; i < group.getChildCount(); i++)
                collect(group.getChildAt(i), parts);
        }
    }

    /** How many pictures in a row this build did not come back from. Another build starts anew. */
    static int ended(File pending, String build) {
        try {
            if (!pending.isFile())
                return 0;
            int count = 0;
            for (String line : Files.readAllLines(pending.toPath()))
                if (line.startsWith(build + " "))
                    count++;
            return count;
        } catch (IOException | RuntimeException failure) {
            return 0;
        }
    }

    static void begin(File pending, String build, String picture) throws IOException {
        try (FileOutputStream out = new FileOutputStream(pending, true)) {
            out.write((build + " " + picture + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void tell(File file, String what) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write((what + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // The runtime log has the reason too.
        }
    }

    private static void prune(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(SUFFIX));
        if (files == null)
            return;
        Arrays.sort(files, Comparator.comparing(File::getName).reversed());
        for (int i = KEEP_FILES; i < files.length; i++)
            if (!files[i].delete())
                Log.w(TAG, "Cannot delete " + files[i]);
    }
}
