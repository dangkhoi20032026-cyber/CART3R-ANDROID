package com.cart3r.ai;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class Cart3rActivity extends Activity {

    private static final int FILE_CHOOSER_REQUEST = 1001;
private static final int CAMERA_REQUEST = 1002;
private static final int CAMERA_PERMISSION_REQUEST = 1003;
private static final int WEB_PERMISSION_REQUEST = 1004;
private static final int NOTIFICATION_PERMISSION_REQUEST = 1005;

    private WebView webView;
    private TextToSpeech textToSpeech;

    private boolean ttsReady = false;
    private String pendingText = "";

    private ValueCallback<Uri[]> fileCallback;
    private Uri cameraUri;

    private boolean waitingForCameraPermission = false;
    private PermissionRequest pendingWebPermission;
    private String[] pendingWebResources;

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

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermission(request));
            }

            @Override
            public void onPermissionRequestCanceled(
                    PermissionRequest request
            ) {
                if (pendingWebPermission == request) {
                    pendingWebPermission = null;
                    pendingWebResources = null;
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

        requestNotificationPermission();
    }

    // CAMERA

    private void openCamera() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {

            waitingForCameraPermission = true;

            requestPermissions(
                    new String[]{Manifest.permission.CAMERA},
                    CAMERA_PERMISSION_REQUEST
            );

            return;
        }

        launchCamera();
    }

    private void launchCamera() {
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

            if (Build.VERSION.SDK_INT >= 29) {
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

            Intent intent = new Intent(
                    MediaStore.ACTION_IMAGE_CAPTURE
            );

            intent.putExtra(
                    MediaStore.EXTRA_OUTPUT,
                    cameraUri
            );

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

    // WEBVIEW CAMERA / MICROPHONE PERMISSIONS

    private void handleWebPermission(PermissionRequest request) {
        if (isFinishing() || isDestroyed()) {
            request.deny();
            return;
        }

        List<String> androidPermissions = new ArrayList<>();
        List<String> allowedResources = new ArrayList<>();

        for (String resource : request.getResources()) {

            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                allowedResources.add(resource);

                if (Build.VERSION.SDK_INT >= 23
                        && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {

                    androidPermissions.add(
                            Manifest.permission.RECORD_AUDIO
                    );
                }

            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                allowedResources.add(resource);

                if (Build.VERSION.SDK_INT >= 23
                        && checkSelfPermission(Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {

                    androidPermissions.add(
                            Manifest.permission.CAMERA
                    );
                }
            }
        }

        if (allowedResources.isEmpty()) {
            request.deny();
            return;
        }

        String[] resources = allowedResources.toArray(
                new String[0]
        );

        if (androidPermissions.isEmpty()) {
            request.grant(resources);
            return;
        }

        if (pendingWebPermission != null) {
            pendingWebPermission.deny();
        }

        pendingWebPermission = request;
        pendingWebResources = resources;

        requestPermissions(
                androidPermissions.toArray(new String[0]),
                WEB_PERMISSION_REQUEST
        );
    }

    private void requestMicrophonePermission() {
        if (Build.VERSION.SDK_INT < 23) {
            return;
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {

            Toast.makeText(
                    this,
                    "Micro đã được cho phép.",
                    Toast.LENGTH_SHORT
            ).show();

        } else {
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    WEB_PERMISSION_REQUEST
            );
        }
    }

    // NOTIFICATIONS

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {

                requestPermissions(
                        new String[]{
                                Manifest.permission.POST_NOTIFICATIONS
                        },
                        NOTIFICATION_PERMISSION_REQUEST
                );
            }
        }
    }

    // CAMERA IMAGE TO WEB

    private void sendCameraImageToWeb() {
        if (cameraUri == null || webView == null) {
            return;
        }

        final Uri resultUri = cameraUri;
        cameraUri = null;

        new Thread(() -> {
            try {
                InputStream input = getContentResolver()
                        .openInputStream(resultUri);

                if (input == null) {
                    throw new Exception("Không đọc được ảnh.");
                }

                ByteArrayOutputStream output =
                        new ByteArrayOutputStream();

                byte[] buffer = new byte[8192];
                int count;

                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }

                input.close();

                String base64 = android.util.Base64.encodeToString(
                        output.toByteArray(),
                        android.util.Base64.NO_WRAP
                );

                String dataUrl =
                        "data:image/jpeg;base64," + base64;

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

    // TEXT TO SPEECH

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

    // JAVASCRIPT BRIDGE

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
            mainHandler.post(() ->
                    Cart3rActivity.this.openCamera()
            );
        }

        @JavascriptInterface
        public void requestMicrophonePermission() {
            mainHandler.post(() ->
                    Cart3rActivity.this.requestMicrophonePermission()
            );
        }
    }

    // PERMISSION RESULT

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == CAMERA_PERMISSION_REQUEST) {
            boolean granted =
                    grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;

            if (granted && waitingForCameraPermission) {
                waitingForCameraPermission = false;
                launchCamera();
            } else {
                waitingForCameraPermission = false;

                Toast.makeText(
                        this,
                        "Bạn chưa cấp quyền Camera.",
                        Toast.LENGTH_LONG
                ).show();
            }

            return;
        }

        if (requestCode == WEB_PERMISSION_REQUEST) {
            if (pendingWebPermission != null) {
                boolean allGranted = grantResults.length > 0;

                for (int result : grantResults) {
                    if (result != PackageManager.PERMISSION_GRANTED) {
                        allGranted = false;
                        break;
                    }
                }

                if (allGranted && pendingWebResources != null) {
                    pendingWebPermission.grant(
                            pendingWebResources
                    );
                } else {
                    pendingWebPermission.deny();
                    Toast.makeText(
                            this,
                            "Bạn chưa cấp quyền Micro hoặc Camera.",
                            Toast.LENGTH_LONG
                    ).show();
                }

                pendingWebPermission = null;
                pendingWebResources = null;
            }
        }
    }

    // ACTIVITY RESULT

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {
        super.onActivityResult(
                requestCode,
                resultCode,
                data
        );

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

        if (pendingWebPermission != null) {
            pendingWebPermission.deny();
            pendingWebPermission = null;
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
