package com.cart3r.ai;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.util.Locale;

public class Cart3rActivity extends Activity {

    private WebView webView;
    private TextToSpeech textToSpeech;
    private boolean ttsReady = false;
    private String pendingText = "";

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());

        // Khởi tạo bộ đọc văn bản Android.
        textToSpeech = new TextToSpeech(
                getApplicationContext(),
                status -> {
                    if (status == TextToSpeech.SUCCESS) {
                        int result = textToSpeech.setLanguage(
                                new Locale("vi", "VN")
                        );

                        ttsReady =
                                result != TextToSpeech.LANG_MISSING_DATA
                                && result != TextToSpeech.LANG_NOT_SUPPORTED;

                        if (ttsReady && !pendingText.isEmpty()) {
                            String text = pendingText;
                            pendingText = "";
                            speakVietnamese(text);
                        }
                    } else {
                        ttsReady = false;
                    }
                }
        );

        // Kết nối Java với JavaScript của website.
        webView.addJavascriptInterface(
                new Cart3rSpeechBridge(),
                "Cart3rTTS"
        );

        webView.loadUrl("https://cart3r-deepseek.onrender.com");
    }

    private void speakVietnamese(String text) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }

        if (textToSpeech == null || !ttsReady) {
            pendingText = text;

            Toast.makeText(
                    this,
                    "Bộ đọc đang khởi động hoặc chưa có giọng tiếng Việt.",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        textToSpeech.setSpeechRate(0.95f);
        textToSpeech.setPitch(1.0f);

        textToSpeech.speak(
                text,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "CART3R_SPEECH"
        );
    }

    private class Cart3rSpeechBridge {

        @JavascriptInterface
        public void speak(String text) {
            mainHandler.post(() -> speakVietnamese(text));
        }

        @JavascriptInterface
        public void stop() {
            mainHandler.post(() -> {
                pendingText = "";

                if (textToSpeech != null) {
                    textToSpeech.stop();
                }
            });
        }

        @JavascriptInterface
        public boolean isReady() {
            return ttsReady;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.removeJavascriptInterface("Cart3rTTS");
            webView.destroy();
            webView = null;
        }

        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
            textToSpeech = null;
        }

        super.onDestroy();
    }
}
