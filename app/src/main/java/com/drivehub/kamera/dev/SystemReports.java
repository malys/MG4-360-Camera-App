package com.drivehub.kamera.dev;

import android.content.Context;
import android.os.DropBoxManager;
import android.util.EventLog;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Dev: what Android itself noted when it ended the app. A native crash or a kill never reaches
 * {@link CrashFile}. Only what names this app is kept. The system user may read both sources.
 */
public final class SystemReports {
    private static final String FILE = "system-reports.txt";
    private static final String[] CRASH_TAGS = { "SYSTEM_TOMBSTONE", "data_app_native_crash", "data_app_crash", "data_app_anr",
            "system_app_native_crash", "system_app_crash", "system_app_anr" };
    private static final String[] EVENT_TAGS = { "am_proc_start", "am_proc_died", "am_kill", "am_crash", "am_anr" };
    private static final int MAX_REPORTS = 12, MAX_EVENTS = 200, MAX_BYTES = 200_000;

    /** A source that cannot be read says so in the file; only writing it can fail. */
    public static void exportTo(Context context, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create " + dir);
        StringBuilder text = new StringBuilder("Android's own notes on ").append(context.getPackageName()).append("\n\n");
        try {
            events(context.getPackageName(), text);
        } catch (IOException | RuntimeException failure) {
            text.append("No process events: ").append(failure).append('\n');
        }
        try {
            crashes(context, text);
        } catch (RuntimeException failure) {
            text.append("No crash reports: ").append(failure).append('\n');
        }
        try (FileOutputStream out = new FileOutputStream(new File(dir, FILE))) {
            out.write(text.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    /** Started, died, killed and why, since the head unit started. */
    private static void events(String app, StringBuilder text) throws IOException {
        int[] tags = Arrays.stream(EVENT_TAGS).mapToInt(EventLog::getTagCode).filter(code -> code > 0).toArray();
        List<EventLog.Event> found = new ArrayList<>();
        EventLog.readEvents(tags, found);
        Deque<String> lines = new ArrayDeque<>();
        for (EventLog.Event event : found) {
            Object data = event.getData();
            String what = data instanceof Object[] ? Arrays.toString((Object[]) data) : String.valueOf(data);
            if (!what.contains(app))
                continue;
            lines.add(new Date(TimeUnit.NANOSECONDS.toMillis(event.getTimeNanos())) + " " + EventLog.getTagName(event.getTag()) + " " + what);
            if (lines.size() > MAX_EVENTS)
                lines.removeFirst();
        }
        text.append("Process events: ").append(lines.size()).append('\n');
        for (String line : lines)
            text.append(line).append('\n');
    }

    /** Kept by Android for some days, across restarts. */
    private static void crashes(Context context, StringBuilder text) {
        DropBoxManager box = context.getSystemService(DropBoxManager.class);
        for (String tag : CRASH_TAGS) {
            Deque<String> reports = new ArrayDeque<>();
            long after = 0;
            DropBoxManager.Entry entry;
            while ((entry = box.getNextEntry(tag, after)) != null) {
                after = entry.getTimeMillis();
                String report = entry.getText(MAX_BYTES);
                entry.close();
                if (report == null || !report.contains(context.getPackageName()))
                    continue;
                reports.add("\n=== " + tag + " " + new Date(after) + "\n" + report + "\n");
                if (reports.size() > MAX_REPORTS)
                    reports.removeFirst();
            }
            text.append('\n').append(tag).append(": ").append(reports.size()).append('\n');
            for (String report : reports)
                text.append(report);
        }
    }

    private SystemReports() {}
}
