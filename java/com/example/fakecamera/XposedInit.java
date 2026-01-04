package com.example.fakecamera;

import android.util.Log;
import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Xposed initialization for FakeCamera.
 * Hooks common Camera2 entry points and injects FakeCameraDevice/CameraDeviceProxy
 * to allow apps to receive frames from an RTSP stream via ExoGlBridge.
 */
public class XposedInit implements IXposedHookLoadPackage {
    private static final String TAG = "FakeCameraXposed";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Log.i(TAG, "XposedInit loaded for: " + lpparam.packageName);

            // Hook CameraManager.openCamera(...) where possible to return our proxy
            tryHookCameraManager(lpparam);

            // Additional hooks could be added here (e.g., specific OEM camera APIs)
        } catch (Throwable t) {
            Log.w(TAG, "handleLoadPackage failed", t);
        }
    }

    private void tryHookCameraManager(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> cameraManagerClass = null;
            try {
                cameraManagerClass = lpparam.classLoader.loadClass("android.hardware.camera2.CameraManager");
            } catch (Throwable ignored) {}

            if (cameraManagerClass != null) {
                Log.i(TAG, "Found CameraManager class, attempting to hook openCamera variants");

                // We attempt to hook methods named openCamera using XposedHelpers.findAndHookMethod
                // Our local XposedHelpers stub is minimal; use reflection fallback if needed.
                // First try common signature
                try {
                    XposedHelpers.findAndHookMethod(cameraManagerClass, "openCamera", String.class, android.hardware.camera2.CameraDevice.StateCallback.class, android.os.Handler.class, new de.robv.android.xposed.XC_MethodHook() {
                        protected void beforeHookedMethod(de.robv.android.xposed.XC_MethodHook.MethodHookParam param) throws Throwable {
                            try {
                                handleOpenCameraHook(param);
                            } catch (Throwable t) { Log.w(TAG, "openCamera hook error", t); }
                        }
                    });
                    Log.i(TAG, "Registered hook for openCamera(String, StateCallback, Handler)");
                } catch (Throwable hookErr) {
                    Log.i(TAG, "Hook for openCamera(String,StateCallback,Handler) failed", hookErr);
                }

                // Try executor-variant and any other overloads reflectively
                try {
                    java.lang.reflect.Method[] methods = cameraManagerClass.getMethods();
                    for (java.lang.reflect.Method m : methods) {
                        if (!m.getName().equals("openCamera")) continue;
                        Class<?>[] pts = m.getParameterTypes();
                        Object[] args = new Object[pts.length + 1];
                        for (int i = 0; i < pts.length; ++i) args[i] = pts[i];
                        args[pts.length] = new de.robv.android.xposed.XC_MethodHook() {
                            protected void beforeHookedMethod(de.robv.android.xposed.XC_MethodHook.MethodHookParam param) throws Throwable {
                                try { handleOpenCameraHook(param); } catch (Throwable t) { Log.w(TAG, "openCamera reflective hook error", t); }
                            }
                        };
                        try {
                            XposedHelpers.findAndHookMethod(cameraManagerClass, "openCamera", args);
                            Log.i(TAG, "Registered reflective hook for openCamera with params: " + java.util.Arrays.toString(pts));
                        } catch (Throwable hookErr) {
                            Log.d(TAG, "Reflective hook attempt failed for signature: " + java.util.Arrays.toString(pts), hookErr);
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to enumerate openCamera methods for reflective hooking", t);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "tryHookCameraManager failed", t);
        }
    }

    // Shared implementation used by all openCamera hooks
    private void handleOpenCameraHook(de.robv.android.xposed.XC_MethodHook.MethodHookParam param) {
        try {
            Object manager = param.thisObject;
            String cameraId = null;
            android.hardware.camera2.CameraDevice.StateCallback cb = null;
            android.os.Handler handler = null;

            // Extract args heuristically
            if (param.args != null && param.args.length > 0) {
                for (Object a : param.args) {
                    if (a instanceof String && cameraId == null) cameraId = (String) a;
                    else if (a instanceof android.hardware.camera2.CameraDevice.StateCallback && cb == null) cb = (android.hardware.camera2.CameraDevice.StateCallback) a;
                    else if (a instanceof android.os.Handler && handler == null) handler = (android.os.Handler) a;
                    else if (a instanceof java.util.concurrent.Executor && cb == null) {
                        // Some overloads pass Executor before callback; try to find callback by type in args
                        for (Object b : param.args) if (b instanceof android.hardware.camera2.CameraDevice.StateCallback) { cb = (android.hardware.camera2.CameraDevice.StateCallback) b; break; }
                    }
                }
            }

            // Quick debug log to confirm hook execution in target process
            try {
                Log.d(TAG, "handleOpenCameraHook called: cameraId=" + cameraId
                        + " pid=" + android.os.Process.myPid()
                        + " thread=" + Thread.currentThread().getName()
                        + " loader=" + (manager != null ? manager.getClass().getClassLoader() : this.getClass().getClassLoader()));
            } catch (Throwable ignored) {}

            Context ctx = null;
            try {
                if (manager != null) {
                    try {
                        java.lang.reflect.Field f = manager.getClass().getDeclaredField("mContext");
                        f.setAccessible(true);
                        ctx = (Context) f.get(manager);
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}

            if (ctx == null) ctx = com.example.fakecamera.PreviewActivity.getAppContextFallback();

            String url = "rtmp://192.168.1.33:1935/live/stream";
            try {
                if (ctx != null) {
                    android.content.SharedPreferences p = ctx.getSharedPreferences("fakecamera_prefs", android.content.Context.MODE_PRIVATE);
                    String saved = p.getString("stream_url", null);
                    if (saved != null && !saved.isEmpty()) url = saved;
                }
            } catch (Throwable ignored) {}

            // Normalize URL for emulator testing: host loopback on emulator uses 10.0.2.2
            try {
                String normalized = normalizeUrlForDevice(url);
                if (!normalized.equals(url)) {
                    Log.i(TAG, "Normalized stream URL for emulator: " + url + " -> " + normalized);
                    url = normalized;
                }
            } catch (Throwable ignored) {}

            Log.i(TAG, "handleOpenCameraHook: cameraId=" + cameraId + " using url=" + url + " cb=" + cb + " handler=" + handler);

            try {
                // Prefer to instantiate the in-app CameraDeviceProxy (in package android.hardware.camera2)
                // so the object is assignable to CameraDevice for the callback.
                Object proxy = null;
                try {
                    ClassLoader cl = (manager != null) ? manager.getClass().getClassLoader() : this.getClass().getClassLoader();
                    Class<?> proxyClass = null;
                    try {
                        proxyClass = cl.loadClass("android.hardware.camera2.CameraDeviceProxy");
                    } catch (Throwable e) {
                        // try fallback to system loader
                        proxyClass = Class.forName("android.hardware.camera2.CameraDeviceProxy");
                    }
                    if (proxyClass != null) {
                        java.lang.reflect.Constructor<?> ctor = proxyClass.getConstructor(android.content.Context.class, String.class, int.class, int.class);
                        proxy = ctor.newInstance(ctx, url, 640, 480);
                    }
                } catch (Throwable e) {
                    Log.d(TAG, "Could not instantiate CameraDeviceProxy via target classloader, falling back: " + e);
                }

                if (proxy == null) {
                    // Fallback to the simpler FakeCameraDevice which exposes a ProxyHolder surface getter.
                    FakeCameraDevice fake = new FakeCameraDevice(ctx, url, 640, 480);
                    proxy = fake.getProxy();
                }

                if (cb != null && proxy != null) {
                    final android.hardware.camera2.CameraDevice.StateCallback cbFinal = cb;
                    final Object proxyFinal = proxy;
                    if (handler != null) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                try { cbFinal.onOpened((android.hardware.camera2.CameraDevice) proxyFinal); } catch (Throwable ignored) { Log.w(TAG, "onOpened callback failed", ignored); }
                            }
                        });
                    } else {
                        try { cbFinal.onOpened((android.hardware.camera2.CameraDevice) proxyFinal); } catch (Throwable ignored) { Log.w(TAG, "onOpened callback failed", ignored); }
                    }
                }
            } catch (Throwable t) { Log.w(TAG, "Failed to deliver fake camera", t); }

            try { param.setResult(null); } catch (Throwable ignored) {}
        } catch (Throwable t) { Log.w(TAG, "handleOpenCameraHook top-level error", t); }
    }

    // Replace localhost/127.0.0.1 with emulator host alias when running on emulator
    private String normalizeUrlForDevice(String url) {
        if (url == null) return null;
        try {
            if (url.contains("127.0.0.1") || url.contains("localhost")) {
                if (isProbablyEmulator()) {
                    return url.replace("127.0.0.1", "10.0.2.2").replace("localhost", "10.0.2.2");
                }
            }
        } catch (Throwable ignored) {}
        return url;
    }

    private boolean isProbablyEmulator() {
        try {
            String fingerprint = android.os.Build.FINGERPRINT;
            String model = android.os.Build.MODEL;
            String product = android.os.Build.PRODUCT;
            String brand = android.os.Build.BRAND;
            String manufacturer = android.os.Build.MANUFACTURER;
            if (fingerprint != null && (fingerprint.startsWith("generic") || fingerprint.startsWith("unknown"))) return true;
            if (model != null && (model.contains("Emulator") || model.contains("Android SDK built for x86"))) return true;
            if (product != null && (product.contains("sdk") || product.contains("emulator"))) return true;
            if (brand != null && brand.startsWith("generic") && product != null && product.startsWith("generic")) return true;
            if (manufacturer != null && manufacturer.contains("Genymotion")) return true;
        } catch (Throwable ignored) {}
        return false;
    }
}