package android.hardware.camera2;

import android.os.Handler;
import android.hardware.camera2.CaptureRequest;
import android.view.Surface;
import java.util.List;

public abstract class CameraCaptureSession {
    public abstract int setRepeatingRequest(CaptureRequest request, CaptureCallback callback, Handler handler);
    public abstract void stopRepeating();
    public abstract void abortCaptures();
    public abstract void close();
    public abstract Surface getInputSurface();

    public static abstract class CaptureCallback {
        public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request, Object result) {}
    }

    public static abstract class StateCallback {
        public void onConfigured(CameraCaptureSession session) {}
        public void onConfigureFailed(CameraCaptureSession session) {}
    }
}
