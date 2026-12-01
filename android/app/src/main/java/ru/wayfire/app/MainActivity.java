package ru.wayfire.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

import java.io.OutputStream;

/**
 * Оболочка Wayfire для Android: тот же launcher.html, что и на ПК, в WebView.
 * Сюда подключены только файл переноса данных (.wfpack) и выбор файла.
 * Запуск самой игры (Java-среда и графика Minecraft на Android) ещё НЕ сделан.
 */
public class MainActivity extends Activity {
    private static final int REQ_SAVE = 1, REQ_OPEN = 2;
    private WebView web;
    private ValueCallback<Uri[]> chooser;
    private byte[] pendingSave;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // localStorage: настройки, сборки, друзья
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "WfAndroid");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(i, REQ_OPEN); } catch (Exception e) { chooser = null; return false; }
                return true;
            }
        });
        web.loadUrl("file:///android_asset/launcher.html");
    }

    /** Вызывается из launcher.html: window.WfAndroid.saveFile(имя, base64). */
    public class Bridge {
        @JavascriptInterface
        public void saveFile(String name, String base64) {
            try { pendingSave = Base64.decode(base64, Base64.DEFAULT); } catch (Exception e) { return; }
            final String n = name == null ? "wayfire.wfpack" : name.replaceAll("[^A-Za-z0-9._-]", "_");
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, n);
                startActivityForResult(i, REQ_SAVE);
            });
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_OPEN && chooser != null) {
            chooser.onReceiveValue(res == RESULT_OK && data != null && data.getData() != null ? new Uri[]{data.getData()} : null);
            chooser = null;
        } else if (req == REQ_SAVE) {
            byte[] bytes = pendingSave; pendingSave = null;
            if (res != RESULT_OK || data == null || data.getData() == null || bytes == null) return;
            try (OutputStream o = getContentResolver().openOutputStream(data.getData())) {
                o.write(bytes);
                Toast.makeText(this, "Файл сохранён", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Не удалось сохранить файл", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    public void onBackPressed() { moveTaskToBack(true); }
}
