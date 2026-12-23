package com.pdd.task;

import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local log plus an auto-exported copy under Download/PDD-GoldHelper. */
final class TaskLog {
    private static final long MAX_FILE = 8L * 1024L * 1024L;
    private static final int MAX_LINE = 3000;
    private static final Object LOCK = new Object();
    private static final Pattern LIVE_KEY_FIELD = Pattern.compile(
            "(\"(?:mission_unique_key|missionUniqueKey|unique_key|uniqueKey)\"\\s*:\\s*\")([^\"]*)(\")");

    private static PddTaskModule module;
    private static Application app;
    private static Uri exportUri;
    private static volatile boolean exportDirty;
    private static volatile boolean exportStarted;
    private static File file =
            new File("/data/data/com.xunmeng.pinduoduo/files/pddcoin-task.log");

    private TaskLog() {
    }

    static void setModule(PddTaskModule m) {
        module = m;
    }

    static void attach(Application application) {
        if (application == null) return;
        app = application;
        try {
            file = new File(application.getFilesDir(), "pddcoin-task.log");
        } catch (Throwable ignored) {
        }
        if (exportStarted) return;
        exportStarted = true;
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5000L);
                } catch (InterruptedException e) {
                    break;
                }
                if (!exportDirty) continue;
                exportDirty = false;
                try {
                    export();
                } catch (Throwable ignored) {
                }
            }
        }, "PDDTaskExport");
        t.setDaemon(true);
        t.start();
    }

    private static void export() {
        Application a = app;
        if (a == null || Build.VERSION.SDK_INT < 29) return;
        ContentResolver cr = a.getContentResolver();
        try {
            Uri uri = exportUri;
            if (uri == null) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "pddcoin-task-export.log");
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/PDD-GoldHelper");
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                exportUri = uri;
            }
            if (uri == null) return;
            File src = file;
            if (src == null || !src.exists()) return;
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = cr.openOutputStream(uri, "wt")) {
                if (out == null) return;
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        } catch (Throwable t) {
            try {
                Log.w(TaskConfig.TAG, "export failed: " + t);
            } catch (Throwable ignored) {
            }
        }
    }

    static void log(String tag, String msg) {
        String text = msg == null ? "null" : msg;
        String line = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                + " [" + tag + "] " + trunc(text, MAX_LINE);
        try {
            Log.i(TaskConfig.TAG, "[" + tag + "] " + trunc(text, 1600));
        } catch (Throwable ignored) {
        }
        PddTaskModule m = module;
        if (m != null) {
            try {
                m.log(Log.INFO, TaskConfig.TAG, trunc(line, 1800));
            } catch (Throwable ignored) {
            }
        }
        exportDirty = true;
        synchronized (LOCK) {
            try {
                File parent = file.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                if (file.exists() && file.length() > MAX_FILE) {
                    File old = new File(parent, "pddcoin-task.old.log");
                    if (old.exists()) old.delete();
                    file.renameTo(old);
                }
                try (Writer w = new OutputStreamWriter(
                        new FileOutputStream(file, true), "UTF-8")) {
                    w.write(line);
                    w.write('\n');
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static String maskLiveKey(String key) {
        if (key == null || key.isEmpty()) return "";
        int sep = key.indexOf(':');
        String head = sep >= 0 ? key.substring(0, sep) : key;
        String tail = sep >= 0 ? key.substring(sep) : "";
        String masked = head.length() <= 4
                ? "****"
                : head.substring(0, 2) + "***" + head.substring(head.length() - 2);
        return masked + tail;
    }

    static String redactLiveText(String text) {
        if (text == null || text.isEmpty()) return text;
        Matcher m = LIVE_KEY_FIELD.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String replacement = m.group(1) + maskLiveKey(m.group(2)) + m.group(3);
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String trunc(String s, int max) {
        if (s == null) return "null";
        if (s.length() <= max) return s;
        return s.substring(0, max) + "...(len=" + s.length() + ")";
    }
}
