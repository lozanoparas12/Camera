package android.hardware.camera2;

import android.os.Handler;
import java.util.List;

public abstract class CameraDevice {
    public abstract void createCaptureSession(List<android.view.Surface> outputs, StateCallback callback, Handler handler);
    public abstract void close();
    public abstract void createReprocessCaptureRequest(TotalCaptureResult r);

    public static abstract class StateCallback {
        public void onOpened(CameraDevice device) {}
        public void onDisconnected(CameraDevice device) {}
        public void onError(CameraDevice device, int error) {}
        public void onConfigured(CameraCaptureSession session) {}
        public void onConfigureFailed(CameraCaptureSession session) {}
    }
}
