package com.cart3r.ai;

import android.app.Activity;
import android.content.Intent;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.InputStream;
import java.util.Locale;

public class Cart3rActivity extends Activity {

    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int CAMERA_REQUEST = 1002;

    private WebView webView;
    private TextToSpeech textToSpeech;
    private boolean ttsReady = false;
    private String pendingText = "";

    private ValueCallback<Uri[]> fileCallback;
    private Uri cameraUri;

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
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);

        webView.setWebViewClient(new WebViewClient());

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams params
            ) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }

                fileCallback = callback;

                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("image/*");

                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "Chọn ảnh"),
                            FILE_CHOOSER_REQUEST
                    );
                    return true;
                } catch (Exception e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(
                            Cart3rActivity.this,
                            "Không mở được thư viện ảnh.",
                            Toast.LENGTH_LONG
                    ).show();
                    return false;
                }
            }
        });

        webView.addJavascriptInterface(
                new Cart3rBridge(),
                "Cart3rTTS"
        );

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

        webView.loadUrl("https://cart3r-deepseek.onrender.com");
    }

    private void openCamera() {
        try {
            ContentValues values = new ContentValues();
            values.put(
                    MediaStore.Images.Media.DISPLAY_NAME,
                    "CART3R_" + System.currentTimeMillis() + ".jpg"
            );
            values.put(
                    MediaStore.Images.Media.MIME_TYPE,
                    "image/jpeg"
            );

            if (android.os.Build.VERSION.SDK_INT >= 29) {
                values.put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/CART3R"
                );
            }

            cameraUri = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
            );

            if (cameraUri == null) {
                throw new Exception("Không tạo được vị trí lưu ảnh.");
            }

            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            intent.addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            );

            startActivityForResult(intent, CAMERA_REQUEST);

        } catch (Exception e) {
            cameraUri = null;
            Toast.makeText(
                    this,
                    "Không mở được camera: " + e.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private void sendCameraImageToWeb() {
        if (cameraUri == null || webView == null) {
            return;
        }

        final Uri resultUri = cameraUri;
        cameraUri = null;

        new Thread(() -> {
            try {
                StringBuilder encoded = new StringBuilder();
                InputStream input = getContentResolver()
                        .openInputStream(resultUri);

                if (input == null) {
                    throw new Exception("Không đọc được ảnh.");
                }

                byte[] buffer = new byte[8192];
                int count;

                java.io.ByteArrayOutputStream output =
                        new java.io.ByteArrayOutputStream();

                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }

                input.close();

                String base64 = android.util.Base64.encodeToString(
                        output.toByteArray(),
                        android.util.Base64.NO_WRAP
                );

                encoded.append("data:image/jpeg;base64,");
                encoded.append(base64);

                String dataUrl = encoded.toString();

                mainHandler.post(() -> {
                    if (webView != null) {
                        String escaped = dataUrl
                                .replace("\\", "\\\\")
                                .replace("'", "\\'")
                                .replace("\n", "");

                        webView.evaluateJavascript(
                                "window.cart3rReceiveCameraImage('" +
                                escaped + "')",
                                null
                        );
                    }
                });

            } catch (Exception e) {
                mainHandler.post(() ->
                        Toast.makeText(
                                this,
                                "Không xử lý được ảnh camera.",
                                Toast.LENGTH_LONG
                        ).show()
                );
            }
        }).start();
    }

    private void speakVietnamese(String text) {
        if (text == null || text.trim().isEmpty()) return;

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

    private class Cart3rBridge {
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

        @JavascriptInterface
        public void openCamera() {
            mainHandler.post(() -> Cart3rActivity.this.openCamera());
        }
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == FILE_CHOOSER_REQUEST) {
            Uri[] results = null;

            if (resultCode == RESULT_OK && data != null) {
                Uri selected = data.getData();
                if (selected != null) {
                    results = new Uri[]{selected};
                }
            }

            if (fileCallback != null) {
                fileCallback.onReceiveValue(results);
                fileCallback = null;
            }
            return;
        }

        if (requestCode == CAMERA_REQUEST) {
            if (resultCode == RESULT_OK) {
                sendCameraImageToWeb();
            } else {
                cameraUri = null;
                Toast.makeText(
                        this,
                        "Bạn đã hủy chụp ảnh.",
                        Toast.LENGTH_SHORT
                ).show();
            }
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
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
        }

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
