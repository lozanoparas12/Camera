package android.hardware.camera2;

import android.content.Context;
import android.view.Surface;
import android.os.Handler;
import java.util.List;
import com.example.fakecamera.ExoGlBridge;

public class CameraDeviceProxy {
    private final ExoGlBridge bridge;

    public CameraDeviceProxy(Context ctx, String streamUrl, int width, int height) {
        this.bridge = new ExoGlBridge(ctx, streamUrl, width, height);
    }

    public void createCaptureSession(List<Surface> outputs, CameraCaptureSession.StateCallback callback, Handler handler) {
        try {
            // If the app provided output Surfaces, start the bridge rendering into the first one.
            android.util.Log.d("CameraDeviceProxy", "createCaptureSession: outputs=" + (outputs==null?"null":outputs.size()));
            if (outputs != null && !outputs.isEmpty() && outputs.get(0) != null) {
                try {
                    android.util.Log.d("CameraDeviceProxy", "starting bridge with external Surface");
                    bridge.start(outputs.get(0));
                    android.util.Log.d("CameraDeviceProxy", "bridge.start(external) completed");
                } catch (Throwable t) {
                    android.util.Log.w("CameraDeviceProxy", "bridge.start(external) failed, falling back to internal start", t);
                    // fallback to internal ImageReader-driven start
                    bridge.start();
                }
            } else {
                android.util.Log.d("CameraDeviceProxy", "no external outputs, starting bridge with internal ImageReader");
                bridge.start();
            }

            // Create a FakeCaptureSession to return a proxy session the app can use.
            final com.example.fakecamera.FakeCaptureSession fcs = new com.example.fakecamera.FakeCaptureSession(outputs, bridge.getAppImageReaderSurface(), null, bridge);
            final Object sessionProxy = fcs.getProxy();
            if (handler != null) handler.post(() -> callback.onConfigured((CameraCaptureSession) sessionProxy));
            else callback.onConfigured((CameraCaptureSession) sessionProxy);
        } catch (Throwable t) {
            if (handler != null) handler.post(() -> callback.onConfigureFailed(null));
            else callback.onConfigureFailed(null);
        }
    }

    public void close() { try { bridge.stop(); } catch (Throwable ignored) {} }
}
