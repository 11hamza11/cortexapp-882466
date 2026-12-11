package com.cortex.cortexapp8824;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
    private WebView webView;
    private ValueCallback<Uri[]> fileUploadCallback;
    private static final int FILE_CHOOSER_REQ = 1001;
    private static final String PREF_NAME = "cx_vault_store";
    private static final String PREF_KEY = "cx_license_token";
    private static final String TG_HANDLE = "CortX_Team";
    private static final boolean HAS_TRIAL = true;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScreenGuard.apply(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            java.util.ArrayList<String> reqs = new java.util.ArrayList<>();
            
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) reqs.add("android.permission.POST_NOTIFICATIONS");
            if (!reqs.isEmpty()) requestPermissions(reqs.toArray(new String[0]), 2002);
        }
        NotifyHelper.schedulePeriodic(this, "تذكير يومي 💡", "لا تنسَ متابعة دراستك ومراجعة تطبيقك اليوم!", 12L);

        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        );

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#0b1120"));
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && (url.startsWith("https://t.me/") || url.startsWith("tg://") || url.startsWith("http://") || url.startsWith("https://"))) {
                    if (!url.startsWith("https://app.local/")) {
                        openExternalInBrowser(url);
                        return true;
                    }
                }
                return false;
            }
        });
        webView.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) openExternalInBrowser(url);
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final android.webkit.PermissionRequest request) {
                runOnUiThread(() -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        request.grant(request.getResources());
                    }
                });
            }
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView.HitTestResult hit = view.getHitTestResult();
                String url = hit != null ? hit.getExtra() : null;
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    openExternalInBrowser(url);
                }
                return false;
            }
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (fileUploadCallback != null) fileUploadCallback.onReceiveValue(null);
                fileUploadCallback = filePathCallback;
                try {
                    startActivityForResult(fileChooserParams.createIntent(), FILE_CHOOSER_REQ);
                } catch (Exception e) {
                    Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                    fallback.addCategory(Intent.CATEGORY_OPENABLE);
                    fallback.setType("*/*");
                    startActivityForResult(Intent.createChooser(fallback, "اختر ملفاً"), FILE_CHOOSER_REQ);
                }
                return true;
            }
        });
        IntegrityGuard.harden(this);
        webView.addJavascriptInterface(new VaultBridge(), "VaultBridge");
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        // 1. Check saved verified license -> decrypt app.enc directly in RAM (Trial NEVER shown again!)
        SharedPreferences prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
        String savedToken = prefs.getString(PREF_KEY, null);
        if (savedToken != null) {
            try {
                String decryptedHtml = CryptoVault.verifyAndDecryptHtml(this, savedToken);
                webView.loadDataWithBaseURL("https://app.local/", decryptedHtml, "text/html", "UTF-8", null);
                return;
            } catch (Exception ex) {
                // If expired or tampered, show clear notice on lock screen
                if (ex.getMessage() != null && !ex.getMessage().isEmpty()) {
                    Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show();
                }
                loadEncryptedLockScreen();
                return;
            }
        }

        // 2. Unpaid user: show encrypted Trial (tr.dat) if enabled, else encrypted Lock Screen (lk.dat)
        if (HAS_TRIAL) {
            try {
                String trHtml = IntegrityGuard.decryptBundledAsset(this, "tr.dat");
                webView.loadDataWithBaseURL("https://app.local/", trHtml, "text/html", "UTF-8", null);
            } catch (Exception e) {
                loadEncryptedLockScreen();
            }
        } else {
            loadEncryptedLockScreen();
        }
    }

    private void openExternalInBrowser(String url) {
        runOnUiThread(() -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "تعذر فتح الرابط في المتصفح", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private class AndroidBridge {
        @JavascriptInterface
        public String saveBase64File(String filename, String mimeType, String base64Data) {
            try {
                byte[] bytes = Base64.decode(base64Data, Base64.DEFAULT);
                String safeName = (filename == null || filename.trim().isEmpty())
                    ? "download.bin"
                    : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
                String mime = (mimeType == null || mimeType.isEmpty()) ? "application/octet-stream" : mimeType;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    ContentResolver resolver = getContentResolver();
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        try (OutputStream os = resolver.openOutputStream(uri)) {
                            if (os != null) os.write(bytes);
                        }
                    }
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null) dir = getFilesDir();
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, safeName);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        fos.write(bytes);
                    }
                }
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "تم حفظ الملف في التنزيلات: " + safeName, Toast.LENGTH_LONG).show());
                return "OK";
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "تعذر الحفظ: " + e.getMessage(), Toast.LENGTH_LONG).show());
                return "ERR";
            }
        }

        @JavascriptInterface
        public void openInChrome(String url) {
            if (url != null && !url.isEmpty()) openExternalInBrowser(url);
        }

        @JavascriptInterface
        public void notify(String title, String body) {
            NotifyHelper.show(MainActivity.this, title, body);
        }

        @JavascriptInterface
        public void scheduleNotification(String title, String body, int delayMinutes) {
            NotifyHelper.scheduleOnce(MainActivity.this, title, body, delayMinutes);
        }

        @JavascriptInterface
        public void schedulePeriodicNotification(String title, String body, int intervalHours) {
            NotifyHelper.schedulePeriodic(MainActivity.this, title, body, intervalHours);
        }

        @JavascriptInterface
        public long getRemainingDays() {
            return getSharedPreferences("cx_clock_guard", MODE_PRIVATE).getLong("rem_days", -1L);
        }
    }

    private void loadEncryptedLockScreen() {
        try {
            String lkHtml = IntegrityGuard.decryptBundledAsset(this, "lk.dat");
            webView.loadDataWithBaseURL("https://app.local/", lkHtml, "text/html", "UTF-8", null);
        } catch (Exception e) {
            webView.loadData("<h3>Lock screen error</h3>", "text/html", "UTF-8");
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.clearCache(true);
            webView.clearHistory();
        }
        super.onDestroy();
    }

    private class VaultBridge {
        @JavascriptInterface
        public String getDeviceCode() {
            return CryptoVault.getDeviceCode(MainActivity.this);
        }

        @JavascriptInterface
        public void copyDeviceCode() {
            String code = CryptoVault.getDeviceCode(MainActivity.this);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("DeviceCode", code));
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "تم نسخ كود الجهاز: " + code, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public String pasteClipboard() {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                return cs != null ? cs.toString() : "";
            }
            return "";
        }

        @JavascriptInterface
        public void openTelegram() {
            String code = CryptoVault.getDeviceCode(MainActivity.this);
            String msg = Uri.encode("مرحباً، أرغب بتفعيل تطبيق " + getString(R.string.app_name) + "\nكود جهازي: " + code);
            openExternalInBrowser("https://t.me/" + TG_HANDLE + "?text=" + msg);
        }

        @JavascriptInterface
        public void openActivation() {
            runOnUiThread(() -> loadEncryptedLockScreen());
        }

        @JavascriptInterface
        public void openTrial() {
            if (HAS_TRIAL) {
                runOnUiThread(() -> {
                    try {
                        String trHtml = IntegrityGuard.decryptBundledAsset(MainActivity.this, "tr.dat");
                        webView.loadDataWithBaseURL("https://app.local/", trHtml, "text/html", "UTF-8", null);
                    } catch (Exception ignored) {}
                });
            }
        }

        @JavascriptInterface
        public String activate(String code) {
            SharedPreferences p = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
            long lockUntil = p.getLong("cx_lock_until", 0L);
            long now = System.currentTimeMillis();
            if (now < lockUntil) {
                long secs = Math.max(1L, (lockUntil - now) / 1000L);
                return "محاولات خاطئة كثيرة — انتظر " + secs + " ثانية.";
            }
            try {
                String decryptedHtml = CryptoVault.verifyAndDecryptHtml(MainActivity.this, code);
                p.edit().putString(PREF_KEY, code.trim()).putInt("cx_fails", 0).putLong("cx_lock_until", 0L).apply();
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "تم التفعيل بنجاح! مرحباً بالنسخة الكاملة 🎉", Toast.LENGTH_SHORT).show();
                    webView.loadDataWithBaseURL("https://app.local/", decryptedHtml, "text/html", "UTF-8", null);
                });
                return "OK";
            } catch (Exception e) {
                int fails = p.getInt("cx_fails", 0) + 1;
                SharedPreferences.Editor ed = p.edit().putInt("cx_fails", fails);
                if (fails >= 5) {
                    ed.putLong("cx_lock_until", now + 30000L).putInt("cx_fails", 0);
                }
                ed.apply();
                return e.getMessage() != null ? e.getMessage() : "رمز التفعيل غير صالح.";
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ) {
            if (fileUploadCallback != null) {
                Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                if (results == null && resultCode == RESULT_OK && data != null && data.getData() != null) {
                    results = new Uri[]{ data.getData() };
                }
                fileUploadCallback.onReceiveValue(results);
                fileUploadCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
