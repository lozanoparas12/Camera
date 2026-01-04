package android.hardware.camera2;

public class CameraCharacteristics {
    public static final Key<Integer> LENS_FACING = new Key<>("LENS_FACING", Integer.class);
    public static final Key<Integer> SENSOR_ORIENTATION = new Key<>("SENSOR_ORIENTATION", Integer.class);
    public static final Key<int[]> REQUEST_AVAILABLE_CAPABILITIES = new Key<>("REQUEST_AVAILABLE_CAPABILITIES", int[].class);
    public static final Key<int[]> SCALER_AVAILABLE_STREAM_CONFIGURATIONS = new Key<>("SCALER_AVAILABLE_STREAM_CONFIGURATIONS", int[].class);

    public static class Key<T> {
        private final String name;
        private final Class<T> type;
        public Key(String name, Class<T> type) { this.name = name; this.type = type; }
    }
}
