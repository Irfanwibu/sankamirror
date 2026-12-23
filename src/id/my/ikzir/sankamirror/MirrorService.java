package id.my.ikzir.sankamirror;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class MirrorService extends Service {
    private static final String TAG = "SankaMirror";
    public static final String ACTION_START = "id.my.ikzir.sankamirror.START";
    public static final String ACTION_STOP = "id.my.ikzir.sankamirror.STOP";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_DATA = "data";
    public static final String EXTRA_QUALITY = "quality";
    public static final String EXTRA_FPS = "fps";
    private static final int PORT = 8080;
    static final String VERSION = "1.0.3";
    private static final int NOTIF_ID = 42;

    private static volatile boolean running = false;
    private static volatile String url = "";
    private static volatile int viewerCount = 0;
    private static volatile long framesSent = 0;
    private static volatile String encoderState = "mati";
    private static volatile String lastError = "";
    public static boolean isRunning() { return running; }
    public static String getUrl() { return url; }
    public static int getViewerCount() { return viewerCount; }
    public static long getFramesSent() { return framesSent; }
    public static String getEncoderState() { return encoderState; }
    public static String getLastError() { return lastError; }

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private MediaCodec videoEncoder;
    private Thread videoThread;
    private volatile boolean encoding = false;
    private AudioRecord audioRecord;
    private MediaCodec audioEncoder;
    private Thread audioThread;
    private ServerSocket serverSocket;
    private Thread serverThread;
    private PowerManager.WakeLock wakeLock;
    private String viewerHtml = "";

    private int displayW, displayH, displayDpi;
    private int quality = 720;
    private int fps = 30;
    private int encW, encH;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable orientationCheck;

    private final Set<Client> clients = Collections.newSetFromMap(new ConcurrentHashMap<Client, Boolean>());
    private volatile byte[] lastVideoConfigMsg;
    private volatile byte[] lastAudioConfigMsg;
    private final Object encoderLock = new Object();

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (ACTION_STOP.equals(intent.getAction())) {
            stopEverything();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(intent.getAction())) {
            if (running) return START_STICKY;
            int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
            Intent data = intent.getParcelableExtra(EXTRA_DATA);
            quality = intent.getIntExtra(EXTRA_QUALITY, 720);
            fps = intent.getIntExtra(EXTRA_FPS, 30);
            try {
                startMirror(resultCode, data);
            } catch (Exception e) {
                lastError = "start: " + e;
                Log.e(TAG, "start failed", e);
                stopEverything();
                stopSelf();
            }
        }
        return START_STICKY;
    }

    private void startMirror(int resultCode, Intent data) throws Exception {
        createChannel();
        Notification notif = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                            | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SankaMirror:mirror");
        wakeLock.acquire();

        viewerHtml = readAsset("viewer.html");

        WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);
        displayW = metrics.widthPixels;
        displayH = metrics.heightPixels;
        displayDpi = metrics.densityDpi;

        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(resultCode, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                stopEverything();
                stopSelf();
            }
            // Android 14+: ukuran konten yang ditangkap berubah (mis. rotasi).
            @Override public void onCapturedContentResize(int width, int height) {
                scheduleOrientationCheck();
            }
        }, null);

        computeSize();
        Surface surface = createVideoEncoder();
        virtualDisplay = projection.createVirtualDisplay("SankaMirror",
                encW, encH, displayDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface, null, null);
        startVideoThread();
        startAudio();
        startServer();
        registerOrientationListener();

        running = true;
        url = "http://" + localIp() + ":" + PORT;
        encoderState = "jalan " + encW + "x" + encH + "@" + fps;
        Log.i(TAG, "mirroring at " + url + " " + encW + "x" + encH + "@" + fps);
    }

    private void computeSize() {
        int shortSide = Math.min(displayW, displayH);
        double scale = (double) quality / shortSide;
        encW = even((int) Math.round(displayW * scale));
        encH = even((int) Math.round(displayH * scale));
    }

    private int even(int v) { return Math.max(2, v & ~1); }

    private int bitrateFor(int q, int f) {
        int base = q <= 480 ? 2_000_000 : q <= 720 ? 4_500_000 : 9_000_000;
        return f >= 60 ? (int) (base * 1.5) : base;
    }

    private Surface createVideoEncoder() throws IOException {
        MediaFormat format = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrateFor(quality, fps));
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        // Baseline: decoder software di browser (Broadway.js, jalur ws-scrcpy)
        // paling aman di baseline; tanpa B-frame juga, delay tetap rendah.
        format.setInteger(MediaFormat.KEY_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        if (Build.VERSION.SDK_INT >= 30) {
            format.setInteger("low-latency", 1);
        }
        format.setInteger("priority", 0);
        videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        try {
            videoEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        } catch (Exception e) {
            // Encoder menolak Baseline di resolusi ini: coba tanpa paksaan profil
            // daripada mirror gagal total. Profil asli tampil di diagnostik web
            // (avc1.42xx = Baseline; selain itu decoder software bisa hitam).
            Log.w(TAG, "baseline configure failed, retry default profile", e);
            try { videoEncoder.release(); } catch (Exception ignored) {}
            format.setInteger(MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
            videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            videoEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        }
        Surface surface = videoEncoder.createInputSurface();
        videoEncoder.start();
        return surface;
    }

    private void startVideoThread() {
        encoding = true;
        final MediaCodec codec = videoEncoder;
        videoThread = new Thread(new Runnable() {
            @Override public void run() { videoLoop(codec); }
        }, "sanka-video");
        videoThread.start();
    }

    private void videoLoop(MediaCodec codec) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        byte[] sps = null, pps = null;
        while (encoding && codec == videoEncoder) {
            int idx;
            try {
                idx = codec.dequeueOutputBuffer(info, 10_000);
            } catch (IllegalStateException e) {
                break;
            }
            if (idx < 0) continue;
            ByteBuffer buf = codec.getOutputBuffer(idx);
            if (buf != null && info.size > 0) {
                byte[] data = new byte[info.size];
                buf.position(info.offset);
                buf.limit(info.offset + info.size);
                buf.get(data);
                List<byte[]> nals = splitNals(data);
                ByteArrayOutputStream avcc = new ByteArrayOutputStream();
                boolean key = false;
                boolean configChanged = false;
                for (byte[] nal : nals) {
                    if (nal.length == 0) continue;
                    int type = nal[0] & 0x1F;
                    if (type == 7) { sps = nal; configChanged = true; }
                    else if (type == 8) { pps = nal; configChanged = true; }
                    else if (type == 9) { /* AUD skip */ }
                    else {
                        if (type == 5) key = true;
                        writeInt(avcc, nal.length);
                        avcc.write(nal, 0, nal.length);
                    }
                }
                if (configChanged && sps != null && pps != null) {
                    byte[] cfg = buildVideoConfigMsg(sps, pps);
                    if (!java.util.Arrays.equals(cfg, lastVideoConfigMsg)) {
                        lastVideoConfigMsg = cfg;
                        broadcast(lastVideoConfigMsg);
                    }
                }
                if (avcc.size() > 0) {
                    broadcast(frameMsg(2, key ? 1 : 0, info.presentationTimeUs, avcc.toByteArray()));
                }
            }
            try { codec.releaseOutputBuffer(idx, false); } catch (Exception ignored) {}
        }
    }

    private byte[] buildVideoConfigMsg(byte[] sps, byte[] pps) {
        ByteArrayOutputStream avcC = new ByteArrayOutputStream();
        avcC.write(1);
        avcC.write(sps.length > 1 ? sps[1] : 0x64);
        avcC.write(sps.length > 2 ? sps[2] : 0);
        avcC.write(sps.length > 3 ? sps[3] : 0x28);
        avcC.write(0xFF);
        avcC.write(0xE1);
        avcC.write((sps.length >> 8) & 0xFF); avcC.write(sps.length & 0xFF);
        avcC.write(sps, 0, sps.length);
        avcC.write(1);
        avcC.write((pps.length >> 8) & 0xFF); avcC.write(pps.length & 0xFF);
        avcC.write(pps, 0, pps.length);
        String codec = String.format("avc1.%02X%02X%02X",
                sps.length > 1 ? sps[1] : 0x64,
                sps.length > 2 ? sps[2] : 0,
                sps.length > 3 ? sps[3] : 0x28);
        String json = "{\"version\":\"" + VERSION + "\",\"codec\":\"" + codec + "\",\"width\":" + encW
                + ",\"height\":" + encH + ",\"description\":\""
                + Base64.encodeToString(avcC.toByteArray(), Base64.NO_WRAP) + "\"}";
        return jsonMsg(1, json);
    }

    private List<byte[]> splitNals(byte[] data) {
        List<byte[]> out = new ArrayList<>();
        int start = -1;
        for (int i = 0; i + 3 < data.length; i++) {
            boolean sc4 = data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 0 && data[i + 3] == 1;
            boolean sc3 = data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1;
            if (sc4 || sc3) {
                if (start >= 0) {
                    int end = i;
                    while (end > start && data[end - 1] == 0) end--;
                    byte[] nal = new byte[end - start];
                    System.arraycopy(data, start, nal, 0, nal.length);
                    out.add(nal);
                }
                start = i + (sc4 ? 4 : 3);
                i = start - 1;
            }
        }
        if (start >= 0 && start < data.length) {
            byte[] nal = new byte[data.length - start];
            System.arraycopy(data, start, nal, 0, nal.length);
            out.add(nal);
        }
        if (out.isEmpty()) out.add(data);
        return out;
    }

    private void startAudio() {
        try {
            AudioPlaybackCaptureConfiguration config =
                    new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(48000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build();
            int minBuf = AudioRecord.getMinBufferSize(48000,
                    AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            audioRecord = new AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(Math.max(minBuf, 48000))
                    .setAudioPlaybackCaptureConfig(config)
                    .build();
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "AudioRecord not initialized; video only");
                audioRecord.release();
                audioRecord = null;
                return;
            }
            MediaFormat af = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, 48000, 2);
            af.setInteger(MediaFormat.KEY_BIT_RATE, 128_000);
            af.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            audioEncoder.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            audioEncoder.start();
            audioRecord.startRecording();
            audioThread = new Thread(new Runnable() {
                @Override public void run() { audioLoop(); }
            }, "sanka-audio");
            audioThread.start();
        } catch (Exception e) {
            Log.w(TAG, "audio capture unavailable, video only", e);
            audioRecord = null;
        }
    }

    private void audioLoop() {
        byte[] pcm = new byte[4096];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (encoding && audioRecord != null && audioEncoder != null) {
            int read;
            try {
                read = audioRecord.read(pcm, 0, pcm.length);
            } catch (Exception e) { break; }
            if (read > 0) {
                try {
                    int inIdx = audioEncoder.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer in = audioEncoder.getInputBuffer(inIdx);
                        in.clear();
                        in.put(pcm, 0, Math.min(read, in.capacity()));
                        long pts = System.nanoTime() / 1000; // jam monotonik yang sama dengan timestamp video
                        audioEncoder.queueInputBuffer(inIdx, 0,
                                Math.min(read, in.capacity()), pts, 0);
                    }
                } catch (Exception e) { break; }
            }
            try {
                int outIdx;
                while ((outIdx = audioEncoder.dequeueOutputBuffer(info, 0)) >= 0) {
                    ByteBuffer out = audioEncoder.getOutputBuffer(outIdx);
                    if (out != null && info.size > 0) {
                        byte[] data = new byte[info.size];
                        out.position(info.offset);
                        out.limit(info.offset + info.size);
                        out.get(data);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            String json = "{\"codec\":\"mp4a.40.2\",\"sampleRate\":48000,"
                                    + "\"channels\":2,\"description\":\""
                                    + Base64.encodeToString(data, Base64.NO_WRAP) + "\"}";
                            lastAudioConfigMsg = jsonMsg(3, json);
                            broadcast(lastAudioConfigMsg);
                        } else {
                            broadcast(frameMsg(4, 0, info.presentationTimeUs, data));
                        }
                    }
                    audioEncoder.releaseOutputBuffer(outIdx, false);
                }
            } catch (Exception e) { break; }
        }
    }

    // ---------- auto-rotate: portrait <-> landscape (mis. Mobile Legends) ----------
    private void registerOrientationListener() {
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displayListener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int displayId) {}
            @Override public void onDisplayRemoved(int displayId) {}
            @Override public void onDisplayChanged(int displayId) {
                if (displayId == Display.DEFAULT_DISPLAY) scheduleOrientationCheck();
            }
        };
        displayManager.registerDisplayListener(displayListener, mainHandler);
    }

    private void scheduleOrientationCheck() {
        if (orientationCheck != null) mainHandler.removeCallbacks(orientationCheck);
        orientationCheck = new Runnable() {
            @Override public void run() { checkOrientation(); }
        };
        // Debounce: rotasi memicu beberapa event beruntun.
        mainHandler.postDelayed(orientationCheck, 400);
    }

    private void checkOrientation() {
        if (!running || virtualDisplay == null) return;
        WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        Display display = wm.getDefaultDisplay();
        int rotation = display.getRotation();
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        boolean landscape = rotation == Surface.ROTATION_90
                || rotation == Surface.ROTATION_270
                || metrics.widthPixels > metrics.heightPixels;
        boolean encLandscape = encW > encH;
        if (landscape == encLandscape) return;
        int longSide = Math.max(metrics.widthPixels, metrics.heightPixels);
        int shortSide = Math.min(metrics.widthPixels, metrics.heightPixels);
        displayW = landscape ? longSide : shortSide;
        displayH = landscape ? shortSide : longSide;
        displayDpi = metrics.densityDpi;
        Log.i(TAG, "orientation -> " + (landscape ? "landscape" : "portrait")
                + " " + displayW + "x" + displayH);
        encoderState = "rotasi ke " + (landscape ? "landscape" : "portrait") + "…";
        reconfigure(quality, fps);
    }

    // ---------- reconfigure quality/fps without restarting the app ----------
    private void reconfigure(final int newQuality, final int newFps) {
        new Thread(new Runnable() {
            @Override public void run() {
                synchronized (encoderLock) {
                    if (!running || virtualDisplay == null) return;
                    quality = newQuality;
                    fps = newFps;
                    try {
                        encoding = false;
                        if (videoThread != null) videoThread.join(1500);
                        if (videoEncoder != null) {
                            try { videoEncoder.stop(); } catch (Exception ignored) {}
                            videoEncoder.release();
                        }
                        computeSize();
                        Surface surface = createVideoEncoder();
                        virtualDisplay.resize(encW, encH, displayDpi);
                        virtualDisplay.setSurface(surface);
                        lastVideoConfigMsg = null;
                        startVideoThread();
                        requestSyncFrame();
                        encoderState = "jalan " + encW + "x" + encH + "@" + fps
                                + (encW > encH ? " landscape" : " portrait");
                        Log.i(TAG, "reconfigured " + encW + "x" + encH + "@" + fps);
                    } catch (Exception e) {
                        lastError = "reconfigure: " + e;
                        Log.e(TAG, "reconfigure failed", e);
                    }
                }
            }
        }, "sanka-reconf").start();
    }

    private void requestSyncFrame() {
        try {
            if (videoEncoder != null) {
                Bundle b = new Bundle();
                b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                videoEncoder.setParameters(b);
            }
        } catch (Exception ignored) {}
    }

    // ---------- HTTP + WebSocket server ----------
    private void startServer() throws IOException {
        serverSocket = new ServerSocket(PORT);
        serverThread = new Thread(new Runnable() {
            @Override public void run() {
                while (running || serverSocket != null && !serverSocket.isClosed()) {
                    try {
                        Socket s = serverSocket.accept();
                        s.setTcpNoDelay(true);
                        final Client c = new Client(s);
                        new Thread(new Runnable() {
                            @Override public void run() { handleClient(c); }
                        }, "sanka-client").start();
                    } catch (IOException e) {
                        break;
                    }
                }
            }
        }, "sanka-server");
        serverThread.start();
    }

    private void handleClient(Client c) {
        try {
            c.socket.setSoTimeout(10_000);
            InputStream in = c.socket.getInputStream();
            String headers = readHeaders(in);
            if (headers == null) { c.close(); return; }
            if (headers.toLowerCase().contains("upgrade: websocket")) {
                String key = headerValue(headers, "sec-websocket-key");
                String accept = websocketAccept(key);
                OutputStream out = c.socket.getOutputStream();
                String resp = "HTTP/1.1 101 Switching Protocols\r\n"
                        + "Upgrade: websocket\r\nConnection: Upgrade\r\n"
                        + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
                out.write(resp.getBytes(StandardCharsets.UTF_8));
                out.flush();
                c.ws = true;
                c.socket.setSoTimeout(0);
                clients.add(c);
                viewerCount = clients.size();
                Log.i(TAG, "viewer connected, total " + viewerCount);
                if (lastVideoConfigMsg != null) c.send(lastVideoConfigMsg);
                if (lastAudioConfigMsg != null) c.send(lastAudioConfigMsg);
                requestSyncFrame();
                wsReadLoop(c, in);
            } else {
                serveHttp(c, headers);
            }
        } catch (Exception e) {
            lastError = "client: " + e;
            Log.w(TAG, "client handler error", e);
            clients.remove(c);
            viewerCount = clients.size();
            c.close();
        }
    }


    // Viewer + decoder Broadway.js disajikan dari assets aplikasi, selalu
    // no-store supaya browser tidak pernah menjalankan halaman versi lama.
    private void serveHttp(Client c, String headers) throws IOException {
        String path = "/";
        String firstLine = headers.split("\r\n")[0];
        String[] parts = firstLine.split(" ");
        if (parts.length >= 2) path = parts[1];
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        String asset;
        String mime;
        if (path.equals("/") || path.equals("/index.html") || path.equals("/viewer.html")) {
            asset = "viewer.html"; mime = "text/html; charset=utf-8";
        } else if (path.equals("/Decoder.js") || path.equals("/Player.js")
                || path.equals("/YUVCanvas.js")) {
            asset = path.substring(1); mime = "text/javascript; charset=utf-8";
        } else if (path.equals("/avc.wasm")) {
            asset = "avc.wasm"; mime = "application/wasm";
        } else if (path.equals("/LICENSE-broadway.txt")) {
            asset = "LICENSE-broadway.txt"; mime = "text/plain; charset=utf-8";
        } else {
            OutputStream out = c.socket.getOutputStream();
            byte[] body = "tidak ada".getBytes(StandardCharsets.UTF_8);
            String resp = "HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\n"
                    + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
            out.write(resp.getBytes(StandardCharsets.UTF_8));
            out.write(body);
            out.flush();
            c.close();
            return;
        }
        byte[] body = readAssetBytes(asset);
        OutputStream out = c.socket.getOutputStream();
        String resp = "HTTP/1.1 200 OK\r\nContent-Type: " + mime + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store, no-cache, must-revalidate\r\n"
                + "Pragma: no-cache\r\nExpires: 0\r\nConnection: close\r\n\r\n";
        out.write(resp.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
        c.close();
    }

    private byte[] readAssetBytes(String name) {
        try {
            InputStream in = getAssets().open(name);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[16384];
            int r;
            while ((r = in.read(tmp)) > 0) buf.write(tmp, 0, r);
            in.close();
            return buf.toByteArray();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private String readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        int b;
        while ((b = in.read()) != -1) {
            buf.write(b);
            if (b == end[matched]) {
                matched++;
                if (matched == 4) break;
            } else {
                matched = (b == '\r') ? 1 : 0;
            }
            if (buf.size() > 16384) break;
        }
        if (buf.size() == 0) return null;
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private String headerValue(String headers, String name) {
        for (String line : headers.split("\r\n")) {
            int i = line.indexOf(':');
            if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase(name)) {
                return line.substring(i + 1).trim();
            }
        }
        return "";
    }

    private String websocketAccept(String key) throws Exception {
        String combined = key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        byte[] digest = sha1.digest(combined.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(digest, Base64.NO_WRAP);
    }

    private void wsReadLoop(Client c, InputStream in) throws IOException {
        while (true) {
            int b0 = in.read();
            if (b0 == -1) break;
            int b1 = in.read();
            if (b1 == -1) break;
            int opcode = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) {
                int hi = in.read(), lo = in.read();
                if (hi == -1 || lo == -1) break;
                len = (hi << 8) | lo;
            } else if (len == 127) {
                len = 0;
                boolean eof = false;
                for (int i = 0; i < 8; i++) {
                    int bb = in.read();
                    if (bb == -1) { eof = true; break; }
                    len = (len << 8) | bb;
                }
                if (eof) break;
            }
            byte[] mask = new byte[4];
            if (masked) readFully(in, mask, 4);
            if (len > 1_000_000) break;
            byte[] payload = new byte[(int) len];
            readFully(in, payload, (int) len);
            if (masked) {
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];
            }
            if (opcode == 8) { c.sendFrame(0x8, payload); break; } // close echo
            if (opcode == 9) { c.sendFrame(0xA, payload); continue; } // ping->pong
            if (opcode == 1) {
                String text = new String(payload, StandardCharsets.UTF_8);
                int q = jsonInt(text, "quality", quality);
                int f = jsonInt(text, "fps", fps);
                if (q != quality || f != fps) reconfigure(q, f);
                else requestSyncFrame();
            }
        }
        clients.remove(c);
        viewerCount = clients.size();
        c.close();
    }

    private void readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int r = in.read(buf, off, len - off);
            if (r == -1) throw new IOException("eof");
            off += r;
        }
    }

    private int jsonInt(String json, String key, int def) {
        try {
            int i = json.indexOf("\"" + key + "\"");
            if (i < 0) return def;
            int colon = json.indexOf(':', i);
            int j = colon + 1;
            while (j < json.length() && !Character.isDigit(json.charAt(j))
                    && json.charAt(j) != '-') j++;
            int k = j;
            while (k < json.length() && Character.isDigit(json.charAt(k))) k++;
            return Integer.parseInt(json.substring(j, k));
        } catch (Exception e) {
            return def;
        }
    }

    private void broadcast(byte[] msg) {
        if (msg.length > 0 && msg[0] == 2) framesSent++;
        for (Client c : clients) {
            if (!c.send(msg)) {
                clients.remove(c);
                viewerCount = clients.size();
            }
        }
    }

    private byte[] jsonMsg(int type, String json) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        byte[] msg = new byte[1 + body.length];
        msg[0] = (byte) type;
        System.arraycopy(body, 0, msg, 1, body.length);
        return msg;
    }

    private byte[] frameMsg(int type, int flags, long ptsUs, byte[] payload) {
        byte[] msg = new byte[10 + payload.length];
        msg[0] = (byte) type;
        msg[1] = (byte) flags;
        for (int i = 0; i < 8; i++) {
            msg[2 + i] = (byte) ((ptsUs >> (56 - 8 * i)) & 0xFF);
        }
        System.arraycopy(payload, 0, msg, 10, payload.length);
        return msg;
    }

    private void writeInt(ByteArrayOutputStream out, int v) {
        out.write((v >> 24) & 0xFF);
        out.write((v >> 16) & 0xFF);
        out.write((v >> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private class Client {
        final Socket socket;
        boolean ws = false;
        private OutputStream out;
        Client(Socket s) { socket = s; }

        synchronized boolean send(byte[] msg) { return sendFrame(0x2, msg); }

        synchronized boolean sendFrame(int opcode, byte[] payload) {
            try {
                if (out == null) out = socket.getOutputStream();
                ByteArrayOutputStream head = new ByteArrayOutputStream();
                head.write(0x80 | opcode);
                int len = payload.length;
                if (len < 126) {
                    head.write(len);
                } else if (len <= 0xFFFF) {
                    head.write(126);
                    head.write((len >> 8) & 0xFF);
                    head.write(len & 0xFF);
                } else {
                    // WAJIB long: shift int >= 32 di Java di-mod 32, jadi
                    // (len >> 56) pada int menghasilkan byte sampah dan Chrome
                    // memutus koneksi. Keyframe 720p hampir selalu > 64KB,
                    // inilah bug "putus, menyambung ulang" di v1.0.0.
                    head.write(127);
                    long llen = len;
                    for (int i = 7; i >= 0; i--) head.write((int) ((llen >> (8 * i)) & 0xFF));
                }
                out.write(head.toByteArray());
                out.write(payload);
                out.flush();
                return true;
            } catch (IOException e) {
                close();
                return false;
            }
        }

        void close() {
            try { socket.close(); } catch (Exception ignored) {}
        }
    }

    // ---------- misc ----------
    private String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[8192];
            int r;
            while ((r = in.read(tmp)) > 0) buf.write(tmp, 0, r);
            in.close();
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "<html><body>viewer.html missing</body></html>";
        }
    }

    private String localIp() {
        try {
            List<NetworkInterface> ifaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            String fallback = null;
            for (NetworkInterface ni : ifaces) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address) {
                        String ip = addr.getHostAddress();
                        if (ni.getName().startsWith("wlan")
                                || ni.getName().startsWith("ap")
                                || ni.getName().startsWith("swlan")) return ip;
                        if (fallback == null) fallback = ip;
                    }
                }
            }
            if (fallback != null) return fallback;
        } catch (Exception ignored) {}
        return "IP-HP";
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            // IMPORTANCE_DEFAULT: LOW membuat ikon status bar disembunyikan
            // sistem. Aplikasi ini tidak pernah menyentuh DND/mode senyap.
            NotificationChannel ch = new NotificationChannel("mirror2",
                    "SankaMirror", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            nm.deleteNotificationChannel("mirror");
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, MirrorService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "mirror2")
                : new Notification.Builder(this);
        return b.setContentTitle("SankaMirror jalan")
                .setContentText("Mirror layar aktif di jaringan lokal")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentIntent(pi)
                .addAction(android.R.drawable.ic_media_pause, "STOP", stopPi)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(false)
                .build();
    }

    private synchronized void stopEverything() {
        if (!running && projection == null && serverSocket == null) return;
        running = false;
        encoding = false;
        if (orientationCheck != null) mainHandler.removeCallbacks(orientationCheck);
        if (displayManager != null && displayListener != null) {
            try { displayManager.unregisterDisplayListener(displayListener); }
            catch (Exception ignored) {}
            displayListener = null;
        }
        url = "";
        viewerCount = 0;
        encoderState = "mati";
        for (Client c : clients) c.close();
        clients.clear();
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (Exception ignored) {}
            serverSocket = null;
        }
        if (audioRecord != null) {
            try { audioRecord.stop(); } catch (Exception ignored) {}
            audioRecord.release();
            audioRecord = null;
        }
        if (audioEncoder != null) {
            try { audioEncoder.stop(); } catch (Exception ignored) {}
            audioEncoder.release();
            audioEncoder = null;
        }
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (videoEncoder != null) {
            try { videoEncoder.stop(); } catch (Exception ignored) {}
            videoEncoder.release();
            videoEncoder = null;
        }
        if (projection != null) {
            try { projection.stop(); } catch (Exception ignored) {}
            projection = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        stopForeground(true);
    }

    @Override public void onDestroy() {
        stopEverything();
        super.onDestroy();
    }
}
