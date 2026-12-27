package com.formylove.anton;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;

public final class MainActivity extends Activity {
    private static final String ORIGIN = "https://appassets.androidplatform.net";
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = ORIGIN + "/assets/index.html";
    private static final int PICK_AUDIO = 101;
    private static final Map<String, String> FILE_TYPES = new HashMap<>();
    static {
        FILE_TYPES.put("index.html", "text/html");
        FILE_TYPES.put("engine.js", "text/javascript");
        FILE_TYPES.put("android-bridge.js", "text/javascript");
        FILE_TYPES.put("character.glb", "model/gltf-binary");
    }

    private WebView web;
    private ValueCallback<Uri[]> audioCallback;
    private TextToSpeech tts;
    private volatile boolean speechReady = false;
    private volatile String voiceName = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String activeSpeech = null;
    private boolean fullscreen = false;
    private boolean destroyed = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(20, 13, 37));
        getWindow().setNavigationBarColor(Color.rgb(20, 13, 37));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        createWebView();
        initTts();
    }

    private void createWebView() {
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(20, 13, 37));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        // A user-selected audio file from Android's document chooser can be read.
        s.setAllowContentAccess(true);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        // The user taps the character, but speech starts after he walks forward.
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        web.addJavascriptInterface(new AppBridge(), "ForMyLoveNative");

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !HOME.equals(request.getUrl().toString());
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("blob".equals(u.getScheme()) || "data".equals(u.getScheme()) || "content".equals(u.getScheme())) {
                    return null; // Local media and the document picker only.
                }
                if (!"https".equals(u.getScheme()) || !HOST.equals(u.getHost()) ||
                    (u.getPort() != -1 && u.getPort() != 443)) {
                    return response(403, "Forbidden");
                }
                String path = u.getPath();
                if (path == null || !path.startsWith("/assets/")) return response(404, "Not Found");
                String file = path.substring("/assets/".length());
                String mime = FILE_TYPES.get(file);
                if (mime == null || !"GET".equals(request.getMethod())) return response(404, "Not Found");
                try {
                    InputStream stream = getAssets().open(file);
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Cache-Control", "no-store");
                    headers.put("X-Content-Type-Options", "nosniff");
                    return new WebResourceResponse(mime, file.endsWith(".glb") ? null : "UTF-8",
                            200, "OK", headers, stream);
                } catch (IOException e) {
                    return response(404, "Not Found");
                }
            }

            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                stopSpeech();
                if (view == web) {
                    web = null;
                    setContentView(new View(MainActivity.this));
                    view.destroy();
                    if (!destroyed) {
                        Toast.makeText(MainActivity.this, "Перезапуск 3D…", Toast.LENGTH_SHORT).show();
                        // Do not loop automatically if an unsupported device repeatedly crashes.
                        finish();
                    }
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                                       FileChooserParams params) {
                if (audioCallback != null) audioCallback.onReceiveValue(null);
                audioCallback = callback;
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("audio/*");
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivityForResult(pick, PICK_AUDIO);
                } catch (ActivityNotFoundException e) {
                    audioCallback.onReceiveValue(null);
                    audioCallback = null;
                    Toast.makeText(MainActivity.this, "Не найден выбор аудиофайлов", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
        });
        setContentView(web);
        web.loadUrl(HOME);
    }

    private WebResourceResponse response(int code, String reason) {
        return new WebResourceResponse("text/plain", "UTF-8", code, reason, new HashMap<>(),
                new ByteArrayInputStream(reason.getBytes(StandardCharsets.UTF_8)));
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_AUDIO || audioCallback == null) return;
        ArrayList<Uri> result = new ArrayList<>();
        if (resultCode == RESULT_OK && data != null) {
            ClipData clips = data.getClipData();
            if (clips != null) {
                for (int i = 0; i < clips.getItemCount(); i++) {
                    Uri uri = clips.getItemAt(i).getUri();
                    if (uri != null) result.add(uri);
                }
            } else if (data.getData() != null) result.add(data.getData());
        }
        ValueCallback<Uri[]> callback = audioCallback;
        audioCallback = null;
        callback.onReceiveValue(result.isEmpty() ? null : result.toArray(new Uri[0]));
    }

    private void js(String code) {
        if (web != null && !destroyed) web.evaluateJavascript(code, null);
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> ui.post(() -> {
            if (destroyed || tts == null || status != TextToSpeech.SUCCESS) return;
            try {
                // Select only an already installed Russian offline system voice.
                Set<Voice> voices = tts.getVoices();
                ArrayList<Voice> local = new ArrayList<>();
                if (voices != null) for (Voice v : voices) {
                    if ("ru".equals(v.getLocale().getLanguage()) &&
                        !v.isNetworkConnectionRequired() &&
                        (v.getFeatures() == null || !v.getFeatures().contains("notInstalled"))) local.add(v);
                }
                local.sort(Comparator.comparingInt(Voice::getQuality).reversed().thenComparing(Voice::getName));
                if (!local.isEmpty() && tts.setVoice(local.get(0)) == TextToSpeech.SUCCESS) {
                    voiceName = local.get(0).getName();
                    speechReady = true;
                    tts.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override public void onStart(String id) { emit(id, "start", 0); }
                        @Override public void onDone(String id) { emit(id, "end", 0); }
                        @Override public void onError(String id) { emit(id, "error", 0); }
                        @Override public void onError(String id, int code) { emit(id, "error", 0); }
                        @Override public void onRangeStart(String id, int start, int end, int frame) {
                            emit(id, "boundary", start);
                        }
                    });
                }
            } catch (Exception ignored) { speechReady = false; }
            js("window.__fmlSpeechRefresh && window.__fmlSpeechRefresh()");
        }));
    }

    private void emit(String id, String event, int charIndex) {
        ui.post(() -> {
            if (id == null || !id.equals(activeSpeech)) return;
            js("window.__fmlSpeechEvent && window.__fmlSpeechEvent(" +
                    JSONObject.quote(id) + "," + JSONObject.quote(event) + "," + charIndex + ")");
            if ("end".equals(event) || "error".equals(event)) activeSpeech = null;
        });
    }

    private void stopSpeech() {
        activeSpeech = null;
        if (tts != null) tts.stop();
    }

    public final class AppBridge {
        @JavascriptInterface public String voices() {
            if (!speechReady) return "[]";
            return "[{\"name\":" + JSONObject.quote(voiceName) + ",\"lang\":\"ru-RU\"}]";
        }
        @JavascriptInterface public void speak(String id, String text, float rate, float pitch) {
            if (id == null || !id.matches("[0-9]{1,12}") || text == null) return;
            ui.post(() -> {
                if (destroyed) return;
                stopSpeech();
                activeSpeech = id;
                if (!speechReady || tts == null || text.length() > TextToSpeech.getMaxSpeechInputLength()) {
                    emit(id, "error", 0);
                    return;
                }
                tts.setSpeechRate(Math.max(0.5f, Math.min(1.5f, rate)));
                tts.setPitch(Math.max(0.5f, Math.min(1.5f, pitch)));
                int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), id);
                if (result == TextToSpeech.ERROR) emit(id, "error", 0);
            });
        }
        @JavascriptInterface public void cancel() { ui.post(MainActivity.this::stopSpeech); }
        @JavascriptInterface public void toggleFullscreen() { ui.post(() -> setFullscreen(!fullscreen)); }
    }

    private void setFullscreen(boolean value) {
        fullscreen = value;
        int flags = value ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION : 0;
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && fullscreen) setFullscreen(true);
    }

    @Override public void onBackPressed() {
        if (fullscreen) { setFullscreen(false); return; }
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("(function(){var p=document.getElementById('panel');if(p&&p.classList.contains('open')){p.classList.remove('open');return true}return false})()",
                result -> { if (!"true".equals(result)) finish(); });
    }

    @Override protected void onPause() {
        js("window.__forMyLoveAndroidPause && window.__forMyLoveAndroidPause()");
        stopSpeech();
        if (web != null) { web.onPause(); web.pauseTimers(); }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) { web.resumeTimers(); web.onResume(); }
    }

    @Override protected void onDestroy() {
        destroyed = true;
        stopSpeech();
        if (tts != null) { tts.shutdown(); tts = null; }
        if (audioCallback != null) { audioCallback.onReceiveValue(null); audioCallback = null; }
        if (web != null) { web.removeJavascriptInterface("ForMyLoveNative"); web.destroy(); web = null; }
        super.onDestroy();
    }
}
