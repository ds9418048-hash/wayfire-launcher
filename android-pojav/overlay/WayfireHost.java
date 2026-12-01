package net.kdt.pojavlaunch.wayfire;

import android.annotation.SuppressLint;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.appcompat.app.AppCompatActivity;

/** Накладывает интерфейс Wayfire (launcher.html) поверх экрана Pojav. Весь код Pojav остаётся как был. */
public final class WayfireHost {
    private WayfireHost() {}

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    public static void attach(AppCompatActivity activity) {
        WebView web = new WebView(activity);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // localStorage: настройки, сборки, друзья
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setBackgroundColor(0xFF0B1220);
        WayfireBridge bridge = new WayfireBridge(activity, web);
        web.addJavascriptInterface(bridge, "WfNative");
        web.setWebChromeClient(bridge.chromeClient());
        activity.addContentView(web, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.loadUrl("file:///android_asset/wayfire/launcher.html");
        bridge.watchProgress();
    }
}
