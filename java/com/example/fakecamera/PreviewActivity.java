package com.example.fakecamera;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.content.Intent;
import android.util.Log;

public class PreviewActivity extends Activity {
    private static final String TAG = "PreviewActivity";
    private SurfaceView surfaceView;
    private ExoGlBridge bridge;
    private final String demoUrl = "rtmp://192.168.1.33:1935/live/stream";
    private static final String PREFS_NAME = "fakecamera_prefs";
    private static final String PREF_KEY_URL = "stream_url";
    private EditText editUrl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(com.example.fakecamera.R.layout.activity_preview);

        surfaceView = findViewById(com.example.fakecamera.R.id.preview_surface);
    editUrl = findViewById(com.example.fakecamera.R.id.edit_url);
        Button btnStart = findViewById(com.example.fakecamera.R.id.btn_start);
        Button btnStop = findViewById(com.example.fakecamera.R.id.btn_stop);
    Button btnSave = findViewById(com.example.fakecamera.R.id.btn_save);
    ImageButton btnSettings = findViewById(com.example.fakecamera.R.id.btn_settings);

    String saved = getSavedUrl();
    if (saved == null || saved.isEmpty()) saved = demoUrl;
    editUrl.setText(saved);
    bridge = new ExoGlBridge(this, saved, 640, 480);

        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                Log.d(TAG, "surfaceCreated");
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                Log.d(TAG, "surfaceChanged");
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                Log.d(TAG, "surfaceDestroyed");
                // Do not stop bridge here so playback can continue in background.
                // Detach external surface so bridge routes decoding to internal ImageReader.
                try { bridge.setExternalSurface(null); } catch (Throwable ignored) {}
            }
        });

        btnStart.setOnClickListener((View v) -> {
            try {
                android.view.Surface s = surfaceView.getHolder().getSurface();
                Log.d(TAG, "Start clicked; surface=" + s);
                // Ensure bridge is running (internal ImageReader) and then attach external surface
                bridge.start();
                bridge.setExternalSurface(s);
                // Check playing status after a slightly longer delay to allow decoder init
                surfaceView.postDelayed(() -> {
                    boolean playing = bridge.isPlaying();
                    Log.d(TAG, "Playback status after start: " + playing);
                    try {
                        android.widget.Toast.makeText(this, "Playback: " + playing, android.widget.Toast.LENGTH_SHORT).show();
                        if (!playing) android.widget.Toast.makeText(this, "Playback failed — проверьте URL и логcat", android.widget.Toast.LENGTH_LONG).show();
                    } catch (Throwable ignored) {}
                }, 3000);
            } catch (Throwable t) { Log.e(TAG, "start failed", t); }
        });
        btnStop.setOnClickListener((View v) -> { bridge.stop(); });
        btnSave.setOnClickListener((View v) -> {
            String url = editUrl.getText().toString().trim();
            if (!isValidStreamUrl(url)) {
                // simple feedback via log; SettingsActivity provides a better UI for validation
                Log.w(TAG, "Attempt to save invalid stream URL: " + url);
                return;
            }
            saveUrl(url);
            // reconfigure bridge with new url
            bridge.stop();
            bridge = new ExoGlBridge(this, url, 640, 480);
        });
        btnSettings.setOnClickListener((View v) -> {
            startActivity(new Intent(this, SettingsActivity.class));
        });
    }

    // Simple fallback for Xposed hooks to obtain an application Context if needed.
    private static android.content.Context appContextFallback;
    @Override
    protected void onStart() {
        super.onStart();
        appContextFallback = getApplicationContext();
    }

    public static android.content.Context getAppContextFallback() {
        return appContextFallback;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bridge.stop();
    }

    private void saveUrl(String url) {
        SharedPreferences p = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        p.edit().putString(PREF_KEY_URL, url).apply();
    }

    private String getSavedUrl() {
        SharedPreferences p = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        return p.getString(PREF_KEY_URL, null);
    }

    private boolean isValidStreamUrl(String url) {
        if (url == null) return false;
        url = url.trim();
        // Accept RTSP, RTMP or any non-empty URL-like string
        return url.startsWith("rtsp://") || url.startsWith("rtmp://") || (!url.isEmpty() && (url.contains("://") || url.startsWith("/")));
    }
}
