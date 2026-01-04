package com.example.fakecamera;

import android.content.Context;
 
import android.view.Surface;
import android.util.Log;
import java.util.List;

public class FakeCameraDevice {
    private static final String TAG = "FakeCameraDevice";
    private final Object proxyDevice;
    private final ExoGlBridge bridge;

    public FakeCameraDevice(Context ctx, String streamUrl, int width, int height) {
        this.bridge = new ExoGlBridge(ctx, streamUrl, width, height);
        this.proxyDevice = new com.example.fakecamera.ProxyHolder(this.bridge);
    }

    public Object getProxy() { return proxyDevice; }
}