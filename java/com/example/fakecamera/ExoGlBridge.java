package com.example.fakecamera;

import android.content.Context;
import android.media.ImageReader;
import android.view.Surface;
import android.util.Log;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
// ExoPlayer imports
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.video.VideoSize;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.ext.rtmp.RtmpDataSourceFactory;

import java.util.ArrayList;

public class ExoGlBridge {
    private static final String TAG = "VlcGlBridge";
    private final Context ctx;
    private final String streamUrl;
    private final int width, height;
    private ImageReader imageReader;
    private Surface imageReaderSurface;
    // Track whether ExoPlayer reports playing (onIsPlaying) because isPlaying() can be transient
    private volatile boolean exoIsPlayingFlag = false;
    // Simple counter for received images for diagnostics
    private int imageCounter = 0;

    private LibVLC libVLC;
    private MediaPlayer mediaPlayer;
    // ExoPlayer player for RTMP
    private ExoPlayer exoPlayer;

    public ExoGlBridge(Context ctx, String streamUrl, int width, int height) {
        this.ctx = ctx.getApplicationContext();
        this.streamUrl = streamUrl;
        this.width = width;
        this.height = height;
        try {
            String libDir = this.ctx.getApplicationInfo().nativeLibraryDir;
            java.io.File d = new java.io.File(libDir);
            if (d.exists() && d.isDirectory()) {
                String[] names = d.list();
                Log.d(TAG, "Native library dir: " + libDir + " contains: " + java.util.Arrays.toString(names));
            } else {
                Log.d(TAG, "Native library dir not found: " + libDir);
            }
        } catch (Throwable ignored) { Log.w(TAG, "Failed to list native libs", ignored); }
    }

    private void ensureImageReader() {
        if (imageReader == null) {
            imageReader = ImageReader.newInstance(width, height, android.graphics.ImageFormat.YUV_420_888, 2);
            imageReaderSurface = imageReader.getSurface();
            imageReader.setOnImageAvailableListener(reader -> {
                try {
                    android.media.Image img = reader.acquireLatestImage();
                    if (img != null) {
                        imageCounter++;
                        if (imageCounter == 1 || (imageCounter % 30) == 0) {
                            Log.d(TAG, "ImageReader: acquired image #" + imageCounter + " (format=" + img.getFormat() + ")");
                        }
                        img.close();
                    }
                } catch (Throwable t) { Log.w(TAG, "Image handling failed", t); }
            }, null);
        }
    }

    public synchronized void start() {
        try {
            ensureImageReader();

            if (libVLC != null) return;

            // If stream is RTMP, use ExoPlayer path and render into imageReaderSurface
            if (streamUrl != null && streamUrl.startsWith("rtmp://")) {
                Log.d(TAG, "start(): RTMP detected - using ExoPlayer");
                ensureImageReader();
        MediaItem item = MediaItem.fromUri(streamUrl);
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(ctx)
                        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER);
                exoPlayer = new ExoPlayer.Builder(ctx, renderersFactory).build();

                // Detailed listener for state and errors
                exoPlayer.addListener(new Player.Listener() {
                    @Override
                    public void onPlaybackStateChanged(int state) {
                        String s = state == Player.STATE_BUFFERING ? "BUFFERING" :
                                   state == Player.STATE_READY ? "READY" :
                                   state == Player.STATE_ENDED ? "ENDED" :
                                   state == Player.STATE_IDLE ? "IDLE" : "UNKNOWN";
                        Log.d(TAG, "ExoPlayer state=" + s);
                    }
                    @Override
                    public void onPlayerError(com.google.android.exoplayer2.PlaybackException error) {
                        Log.e(TAG, "ExoPlayer error: " + error.getMessage(), error);
                        // If decoder init fails (MediaCodec) try a libVLC fallback which often uses software decoding
                        try {
                            Log.w(TAG, "ExoPlayer failed, attempting fallback to libVLC");
                            Surface surf = imageReaderSurface;
                            try {
                                // stop ExoPlayer
                                exoPlayer.stop();
                                exoPlayer.release();
                            } catch (Throwable ignored) {}
                            exoPlayer = null;
                            // Start libVLC to render to the same surface
                            try {
                                ArrayList<String> options = new ArrayList<>();
                                options.add("--no-audio");
                                options.add("--rtsp-tcp");
                                options.add("--network-caching=150");
                                options.add("-vvv");
                                options.add("--file-logging");
                                options.add("--logfile=/sdcard/fakecamera_vlc.log");
                                libVLC = new LibVLC(ctx, options);
                                mediaPlayer = new MediaPlayer(libVLC);
                                Media media = new Media(libVLC, streamUrl);
                                media.setHWDecoderEnabled(true, false);
                                mediaPlayer.setMedia(media);
                                mediaPlayer.getVLCVout().setVideoSurface(surf, null);
                                mediaPlayer.getVLCVout().attachViews();
                                mediaPlayer.play();
                                Log.i(TAG, "Fallback libVLC playback started on surface");
                            } catch (Throwable t) {
                                Log.e(TAG, "Fallback to libVLC failed", t);
                            }
                        } catch (Throwable t) { Log.w(TAG, "Error while performing ExoPlayer fallback", t); }
                    }
                    @Override
                    public void onVideoSizeChanged(VideoSize videoSize) {
                        Log.d(TAG, "ExoPlayer video size=" + videoSize.width + "x" + videoSize.height);
                    }
                    @Override
                    public void onIsPlayingChanged(boolean isPlaying) {
                        exoIsPlayingFlag = isPlaying;
                        Log.d(TAG, "ExoPlayer onIsPlayingChanged: " + isPlaying + " (playWhenReady=" + exoPlayer.getPlayWhenReady() + ")");
                    }
                });

                // Build a DataSource factory that supports RTMP and create a media source
                try {
                    DataSource.Factory dsFactory = new RtmpDataSourceFactory();
                    ProgressiveMediaSource mediaSource = new ProgressiveMediaSource.Factory(dsFactory).createMediaSource(item);
                    Log.d(TAG, "Using RtmpDataSourceFactory for RTMP playback");
                    exoPlayer.setMediaSource(mediaSource);
                } catch (Throwable t) {
                    // Fallback: set media item directly
                    Log.w(TAG, "Failed to create RTMP media source, falling back to MediaItem", t);
                    exoPlayer.setMediaItem(item);
                }

                // ExoPlayer requires a Surface - use imageReaderSurface
                Surface s = imageReaderSurface;
                exoPlayer.setVideoSurface(s);
                exoPlayer.prepare();
                exoPlayer.play();
                Log.d(TAG, "start(): ExoPlayer play called; playback state=" + exoPlayer.getPlaybackState());
                return;
            }

            ArrayList<String> options = new ArrayList<>();
            options.add("--no-audio");
            options.add("--rtsp-tcp");
            options.add("--network-caching=150");
            // Enable verbose file logging to help diagnose connection/native errors
            options.add("-vvv");
            options.add("--file-logging");
            options.add("--logfile=/sdcard/fakecamera_vlc.log");

            Log.d(TAG, "start(): streamUrl=" + streamUrl + " options=" + options);
            libVLC = new LibVLC(ctx, options);
            mediaPlayer = new MediaPlayer(libVLC);

            // Attach event listener to report playback state and errors
            try {
                mediaPlayer.setEventListener(new MediaPlayer.EventListener() {
                    @Override
                    public void onEvent(MediaPlayer.Event event) {
                        try {
                            String ev = "" + event.type;
                            Log.i(TAG, "MediaPlayer event: " + ev + " (" + event.getTimeChanged() + ")");
                            if (event.type == MediaPlayer.Event.EncounteredError) {
                                Log.e(TAG, "MediaPlayer encountered an error: " + event.type);
                            }
                        } catch (Throwable t) { Log.w(TAG, "Error in MediaPlayer event listener", t); }
                    }
                });
            } catch (Throwable ignored) { Log.w(TAG, "Failed to set MediaPlayer event listener", ignored); }

            Media media = new Media(libVLC, streamUrl);
            try { Log.d(TAG, "Media created for URL=" + streamUrl); } catch (Throwable ignored) {}
            media.setHWDecoderEnabled(true, false);
            mediaPlayer.setMedia(media);

            Surface s = imageReaderSurface;
            Log.d(TAG, "start(): attaching video surface=" + s);
            mediaPlayer.getVLCVout().setVideoSurface(s, null);
            mediaPlayer.getVLCVout().attachViews();

            mediaPlayer.play();
            Log.d(TAG, "start(): mediaPlayer.play() called; isPlaying=" + mediaPlayer.isPlaying());
        } catch (Throwable t) { Log.e(TAG, "Failed to start VlcGlBridge", t); }
    }

    /**
     * Start playback rendering into an external Surface (e.g., TextureView Surface).
     */
    public synchronized void start(android.view.Surface externalSurface) {
        try {
            Log.d(TAG, "start(external): streamUrl=" + streamUrl + " externalSurface=" + externalSurface);
            // Ensure internal ImageReader exists so callers that request the internal
            // surface (for example via ProxyHolder.getSurface) receive a valid Surface.
            ensureImageReader();

            if (externalSurface == null) {
                Log.w(TAG, "start(external): externalSurface is null");
                try { android.widget.Toast.makeText(ctx, "Preview surface unavailable", android.widget.Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {}
                return;
            }
            if (libVLC != null) return;

            ArrayList<String> options = new ArrayList<>();
            options.add("--no-audio");
            options.add("--rtsp-tcp");
            options.add("--network-caching=150");

            // If RTMP URL, use ExoPlayer instead of libVLC
            if (streamUrl != null && streamUrl.startsWith("rtmp://")) {
                Log.d(TAG, "start(external): RTMP detected - using ExoPlayer");
        MediaItem item = MediaItem.fromUri(streamUrl);
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(ctx)
                        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER);
                exoPlayer = new ExoPlayer.Builder(ctx, renderersFactory).build();
                exoPlayer.addListener(new Player.Listener() {
                    @Override
                    public void onPlaybackStateChanged(int state) {
                        String s = state == Player.STATE_BUFFERING ? "BUFFERING" :
                                   state == Player.STATE_READY ? "READY" :
                                   state == Player.STATE_ENDED ? "ENDED" :
                                   state == Player.STATE_IDLE ? "IDLE" : "UNKNOWN";
                        Log.d(TAG, "ExoPlayer state=" + s);
                    }
                    @Override
                    public void onPlayerError(com.google.android.exoplayer2.PlaybackException error) {
                        Log.e(TAG, "ExoPlayer error: " + error.getMessage(), error);
                    }
                    @Override
                    public void onIsPlayingChanged(boolean isPlaying) {
                        exoIsPlayingFlag = isPlaying;
                        Log.d(TAG, "start(external) ExoPlayer onIsPlayingChanged: " + isPlaying + " (playWhenReady=" + exoPlayer.getPlayWhenReady() + ")");
                    }
                });
                try {
                    DataSource.Factory dsFactory = new RtmpDataSourceFactory();
                    ProgressiveMediaSource mediaSource = new ProgressiveMediaSource.Factory(dsFactory).createMediaSource(item);
                    Log.d(TAG, "start(external): Using RtmpDataSourceFactory for RTMP playback");
                    exoPlayer.setMediaSource(mediaSource);
                } catch (Throwable t) {
                    Log.w(TAG, "start(external): Failed to create RTMP media source, falling back to MediaItem", t);
                    exoPlayer.setMediaItem(item);
                }
                exoPlayer.setVideoSurface(externalSurface);
                exoPlayer.prepare();
                exoPlayer.play();
                Log.d(TAG, "start(external): ExoPlayer play called; playback state=" + exoPlayer.getPlaybackState());
                return;
            }

            libVLC = new LibVLC(ctx, options);
            mediaPlayer = new MediaPlayer(libVLC);

            // Diagnostic: log the streamUrl/raw/encoded forms to detect accidental encoding
            try {
                Log.d(TAG, "start(external): raw streamUrl='" + streamUrl + "'");
                String encoded = android.net.Uri.encode(streamUrl, "@#&=*+-_.,:!?()/~'%;$");
                Log.d(TAG, "start(external): Uri.encode(streamUrl)='" + encoded + "'");
            } catch (Throwable ignored) {}

            Media media = new Media(libVLC, streamUrl);
            media.setHWDecoderEnabled(true, false);
            mediaPlayer.setMedia(media);

            mediaPlayer.getVLCVout().setVideoSurface(externalSurface, null);
            Log.d(TAG, "start(external): attaching external surface");
            mediaPlayer.getVLCVout().attachViews();

            mediaPlayer.play();
            Log.d(TAG, "start(external): mediaPlayer.play() called; isPlaying=" + mediaPlayer.isPlaying());

            // If playback fails immediately, try a safer MRL set (avoid accidental file:// encoding)
            try {
                if (!mediaPlayer.isPlaying()) {
                    Log.w(TAG, "start(external): initial play failed, retrying with explicit setMrl");
                    Media retry = new Media(libVLC, streamUrl);
                    try { retry.setHWDecoderEnabled(true, false); } catch (Throwable ignored) {}
                    mediaPlayer.setMedia(retry);
                    mediaPlayer.play();
                    Log.d(TAG, "start(external): retry play called; isPlaying=" + mediaPlayer.isPlaying());
                }
            } catch (Throwable t) { Log.w(TAG, "Retry play failed", t); }
        } catch (Throwable t) { Log.e(TAG, "Failed to start VlcGlBridge (external surface)", t); }
    }

    public synchronized void stop() {
        try {
            if (mediaPlayer != null) {
                mediaPlayer.stop();
                try { mediaPlayer.getVLCVout().detachViews(); } catch (Throwable ignored) {}
                mediaPlayer.release();
                mediaPlayer = null;
            }
            if (exoPlayer != null) {
                try { exoPlayer.stop(); } catch (Throwable ignored) {}
                try { exoPlayer.release(); } catch (Throwable ignored) {}
                exoPlayer = null;
            }
            if (libVLC != null) {
                libVLC.release();
                libVLC = null;
            }
        } catch (Throwable t) { Log.w(TAG, "Error stopping VlcGlBridge", t); }

        if (imageReader != null) {
            try { imageReader.close(); } catch (Throwable ignored) {}
            imageReader = null;
            imageReaderSurface = null;
        }
    }

    /**
     * Attach or detach an external preview Surface. If null is passed, playback
     * will be routed to the internal ImageReader surface so decoding continues.
     */
    public synchronized void setExternalSurface(Surface externalSurface) {
        try {
            ensureImageReader();
            Surface target = (externalSurface != null) ? externalSurface : imageReaderSurface;
            Log.d(TAG, "setExternalSurface: target=" + (target == imageReaderSurface ? "imageReaderSurface" : "externalSurface") );

            if (exoPlayer != null) {
                try {
                    exoPlayer.setVideoSurface(target);
                    Log.d(TAG, "setExternalSurface: exoPlayer video surface updated");
                } catch (Throwable t) { Log.w(TAG, "setExternalSurface: failed to set exoPlayer surface", t); }
            }

            if (mediaPlayer != null) {
                try {
                    try { mediaPlayer.getVLCVout().detachViews(); } catch (Throwable ignored) {}
                    mediaPlayer.getVLCVout().setVideoSurface(target, null);
                    mediaPlayer.getVLCVout().attachViews();
                    Log.d(TAG, "setExternalSurface: libVLC video surface updated");
                } catch (Throwable t) { Log.w(TAG, "setExternalSurface: failed to set libVLC surface", t); }
            }
        } catch (Throwable t) { Log.w(TAG, "setExternalSurface failed", t); }
    }

    public Surface getAppImageReaderSurface() { return imageReaderSurface; }

    public synchronized boolean isPlaying() {
        try {
            boolean vlcPlaying = mediaPlayer != null && mediaPlayer.isPlaying();
            boolean exoPlaying = false;
            if (exoPlayer != null) {
                // Prefer the onIsPlaying callback flag because it reflects actual rendering state.
                exoPlaying = exoIsPlayingFlag || exoPlayer.isPlaying() || (exoPlayer.getPlaybackState() == Player.STATE_READY && exoPlayer.getPlayWhenReady());
            }
            return vlcPlaying || exoPlaying;
        } catch (Throwable t) { return false; }
    }
}