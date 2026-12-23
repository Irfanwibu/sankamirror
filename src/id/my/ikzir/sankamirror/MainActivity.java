package id.my.ikzir.sankamirror;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1001;
    private static final int REQ_PERMS = 1002;
    private Spinner qualitySpinner;
    private Spinner fpsSpinner;
    private TextView statusText;
    private TextView urlText;
    private Button toggleButton;
    private Button batteryButton;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshUi();
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.rgb(12, 14, 20));

        TextView title = text("SankaMirror", 30, Color.rgb(255, 143, 171));
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView sub = text("Mirror layar HP ke browser di jaringan lokal (hotspot/WiFi yang sama). "
                + "Tanpa server luar, tanpa akun.", 15, Color.rgb(243, 234, 217));
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);

        root.addView(label("Kualitas (sisi pendek)"));
        qualitySpinner = spinner(new String[]{"480p", "720p", "1080p"}, 1);
        root.addView(qualitySpinner);
        root.addView(label("Frame rate"));
        fpsSpinner = spinner(new String[]{"30 fps", "60 fps"}, 0);
        root.addView(fpsSpinner);

        toggleButton = new Button(this);
        toggleButton.setTextSize(18);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(60));
        bp.topMargin = dp(24);
        toggleButton.setLayoutParams(bp);
        toggleButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onToggle(); }
        });
        root.addView(toggleButton);

        batteryButton = new Button(this);
        batteryButton.setText("Izinkan jalan di latar belakang (anti putus)");
        batteryButton.setTextSize(15);
        LinearLayout.LayoutParams bb = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        bb.topMargin = dp(12);
        batteryButton.setLayoutParams(bb);
        batteryButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestBatteryExemption(); }
        });
        root.addView(batteryButton);

        statusText = text("", 16, Color.WHITE);
        statusText.setPadding(0, dp(20), 0, 0);
        root.addView(statusText);
        urlText = text("", 20, Color.rgb(255, 180, 84));
        urlText.setTextIsSelectable(true);
        root.addView(urlText);

        TextView help = text("\nCara pakai:\n"
                + "1. Nyalakan hotspot HP, sambungkan Mac ke hotspot itu.\n"
                + "2. Tekan MULAI MIRROR, izinkan perekaman layar (Android mewajibkan izin ini setiap kali mulai).\n"
                + "3. Buka alamat di atas di Chrome Mac.\n"
                + "4. Di halaman web tekan \"Aktifkan Suara\", lalu window-capture jendela Chrome itu di TikTok LIVE Studio.\n\n"
                + "Catatan: hanya jaringan lokal. Siapa pun di hotspot/WiFi yang sama bisa membuka alamat ini, "
                + "jadi jangan pakai di WiFi publik. Sebagian aplikasi bisa memblokir audio internalnya "
                + "atau tampil hitam (DRM) — itu aturan Android/aplikasinya, bukan bug.", 14,
                Color.rgb(200, 200, 210));
        root.addView(help);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        refreshUi();
    }

    private boolean batteryExempt() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void requestBatteryExemption() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                Toast.makeText(this, "Buka Pengaturan > Baterai > SankaMirror > "
                        + "Tidak dibatasi", Toast.LENGTH_LONG).show();
            }
        }
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 15, Color.rgb(243, 234, 217));
        t.setPadding(0, dp(18), 0, dp(4));
        return t;
    }

    private Spinner spinner(String[] items, int selected) {
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, items);
        sp.setAdapter(adapter);
        sp.setSelection(selected);
        sp.setBackgroundColor(Color.rgb(27, 32, 51));
        return sp;
    }

    private int selectedQuality() {
        int[] q = {480, 720, 1080};
        return q[qualitySpinner.getSelectedItemPosition()];
    }

    private int selectedFps() {
        return fpsSpinner.getSelectedItemPosition() == 1 ? 60 : 30;
    }

    private void onToggle() {
        if (MirrorService.isRunning()) {
            Intent i = new Intent(this, MirrorService.class);
            i.setAction(MirrorService.ACTION_STOP);
            startService(i);
            handler.postDelayed(new Runnable() {
                @Override public void run() { refreshUi(); }
            }, 500);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                || (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMS);
            return;
        }
        requestCapture();
    }

    private void requestCapture() {
        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                                   int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS) {
            // Audio internal butuh RECORD_AUDIO; tanpa itu mirror tetap jalan tanpa suara.
            requestCapture();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CAPTURE) return;
        if (resultCode != RESULT_OK || data == null) {
            Toast.makeText(this, "Izin perekaman layar ditolak", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, MirrorService.class);
        i.setAction(MirrorService.ACTION_START);
        i.putExtra(MirrorService.EXTRA_RESULT_CODE, resultCode);
        i.putExtra(MirrorService.EXTRA_DATA, data);
        i.putExtra(MirrorService.EXTRA_QUALITY, selectedQuality());
        i.putExtra(MirrorService.EXTRA_FPS, selectedFps());
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        handler.postDelayed(new Runnable() {
            @Override public void run() { refreshUi(); }
        }, 800);
    }

    private void refreshUi() {
        if (toggleButton == null) return;
        boolean running = MirrorService.isRunning();
        toggleButton.setText(running ? "STOP MIRROR" : "MULAI MIRROR");
        // HyperOS suka membunuh service di latar belakang: tanpa pengecualian
        // baterai mirror bisa putus sendiri. Tombol hilang setelah diizinkan.
        batteryButton.setVisibility(batteryExempt() ? View.GONE : View.VISIBLE);
        if (running) {
            String err = MirrorService.getLastError();
            statusText.setText("Mirror jalan. Buka alamat ini di Chrome Mac:\n"
                    + "Viewer tersambung: " + MirrorService.getViewerCount()
                    + " | Encoder: " + MirrorService.getEncoderState()
                    + " | Frame terkirim: " + MirrorService.getFramesSent()
                    + "\nAudio: " + MirrorService.getAudioState()
                    + " | format " + MirrorService.getAudioFormatDesc()
                    + " | level " + MirrorService.getAudioRmsDb() + " dB"
                    + " | chunk " + MirrorService.getAudioChunks()
                    + " | restart " + MirrorService.getAudioRestarts()
                    + (MirrorService.getAudioError().isEmpty() ? ""
                        : "\nError audio: " + MirrorService.getAudioError())
                    + "\nViewer putus: " + MirrorService.getDisconnectCount() + "x"
                    + (MirrorService.getLastDisconnect().isEmpty() ? ""
                        : " (" + MirrorService.getLastDisconnect() + ")")
                    + " | frame dibuang (viewer lambat): " + MirrorService.getDroppedSlow()
                    + (err.isEmpty() ? "" : "\nError terakhir: " + err));
            urlText.setText(MirrorService.getUrl());
        } else {
            statusText.setText("Mirror mati.");
            urlText.setText("");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(refresher);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresher);
    }
}
