package com.example.fakecamera;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.view.Surface;
import android.content.Context;
import android.os.Handler;
import android.util.Log;
import java.util.List;

public class FakeCaptureSession {
    private static final String TAG = "FakeCaptureSession";
    private final Object proxySession;
    private final ExoGlBridge bridge;

    public FakeCaptureSession(List<Surface> appOutputs, Surface fakeProducer, Context ctx, ExoGlBridge bridge) {
        this.bridge = bridge;
        // Create a simple holder object that Xposed-side reflection will accept as a CameraCaptureSession proxy.
        this.proxySession = new Object() {
            public int setRepeatingRequest(Object request, Object callback, Handler handler) {
                long now = System.currentTimeMillis();
                Log.d(TAG, "setRepeatingRequest called: pid=" + android.os.Process.myPid() +
                        " request=" + (request==null?"null":request.getClass().getSimpleName()) +
                        " callback=" + (callback==null?"null":callback.getClass().getSimpleName()) +
                        " handler=" + (handler==null?"null":"present") +
                        " time=" + now);
                if (callback != null) {
                    try {
                        java.lang.reflect.Method m = callback.getClass().getMethod("onCaptureCompleted", android.hardware.camera2.CameraCaptureSession.class, android.hardware.camera2.CaptureRequest.class, android.hardware.camera2.TotalCaptureResult.class);
                        final Object sessionArg = this; // proxy session
                        final Object requestArg = request; // may be null
                        final Object resultArg = null; // not available
                        Runnable invoke = () -> {
                            long t2 = System.currentTimeMillis();
                            try {
                                Log.d(TAG, "Invoking onCaptureCompleted callback at " + t2 + " sessionProxyPresent=" + (sessionArg!=null) + " requestPresent=" + (requestArg!=null));
                                m.invoke(callback, sessionArg, requestArg, resultArg);
                                Log.d(TAG, "onCaptureCompleted invoked successfully at " + System.currentTimeMillis());
                            } catch (Throwable e) {
                                Log.e(TAG, "onCaptureCompleted invocation failed", e);
                            }
                        };
                        if (handler != null) handler.post(invoke);
                        else invoke.run();
                    } catch (Throwable e) {
                        Log.e(TAG, "Error while attempting to invoke onCaptureCompleted", e);
                    }
                } else {
                    Log.d(TAG, "setRepeatingRequest: callback is null, nothing to invoke.");
                }
                return 0;
            }

            public void close() { try { bridge.stop(); } catch (Throwable ignored) {} }
        };
    }

    public Object getProxy() { return proxySession; }
}