package com.example.fakecamera;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.util.Patterns;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.widget.ProgressBar;


public class SettingsActivity extends Activity {
    private static final String PREFS_NAME = "fakecamera_prefs";
    private static final String PREF_KEY_URL = "stream_url";
    private EditText editUrl;
    private TextView tvStatus;
    private Button btnTest;
    private Button btnCancel;
    private ProgressBar progress;
    private AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private Thread testThread;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        editUrl = findViewById(R.id.edit_url);
    Button btnSave = findViewById(R.id.btn_save);
        btnTest = findViewById(R.id.btn_test);
    tvStatus = findViewById(R.id.tv_status);
    btnCancel = findViewById(R.id.btn_cancel);
    progress = findViewById(R.id.progress);
    progress.setVisibility(View.GONE);
    btnCancel.setVisibility(View.GONE);

    String saved = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(PREF_KEY_URL, "");
        editUrl.setText(saved);

        btnSave.setOnClickListener((View v) -> {
            String url = editUrl.getText().toString().trim();
            if (!isValidStreamUrl(url)) {
                tvStatus.setText("Invalid URL");
                return;
            }
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putString(PREF_KEY_URL, url).apply();
            finish();
        });

        btnTest.setOnClickListener((View v) -> {
            String url = editUrl.getText().toString().trim();
            if (!isValidStreamUrl(url)) {
                tvStatus.setText("Invalid URL");
                return;
            }
            tvStatus.setText("Testing...");
            progress.setVisibility(View.VISIBLE);
            btnCancel.setVisibility(View.VISIBLE);
            cancelFlag.set(false);
            testThread = new Thread(() -> testConnectionWithRetry(url, 3));
            testThread.start();
        });

        btnCancel.setOnClickListener((View v) -> {
            cancelFlag.set(true);
            if (testThread != null) testThread.interrupt();
            runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                btnCancel.setVisibility(View.GONE);
                tvStatus.setText("Cancelled");
            });
        });
    }

    private boolean isValidStreamUrl(String url) {
        if (url == null) return false;
        url = url.trim();
        return url.startsWith("rtsp://") || url.startsWith("rtmp://") || (!url.isEmpty() && (url.contains("://") || url.startsWith("/")));
    }

    private void testConnection(String url) {
        // Deprecated: use testConnectionWithRetry for cancellable/retry semantics.
    }

    private void testConnectionWithRetry(String url, int attempts) {
        int attempt = 0;
        long backoff = 1000; // ms
        while (attempt < attempts && !cancelFlag.get()) {
            attempt++;
            final int a = attempt;
            runOnUiThread(() -> tvStatus.setText("Testing (attempt " + a + " of " + attempts + ")..."));
            try {
                // Perform single OPTIONS test (copy of previous logic)
                String host = null;
                int port = 554;
                String path = "/";
                String stripped = url.substring("rtsp://".length());
                int slash = stripped.indexOf('/');
                String hostport = slash >= 0 ? stripped.substring(0, slash) : stripped;
                path = slash >= 0 ? stripped.substring(slash) : "/";
                int colon = hostport.indexOf(':');
                if (colon >= 0) {
                    host = hostport.substring(0, colon);
                    port = Integer.parseInt(hostport.substring(colon + 1));
                } else {
                    host = hostport;
                }

                Socket s = new Socket();
                s.connect(new InetSocketAddress(host, port), 4000);
                s.setSoTimeout(4000);

                java.io.OutputStream os = s.getOutputStream();
                java.io.InputStream is = s.getInputStream();
                java.io.BufferedWriter w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(os, "UTF-8"));
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));

                String request = "OPTIONS rtsp://" + host + 
                        (port != 554 ? (":" + port) : "") + path + " RTSP/1.0\r\n" +
                        "CSeq: 1\r\n" +
                        "User-Agent: FakeCameraTest/1.0\r\n" +
                        "\r\n";

                w.write(request);
                w.flush();

                String status = r.readLine();
                if (status == null) throw new java.io.IOException("No response");
                StringBuilder headers = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.length() == 0) break;
                    headers.append(line).append("\n");
                }

                s.close();

                String[] parts = status.split(" ");
                int code = -1;
                if (parts.length >= 2) {
                    try { code = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) {}
                }

                String hdrs = headers.toString();
                String publicLine = null;
                for (String hline : hdrs.split("\n")) {
                    if (hline.toLowerCase().startsWith("public:")) { publicLine = hline.substring(7).trim(); break; }
                }

                final int fcode = code;
                final String fpublic = publicLine;
                final String fh = host;
                final int fp = port;
                runOnUiThread(() -> {
                    progress.setVisibility(View.GONE);
                    btnCancel.setVisibility(View.GONE);
                    if (fcode == 200) {
                        String msg = "RTSP OK (" + fh + ":" + fp + ")";
                        if (fpublic != null) msg += " methods: " + fpublic;
                        tvStatus.setText(msg);
                    } else {
                        tvStatus.setText("RTSP response: " + status + "\n" + hdrs);
                    }
                });
                return; // success, exit retry loop
            } catch (Throwable t) {
                if (cancelFlag.get()) break;
                final String em = t.getMessage();
                final int fa = attempt;
                runOnUiThread(() -> tvStatus.setText("Attempt " + fa + " failed: " + (em == null ? t.getClass().getSimpleName() : em)));
                try { Thread.sleep(backoff); } catch (InterruptedException ie) { break; }
                backoff *= 2;
            }
        }

        // all attempts failed or cancelled
        runOnUiThread(() -> {
            progress.setVisibility(View.GONE);
            btnCancel.setVisibility(View.GONE);
            if (cancelFlag.get()) tvStatus.setText("Cancelled");
            else tvStatus.setText("All attempts failed");
        });
    }
}
