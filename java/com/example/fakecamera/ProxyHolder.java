package com.example.fakecamera;

import android.view.Surface;

public class ProxyHolder {
    private final ExoGlBridge bridge;
    private static final String TAG = "FakeCameraXposed";

    public ProxyHolder(ExoGlBridge bridge) {
        this.bridge = bridge;
    }

    public Surface getSurface() {
        try {
            // Ensure the bridge has created its internal ImageReader
            java.lang.reflect.Method m = bridge.getClass().getDeclaredMethod("ensureImageReader");
            m.setAccessible(true);
            m.invoke(bridge);
        } catch (Throwable ignored) {}
        Surface s = bridge.getAppImageReaderSurface();
        android.util.Log.d(TAG, "ProxyHolder.getSurface called: pid=" + android.os.Process.myPid() + " surfacePresent=" + (s!=null) + " bridge=" + bridge.getClass().getName());
        return s;
    }
}
