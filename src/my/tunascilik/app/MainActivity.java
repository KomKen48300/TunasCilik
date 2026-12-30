package my.tunascilik.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int APK_VERSION_CODE = 7;
    private static final int BUNDLED_OTA_VERSION = 7;
    private static final String BUNDLED_VERSION_NAME = "1.2.0";
    private static final String OTA_MANIFEST_URL =
        "https://raw.githubusercontent.com/KomKen48300/TunasCilik/main/ota/version.json";
    private static final String PREFS_OTA = "tunascilik_ota";
    private static final String KEY_OTA_VERSION = "ota_version";
    private static final String KEY_OTA_VER_NAME = "ota_version_name";
    private static final String KEY_OTA_SHA256 = "ota_sha256";

    private WebView webView;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private volatile float ttsRate = 0.88f;
    private volatile float audioVolume = 0.92f;
    private MediaPlayer animalPlayer;
    private long lastBackPressMs = 0L;
    private OnBackInvokedCallback backCallback;
    private volatile boolean immersiveFullscreen = false;

    private final ExecutorService otaExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean otaChecking = new AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile String activeSource = "bundled";
    private volatile String pendingVersionName = "";
    private volatile String pendingNotes = "";
    private volatile boolean needsApkUpdate = false;
    private volatile String remoteApkUrl = "";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Keep screen gently awake while child is playing or watching calming visuals
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }

        // Initialize native Android TextToSpeech (Malay ms-MY)
        tts = new TextToSpeech(this, this);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#1B3A24"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setLongClickable(false);
        webView.setOnLongClickListener(v -> true);
        webView.setHapticFeedbackEnabled(false);
        webView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or_, ob) -> {
            if (immersiveFullscreen) {
                updateGestureExclusionRects(true);
            }
        });

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new TtsBridge(), "AndroidTTS");
        webView.addJavascriptInterface(new AudioBridge(), "AndroidAudio");
        webView.addJavascriptInterface(new OtaBridge(), "AndroidOTA");
        webView.addJavascriptInterface(new UiBridge(), "AndroidUI");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request != null && request.getUrl() != null ? request.getUrl().toString() : "";
                String otaPrefix = "file://" + getOtaDir().getAbsolutePath();
                return !(url.startsWith("file:///android_asset/") || url.startsWith(otaPrefix));
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                // Automatic OTA rollback if a downloaded OTA HTML fails to load
                if (request != null && request.isForMainFrame() && "ota".equals(activeSource)) {
                    rollbackOtaToBundled();
                }
            }
        });

        setContentView(webView);
        loadBestAvailableHtml();

        // Android 13+ predictive back support
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::handleSmartBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback
            );
        }

        // Silent background OTA check 2.5s after launch (zero impact when offline)
        mainHandler.postDelayed(() -> checkForOtaUpdate(false), 2500L);
    }

    private void rollbackOtaToBundled() {
        try {
            File otaHtml = getOtaHtmlFile();
            if (otaHtml.exists()) otaHtml.delete();
            getSharedPreferences(PREFS_OTA, MODE_PRIVATE).edit().clear().apply();
        } catch (Exception ignored) {}
        activeSource = "bundled";
        runOnUiThread(() -> {
            if (webView != null) {
                webView.loadUrl("file:///android_asset/index.html");
            }
        });
    }

    private void updateGestureExclusionRects(final boolean exclude) {
        if (Build.VERSION.SDK_INT < 29 || webView == null) return;
        webView.post(() -> {
            try {
                if (!exclude) {
                    webView.setSystemGestureExclusionRects(Collections.emptyList());
                    return;
                }
                int w = webView.getWidth();
                int h = webView.getHeight();
                if (w <= 0 || h <= 0) return;
                float density = getResources().getDisplayMetrics().density;
                int edgeW = Math.round(48f * density);
                int maxH = Math.min(h, Math.round(200f * density));
                int top = Math.max(0, (h - maxH) / 2);
                int bottom = Math.min(h, top + maxH);
                List<Rect> rects = new ArrayList<>(2);
                rects.add(new Rect(0, top, edgeW, bottom));
                rects.add(new Rect(Math.max(0, w - edgeW), top, w, bottom));
                webView.setSystemGestureExclusionRects(rects);
            } catch (Exception ignored) {}
        });
    }

    @SuppressWarnings("deprecation")
    private void applySystemBars(final boolean fullscreen) {
        immersiveFullscreen = fullscreen;
        updateGestureExclusionRects(fullscreen);
        runOnUiThread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    WindowInsetsController controller = getWindow().getInsetsController();
                    if (controller != null) {
                        if (fullscreen) {
                            controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                            controller.setSystemBarsBehavior(
                                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            );
                        } else {
                            controller.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                        }
                    }
                } else {
                    View decor = getWindow().getDecorView();
                    if (fullscreen) {
                        decor.setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                        );
                    } else {
                        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
                    }
                }
            } catch (Exception ignored) {}
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && immersiveFullscreen) {
            applySystemBars(true);
        }
    }

    private File getOtaDir() {
        return new File(getFilesDir(), "ota");
    }

    private File getOtaHtmlFile() {
        return new File(getOtaDir(), "index.html");
    }

    private int getActiveOtaVersion() {
        SharedPreferences prefs = getSharedPreferences(PREFS_OTA, MODE_PRIVATE);
        int savedVer = prefs.getInt(KEY_OTA_VERSION, 0);
        File otaHtml = getOtaHtmlFile();
        if (savedVer > BUNDLED_OTA_VERSION && otaHtml.exists() && otaHtml.length() > 50000L) {
            return savedVer;
        }
        return BUNDLED_OTA_VERSION;
    }

    private String getActiveVersionName() {
        SharedPreferences prefs = getSharedPreferences(PREFS_OTA, MODE_PRIVATE);
        int savedVer = prefs.getInt(KEY_OTA_VERSION, 0);
        File otaHtml = getOtaHtmlFile();
        if (savedVer > BUNDLED_OTA_VERSION && otaHtml.exists() && otaHtml.length() > 50000L) {
            return prefs.getString(KEY_OTA_VER_NAME, BUNDLED_VERSION_NAME);
        }
        return BUNDLED_VERSION_NAME;
    }

    private void loadBestAvailableHtml() {
        SharedPreferences prefs = getSharedPreferences(PREFS_OTA, MODE_PRIVATE);
        int savedVer = prefs.getInt(KEY_OTA_VERSION, 0);
        File otaHtml = getOtaHtmlFile();
        if (savedVer > BUNDLED_OTA_VERSION && otaHtml.exists() && otaHtml.length() > 50000L) {
            activeSource = "ota";
            webView.loadUrl("file://" + otaHtml.getAbsolutePath());
        } else {
            activeSource = "bundled";
            webView.loadUrl("file:///android_asset/index.html");
        }
    }

    @SuppressWarnings("deprecation")
    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo active = cm.getActiveNetworkInfo();
            return active != null && active.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    private void notifyJsOtaStatus(final String status, final String message) {
        if (webView == null) return;
        final String js = "try{if(typeof window.onOtaStatus==='function')window.onOtaStatus("
            + JSONObject.quote(status) + "," + JSONObject.quote(message) + ");}catch(e){}";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(js, null);
        });
    }

    private void notifyJsOtaReady(final String versionName, final String notes) {
        if (webView == null) return;
        final String js = "try{if(typeof window.onOtaUpdateReady==='function')window.onOtaUpdateReady("
            + JSONObject.quote(versionName) + "," + JSONObject.quote(notes) + ");}catch(e){}";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(js, null);
        });
    }

    private void checkForOtaUpdate(final boolean userInitiated) {
        if (!otaChecking.compareAndSet(false, true)) {
            if (userInitiated) {
                notifyJsOtaStatus("checking", "Sedang menyemak kemaskini...");
            }
            return;
        }
        otaExecutor.execute(() -> {
            try {
                if (!isNetworkAvailable()) {
                    if (userInitiated) {
                        notifyJsOtaStatus("offline", "Tiada sambungan Internet. Aplikasi berjalan secara luar talian.");
                    }
                    return;
                }
                if (userInitiated) {
                    notifyJsOtaStatus("checking", "Menyemak versi terkini...");
                }

                String manifestUrl = OTA_MANIFEST_URL + "?t=" + System.currentTimeMillis();
                byte[] manifestBytes = httpGetBytes(manifestUrl, 1024 * 64);
                JSONObject manifest = new JSONObject(new String(manifestBytes, StandardCharsets.UTF_8));

                int remoteVer = manifest.optInt("otaVersion", 0);
                int minApk = manifest.optInt("minApkVersionCode", 0);
                String apkUrl = manifest.optString("apkUrl", "");
                String remoteVerName = manifest.optString("versionName", "");
                String htmlUrl = manifest.optString("htmlUrl", "");
                String expectedSha = manifest.optString("htmlSha256", "").trim().toLowerCase(Locale.US);
                String notes = manifest.optString("notes", "Kemaskini baharu TunasCilik tersedia!");
                String soundsBaseUrl = manifest.optString("soundsBaseUrl", "");
                JSONArray soundsArr = manifest.optJSONArray("sounds");

                if (minApk > APK_VERSION_CODE && apkUrl.startsWith("https://")) {
                    needsApkUpdate = true;
                    remoteApkUrl = apkUrl;
                } else {
                    needsApkUpdate = false;
                    remoteApkUrl = apkUrl;
                }

                int currentVer = getActiveOtaVersion();
                if (remoteVer <= currentVer || htmlUrl.isEmpty() || !htmlUrl.startsWith("https://")) {
                    if (userInitiated) {
                        if (needsApkUpdate) {
                            notifyJsOtaStatus("apk_update", "Versi APK baharu (v" + remoteVerName + ") tersedia dengan ciri Android terkini!");
                        } else {
                            notifyJsOtaStatus("uptodate", "TunasCilik sudah berada pada versi terkini (v" + getActiveVersionName() + ").");
                        }
                    }
                    return;
                }

                if (userInitiated) {
                    notifyJsOtaStatus("downloading", "Memuat turun kemaskini v" + remoteVerName + "...");
                }

                File otaDir = getOtaDir();
                if (!otaDir.exists()) otaDir.mkdirs();
                File tmpHtml = new File(otaDir, "index.html.tmp");
                byte[] htmlBytes = httpGetBytes(htmlUrl + "?v=" + remoteVer, 10 * 1024 * 1024);

                if (htmlBytes.length < 50000) {
                    throw new Exception("Fail HTML terlalu kecil atau tidak lengkap");
                }
                String headCheck = new String(htmlBytes, 0, Math.min(htmlBytes.length, 512), StandardCharsets.UTF_8);
                String tailCheck = new String(
                    htmlBytes, Math.max(0, htmlBytes.length - 512), Math.min(htmlBytes.length, 512), StandardCharsets.UTF_8
                );
                if (!headCheck.contains("<!DOCTYPE html") || !tailCheck.contains("</html>")) {
                    throw new Exception("Struktur HTML tidak sah");
                }
                String actualSha = sha256Hex(htmlBytes);
                if (!expectedSha.isEmpty() && !expectedSha.equals(actualSha)) {
                    throw new Exception("Semakan integriti SHA-256 tidak sepadan");
                }

                try (FileOutputStream fos = new FileOutputStream(tmpHtml)) {
                    fos.write(htmlBytes);
                    fos.flush();
                }

                if (!soundsBaseUrl.isEmpty() && soundsBaseUrl.startsWith("https://") && soundsArr != null) {
                    File soundsDir = new File(otaDir, "sounds");
                    if (!soundsDir.exists()) soundsDir.mkdirs();
                    for (int i = 0; i < soundsArr.length(); i++) {
                        String sid = soundsArr.optString(i, "").trim();
                        if (!sid.matches("[a-z0-9_]+")) continue;
                        File localSnd = new File(soundsDir, sid + ".mp3");
                        if (localSnd.exists() && localSnd.length() > 500) continue;
                        if (bundledSoundExists(sid)) continue;
                        try {
                            byte[] sndBytes = httpGetBytes(soundsBaseUrl + sid + ".mp3?v=" + remoteVer, 2 * 1024 * 1024);
                            if (sndBytes.length > 500) {
                                File tmpSnd = new File(soundsDir, sid + ".mp3.tmp");
                                try (FileOutputStream sfos = new FileOutputStream(tmpSnd)) {
                                    sfos.write(sndBytes);
                                }
                                if (localSnd.exists()) localSnd.delete();
                                tmpSnd.renameTo(localSnd);
                            }
                        } catch (Exception ignored) {}
                    }
                }

                File finalHtml = getOtaHtmlFile();
                if (finalHtml.exists()) finalHtml.delete();
                if (!tmpHtml.renameTo(finalHtml)) {
                    throw new Exception("Gagal menyimpan fail kemaskini");
                }

                SharedPreferences prefs = getSharedPreferences(PREFS_OTA, MODE_PRIVATE);
                prefs.edit()
                    .putInt(KEY_OTA_VERSION, remoteVer)
                    .putString(KEY_OTA_VER_NAME, remoteVerName.isEmpty() ? ("OTA-" + remoteVer) : remoteVerName)
                    .putString(KEY_OTA_SHA256, actualSha)
                    .apply();

                pendingVersionName = remoteVerName.isEmpty() ? ("v" + remoteVer) : remoteVerName;
                pendingNotes = notes;

                notifyJsOtaReady(pendingVersionName, pendingNotes);
                notifyJsOtaStatus("ready", "Kemaskini v" + pendingVersionName + " telah dimuat turun! Ketik Muat Semula untuk aktifkan.");
                runOnUiThread(() -> Toast.makeText(
                    MainActivity.this,
                    "TunasCilik v" + pendingVersionName + " sedia! Buka semula atau ketik Muat Semula.",
                    Toast.LENGTH_LONG
                ).show());
            } catch (Exception e) {
                if (userInitiated) {
                    notifyJsOtaStatus("error", "Tidak dapat menyemak kemaskini sekarang. Cuba sebentar lagi.");
                }
            } finally {
                otaChecking.set(false);
            }
        });
    }

    private boolean bundledSoundExists(String id) {
        try {
            AssetFileDescriptor afd = getAssets().openFd("sounds/" + id + ".mp3");
            afd.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private byte[] httpGetBytes(String urlStr, int maxBytes) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "TunasCilik-Android/" + BUNDLED_VERSION_NAME);
            conn.setRequestProperty("Cache-Control", "no-cache");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new Exception("HTTP " + code);
            }
            try (InputStream is = new BufferedInputStream(conn.getInputStream());
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = is.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) throw new Exception("Saiz fail melebihi had");
                    baos.write(buf, 0, n);
                }
                return baos.toByteArray();
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(data);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS && tts != null) {
            Locale msMy = new Locale("ms", "MY");
            int res = tts.setLanguage(msMy);
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                Locale idId = new Locale("id", "ID");
                int resId = tts.setLanguage(idId);
                if (resId == TextToSpeech.LANG_MISSING_DATA || resId == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.getDefault());
                }
            }
            tts.setSpeechRate(ttsRate);
            tts.setPitch(1.04f);
            ttsReady = true;
        }
    }

    private synchronized void releaseAnimalPlayer() {
        if (animalPlayer != null) {
            try {
                if (animalPlayer.isPlaying()) {
                    animalPlayer.stop();
                }
            } catch (Exception ignored) {}
            try {
                animalPlayer.release();
            } catch (Exception ignored) {}
            animalPlayer = null;
        }
    }

    private void handleSmartBack() {
        if (webView == null) {
            finish();
            return;
        }
        webView.evaluateJavascript(
            "(function(){ return typeof window.handleAndroidBack === 'function' ? window.handleAndroidBack() : 'exit'; })()",
            value -> {
                if (value != null && value.contains("handled")) {
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastBackPressMs < 2000L) {
                    finish();
                } else {
                    lastBackPressMs = now;
                    Toast.makeText(MainActivity.this, "Tekan sekali lagi untuk keluar TunasCilik", Toast.LENGTH_SHORT).show();
                }
            }
        );
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (Build.VERSION.SDK_INT < 33) {
            handleSmartBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseAnimalPlayer();
        if (tts != null) {
            tts.stop();
        }
        if (webView != null) {
            webView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (immersiveFullscreen) {
            applySystemBars(true);
        }
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        otaExecutor.shutdownNow();
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        releaseAnimalPlayer();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    private class TtsBridge {
        @JavascriptInterface
        public void speak(final String text) {
            if (!ttsReady || tts == null || text == null || text.trim().isEmpty()) return;
            runOnUiThread(() -> {
                try {
                    tts.stop();
                    tts.setSpeechRate(ttsRate);
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tunascilik_tts");
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void setRate(final float rate) {
            ttsRate = Math.max(0.55f, Math.min(1.35f, rate));
            if (ttsReady && tts != null) {
                runOnUiThread(() -> {
                    try { tts.setSpeechRate(ttsRate); } catch (Exception ignored) {}
                });
            }
        }

        @JavascriptInterface
        public void stop() {
            if (tts == null) return;
            runOnUiThread(() -> {
                try {
                    tts.stop();
                } catch (Exception ignored) {}
            });
        }
    }

    private class AudioBridge {
        @JavascriptInterface
        public void setVolume(final float vol) {
            audioVolume = Math.max(0.15f, Math.min(1.0f, vol));
        }

        @JavascriptInterface
        public boolean play(final String id) {
            if (id == null || !id.matches("[a-z0-9_]+")) return false;
            runOnUiThread(() -> {
                releaseAnimalPlayer();
                MediaPlayer mp = new MediaPlayer();
                try {
                    mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());

                    File otaSound = new File(new File(getOtaDir(), "sounds"), id + ".mp3");
                    if (otaSound.exists() && otaSound.length() > 0) {
                        mp.setDataSource(otaSound.getAbsolutePath());
                    } else {
                        AssetFileDescriptor afd = getAssets().openFd("sounds/" + id + ".mp3");
                        mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                        afd.close();
                    }
                    float v = audioVolume;
                    mp.setVolume(v, v);
                    mp.setOnCompletionListener(player -> releaseAnimalPlayer());
                    mp.setOnErrorListener((player, what, extra) -> {
                        releaseAnimalPlayer();
                        return true;
                    });
                    mp.prepare();
                    animalPlayer = mp;
                    mp.start();
                } catch (Exception e) {
                    try { mp.release(); } catch (Exception ignored) {}
                }
            });
            return true;
        }

        @JavascriptInterface
        public void stop() {
            runOnUiThread(MainActivity.this::releaseAnimalPlayer);
        }
    }

    private class OtaBridge {
        @JavascriptInterface
        public String getInfo() {
            try {
                JSONObject o = new JSONObject();
                o.put("versionName", getActiveVersionName());
                o.put("otaVersion", getActiveOtaVersion());
                o.put("bundledVersion", BUNDLED_OTA_VERSION);
                o.put("apkVersionCode", APK_VERSION_CODE);
                o.put("source", activeSource);
                o.put("pendingVersion", pendingVersionName);
                o.put("pendingNotes", pendingNotes);
                o.put("needsApkUpdate", needsApkUpdate);
                o.put("apkUrl", remoteApkUrl);
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public void checkNow() {
            checkForOtaUpdate(true);
        }

        @JavascriptInterface
        public void applyNow() {
            runOnUiThread(() -> {
                pendingVersionName = "";
                pendingNotes = "";
                loadBestAvailableHtml();
            });
        }

        @JavascriptInterface
        public void openApkDownload(final String url) {
            if (url == null) return;
            if (!(url.startsWith("https://github.com/KomKen48300/TunasCilik/")
                    || url.startsWith("https://drive.google.com/"))) {
                return;
            }
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(i);
                } catch (Exception ignored) {}
            });
        }
    }

    private class UiBridge {
        @JavascriptInterface
        public void setFullscreen(final boolean enabled) {
            applySystemBars(enabled);
        }

        @JavascriptInterface
        public void setOrientation(final String mode) {
            runOnUiThread(() -> {
                try {
                    if ("landscape".equals(mode)) {
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                    } else if ("portrait".equals(mode)) {
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
                    } else {
                        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                    }
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void haptic(final int ms) {
            final int dur = Math.max(8, Math.min(60, ms));
            try {
                Vibrator v = null;
                if (Build.VERSION.SDK_INT >= 31) {
                    VibratorManager vm = (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    if (vm != null) v = vm.getDefaultVibrator();
                } else {
                    v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                }
                if (v == null || !v.hasVibrator()) return;
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(dur, 72));
                } else {
                    v.vibrate(dur);
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public boolean isPinned() {
            try {
                ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                return am != null && am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void pinApp() {
            runOnUiThread(() -> {
                try {
                    startLockTask();
                } catch (Exception e) {
                    Toast.makeText(
                        MainActivity.this,
                        "Aktifkan 'App Pinning' dalam Tetapan Android > Keselamatan terlebih dahulu.",
                        Toast.LENGTH_LONG
                    ).show();
                }
            });
        }

        @JavascriptInterface
        public void unpinApp() {
            runOnUiThread(() -> {
                try {
                    stopLockTask();
                } catch (Exception ignored) {}
            });
        }
    }
}
