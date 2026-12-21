package com.pdd.task;

import android.app.Activity;
import android.app.Application;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * LibXposed API 102 entry point.
 *
 * Foreground-only background worker. It calls the coin APIs directly and never
 * starts Activities, scans views, injects touches or changes audio.
 */
public class PddTaskModule extends XposedModule {
    private static final String TAG = "PDDCoinTask";
    private static final String MAIN_FRAME =
            "com.xunmeng.pinduoduo.ui.activity.MainFrameActivity";

    private static volatile PddTaskModule self;
    private String processName = "";
    private ClassLoader appCl;
    private boolean installed;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        self = this;
        TaskLog.setModule(this);
        processName = param == null ? "" : String.valueOf(param.getProcessName());
        TaskLog.log("MODULE", "loaded process=" + processName);
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (param == null) return;
        if (!TaskConfig.PKG.equals(param.getPackageName())) return;
        if (!TaskConfig.PKG.equals(processName) && !(TaskConfig.PKG + ":main").equals(processName)) {
            return;
        }
        if (installed) return;
        installed = true;
        self = this;
        TaskLog.setModule(this);
        appCl = param.getClassLoader();
        TaskApi.init(appCl);
        TaskLog.log("MODULE", "packageReady framework=" + safeName() + "/" + safeVersion());

        try {
            installApplicationHook();
        } catch (Throwable t) {
            TaskLog.log("HOOK_FAIL", "Application " + t);
        }
        try {
            installActivityHooks();
        } catch (Throwable t) {
            TaskLog.log("HOOK_FAIL", "Activity " + t);
        }
        try {
            installMainFrameHook();
        } catch (Throwable t) {
            TaskLog.log("HOOK_FAIL", "MainFrame " + t);
        }
        TaskWorker.start();
    }

    private String safeName() {
        try {
            return String.valueOf(getFrameworkName());
        } catch (Throwable t) {
            return "?";
        }
    }

    private String safeVersion() {
        try {
            return String.valueOf(getFrameworkVersion());
        } catch (Throwable t) {
            return "?";
        }
    }

    private void installApplicationHook() throws Exception {
        Method onCreate = Application.class.getDeclaredMethod("onCreate");
        hook(onCreate)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    Object th = chain.getThisObject();
                    if (th instanceof Application) {
                        Application app = (Application) th;
                        Fg.attach(app);
                        TaskLog.attach(app);
                    }
                    return r;
                });
        TaskLog.log("HOOK", "Application.onCreate");
    }

    private void installActivityHooks() throws Exception {
        Method onResume = Activity.class.getDeclaredMethod("onResume");
        hook(onResume)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    Object th = chain.getThisObject();
                    if (th instanceof Activity) Fg.onResumed((Activity) th);
                    return r;
                });
        Method onPause = Activity.class.getDeclaredMethod("onPause");
        hook(onPause)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    try {
                        return chain.proceed();
                    } finally {
                        Object th = chain.getThisObject();
                        if (th instanceof Activity) Fg.onPaused((Activity) th);
                    }
                });
        TaskLog.log("HOOK", "Activity.onResume/onPause");
    }

    private void installMainFrameHook() throws Exception {
        Class<?> c = Class.forName(MAIN_FRAME, false, appCl);
        int n = 0;
        for (Constructor<?> ctor : c.getDeclaredConstructors()) {
            try {
                hook(ctor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            Object th = chain.getThisObject();
                            if (th instanceof Activity) Fg.onResumed((Activity) th);
                            return r;
                        });
                n++;
            } catch (Throwable t) {
                TaskLog.log("HOOK_FAIL", "MainFrame ctor " + t);
            }
        }
        TaskLog.log("HOOK", "MainFrameActivity constructors=" + n);
    }

    static void logi(String msg) {
        PddTaskModule m = self;
        if (m == null) return;
        try {
            m.log(Log.INFO, TAG, TaskLog.trunc(msg, 1800));
        } catch (Throwable ignored) {
        }
    }
}
