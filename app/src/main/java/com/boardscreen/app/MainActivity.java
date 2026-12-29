package com.boardscreen.app;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.FileInputStream;
import java.util.LinkedHashSet;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * Avix Solution: a full-screen WebView that runs the whiteboard from the app's assets.
 * The page is served from https://appassets.androidplatform.net so storage works normally.
 */
public class MainActivity extends Activity {

    private static final String START_URL = "https://appassets.androidplatform.net/assets/index.html";
    private static final int FILE_REQUEST = 1001;
    private static final int STORAGE_REQUEST = 1002;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private long lastBack = 0;
    private PdfRenderer pdfR;
    private ParcelFileDescriptor pdfFd;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        setContentView(web);
        hideSystemBars();

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setTextZoom(100);

        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "image/*"});
                try {
                    startActivityForResult(Intent.createChooser(i, "اختار ملف"), FILE_REQUEST);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        if (state != null) {
            web.restoreState(state);
        } else {
            web.loadUrl(START_URL);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_REQUEST && fileCallback != null) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
            fileCallback.onReceiveValue(result);
            fileCallback = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastBack < 2000) {
            super.onBackPressed();
        } else {
            lastBack = now;
            Toast.makeText(this, "اضغط رجوع مرة كمان للخروج", Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 19) {
            web.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    private void askReadPermission() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Build.VERSION.SDK_INT >= 30) {
                        if (!Environment.isExternalStorageManager()) {
                            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        }
                    } else if (Build.VERSION.SDK_INT >= 23
                            && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, STORAGE_REQUEST);
                    }
                } catch (Throwable ignored) { }
            }
        });
    }

    private void closePdf() {
        try { if (pdfR != null) pdfR.close(); } catch (Throwable ignored) { }
        try { if (pdfFd != null) pdfFd.close(); } catch (Throwable ignored) { }
        pdfR = null;
        pdfFd = null;
    }

    /** Called from the page: saves files into Download/Avix Solution, opens PDFs, closes the app. */
    public class Bridge {
        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (Build.VERSION.SDK_INT >= 21) finishAndRemoveTask(); else finish();
                }
            });
        }

        /** USB sticks and SD cards: returns the folders the app can see, as a JSON list. */
        @JavascriptInterface
        public String storageRoots() {
            askReadPermission();
            LinkedHashSet<String> out = new LinkedHashSet<>();
            try {
                File[] dirs = getExternalFilesDirs(null);
                if (dirs != null) for (File d : dirs) {
                    if (d == null) continue;
                    String p = d.getAbsolutePath();
                    int k = p.indexOf("/Android/");
                    if (k > 0) p = p.substring(0, k);
                    out.add(p);
                }
            } catch (Throwable ignored) { }
            String[] bases = {"/storage", "/mnt/media_rw", "/mnt/usb_storage", "/mnt/usb", "/mnt"};
            for (String b : bases) {
                File[] l = new File(b).listFiles();
                if (l == null) continue;
                for (File d : l) {
                    String n = d.getName();
                    if (!d.isDirectory() || n.equals("self") || n.equals("emulated") || n.equals("sdcard") || n.equals("secure")
                            || n.equals("asec") || n.equals("obb") || n.equals("runtime") || n.equals("user") || n.equals("expand")
                            || n.equals("media_rw") || n.equals("appfuse") || n.equals("pass_through") || n.equals("installer")) continue;
                    if (d.canRead()) out.add(d.getAbsolutePath());
                }
            }
            try { out.add(Environment.getExternalStorageDirectory().getAbsolutePath()); } catch (Throwable ignored) { }
            JSONArray a = new JSONArray();
            for (String p : out) if (new File(p).canRead()) a.put(p);
            return a.toString();
        }

        @JavascriptInterface
        public String listDir(String path) {
            JSONArray a = new JSONArray();
            try {
                File[] l = new File(path).listFiles();
                if (l != null) for (File f : l) {
                    if (f.getName().startsWith(".")) continue;
                    JSONObject o = new JSONObject();
                    o.put("n", f.getName());
                    o.put("d", f.isDirectory());
                    o.put("s", f.length());
                    a.put(o);
                }
            } catch (Throwable ignored) { }
            return a.toString();
        }

        /** Reads a file (up to 80 MB) and returns it as base64. */
        @JavascriptInterface
        public String readFile(String path) {
            try {
                File f = new File(path);
                long n = f.length();
                if (n <= 0 || n > 80L * 1024 * 1024) return null;
                byte[] data = new byte[(int) n];
                FileInputStream in = new FileInputStream(f);
                int off = 0;
                while (off < data.length) {
                    int r = in.read(data, off, data.length - off);
                    if (r < 0) break;
                    off += r;
                }
                in.close();
                return Base64.encodeToString(data, Base64.NO_WRAP);
            } catch (Throwable e) {
                return null;
            }
        }

        /** Opens a PDF with Android's own reader. Returns the page count, -2 for a password, -1 on error. */
        @JavascriptInterface
        public int pdfOpen(String base64) {
            synchronized (MainActivity.this) {
                closePdf();
                try {
                    byte[] data = Base64.decode(base64, Base64.DEFAULT);
                    File f = new File(getCacheDir(), "current.pdf");
                    FileOutputStream out = new FileOutputStream(f);
                    out.write(data);
                    out.close();
                    pdfFd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                    pdfR = new PdfRenderer(pdfFd);
                    return pdfR.getPageCount();
                } catch (SecurityException e) {
                    closePdf();
                    return -2;
                } catch (Throwable e) {
                    closePdf();
                    return -1;
                }
            }
        }

        @JavascriptInterface
        public String pdfSize(int i) {
            synchronized (MainActivity.this) {
                if (pdfR == null || i < 0 || i >= pdfR.getPageCount()) return "0,0";
                PdfRenderer.Page p = pdfR.openPage(i);
                String r = p.getWidth() + "," + p.getHeight();
                p.close();
                return r;
            }
        }

        /** Draws one page as a JPEG, width in pixels, and returns it as base64. */
        @JavascriptInterface
        public String pdfPage(int i, int width) {
            synchronized (MainActivity.this) {
                if (pdfR == null || i < 0 || i >= pdfR.getPageCount()) return null;
                PdfRenderer.Page p = null;
                try {
                    p = pdfR.openPage(i);
                    int w = Math.max(1, Math.min(width, 4096));
                    int h = Math.max(1, Math.round(w * (float) p.getHeight() / Math.max(1, p.getWidth())));
                    if ((long) w * h > 12000000L) {
                        float k = (float) Math.sqrt(12000000.0 / ((long) w * h));
                        w = Math.max(1, (int) (w * k));
                        h = Math.max(1, (int) (h * k));
                    }
                    Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bm.eraseColor(Color.WHITE);
                    p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    bm.compress(Bitmap.CompressFormat.JPEG, 90, bo);
                    bm.recycle();
                    return Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
                } catch (Throwable e) {
                    return null;
                } finally {
                    if (p != null) try { p.close(); } catch (Throwable ignored) { }
                }
            }
        }

        @JavascriptInterface
        public void pdfClose() {
            synchronized (MainActivity.this) {
                closePdf();
            }
        }

        @JavascriptInterface
        public boolean saveFile(String base64, String name, String mime) {
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Avix Solution");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri == null) return false;
                    OutputStream out = getContentResolver().openOutputStream(uri);
                    if (out == null) return false;
                    out.write(data);
                    out.close();
                } else {
                    if (Build.VERSION.SDK_INT >= 23
                            && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_REQUEST);
                            }
                        });
                        return false;
                    }
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Avix Solution");
                    if (!dir.exists()) dir.mkdirs();
                    FileOutputStream out = new FileOutputStream(new File(dir, name));
                    out.write(data);
                    out.close();
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }
}
