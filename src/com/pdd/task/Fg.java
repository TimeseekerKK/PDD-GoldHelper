package com.pdd.task;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.PowerManager;

import java.lang.ref.WeakReference;

/** Tracks whether Pinduoduo currently owns a resumed foreground Activity. */
final class Fg {
    private static volatile WeakReference<Activity> current = new WeakReference<>(null);
    private static volatile boolean attached;

    private Fg() {
    }

    static synchronized void attach(Application app) {
        if (app == null || attached) return;
        attached = true;
        try {
            app.registerActivityLifecycleCallbacks(new Callbacks());
            TaskLog.attach(app);
            TaskLog.log("FG", "activity callbacks attached");
        } catch (Throwable t) {
            attached = false;
            TaskLog.log("FG_ERR", "register callbacks " + t);
        }
    }

    static boolean isAttached() {
        return attached;
    }

    static void onResumed(Activity a) {
        if (a == null) return;
        current = new WeakReference<>(a);
    }

    static void onPaused(Activity a) {
        Activity c = current.get();
        if (a == null || c == null || c == a) {
            current = new WeakReference<>(null);
        }
    }

    static void onDestroyed(Activity a) {
        Activity c = current.get();
        if (a == null || c == null || c == a) {
            current = new WeakReference<>(null);
        }
    }

    static Activity current() {
        Activity a = current.get();
        if (a == null) return null;
        try {
            if (a.isFinishing() || a.isDestroyed()) return null;
        } catch (Throwable ignored) {
        }
        return a;
    }

    static boolean interactive(Activity a) {
        if (a == null) return false;
        try {
            Object svc = a.getSystemService(Context.POWER_SERVICE);
            if (svc instanceof PowerManager) return ((PowerManager) svc).isInteractive();
        } catch (Throwable ignored) {
        }
        return true;
    }

    static boolean isForeground() {
        Activity a = current();
        if (a == null || !interactive(a)) return false;
        if (attached) return true;
        try {
            return a.hasWindowFocus();
        } catch (Throwable t) {
            return false;
        }
    }

    private static final class Callbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        }

        @Override
        public void onActivityStarted(Activity activity) {
        }

        @Override
        public void onActivityResumed(Activity activity) {
            Fg.onResumed(activity);
        }

        @Override
        public void onActivityPaused(Activity activity) {
            Fg.onPaused(activity);
        }

        @Override
        public void onActivityStopped(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            Fg.onDestroyed(activity);
        }
    }
}
