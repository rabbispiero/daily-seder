package app.dailyseder;

import android.annotation.SuppressLint;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.Collections;

/** Saves ticks from a reminder's Done button while the app is closed: opens the seder unseen,
 *  ticks the items the same way the app does (so streaks and sync stay right), waits for it to save, then closes. */
public class TickService extends Service {
    private static final long GIVE_UP = 50_000L;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web;

    @Override public IBinder onBind(Intent i) { return null; }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (web != null) return START_NOT_STICKY;          // already saving; it picks up every waiting tick
        if (MainActivity.live != null || !Reminders.hasDone(this)) { stopSelf(); return START_NOT_STICKY; }
        try {
            web = new WebView(getApplicationContext());
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            s.setSupportMultipleWindows(false);
            s.setJavaScriptCanOpenWindowsAutomatically(false);
            s.setUserAgentString(s.getUserAgentString() + " DailySederApp/" + MainActivity.versionName(this));
            CookieManager.getInstance().setAcceptCookie(true);
            String js = MainActivity.readAsset(this, "inject.js");
            web.addJavascriptInterface(new MainActivity.Bridge(this, null, web, this::finish), "SederApp");
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
                WebViewCompat.addDocumentStartJavaScript(web, js, Collections.singleton("https://" + MainActivity.HOST));
            final boolean early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
            web.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                    // Stay on Daily Seder only; never start a sign-in or open anything else from here.
                    return !("https".equals(r.getUrl().getScheme()) && MainActivity.HOST.equals(r.getUrl().getHost()));
                }
                @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) {
                    if (!early && url != null && url.startsWith("https://" + MainActivity.HOST)) v.evaluateJavascript(js, null);
                }
            });
            web.loadUrl(MainActivity.HOME);
            ui.postDelayed(this::finish, GIVE_UP);
        } catch (Throwable t) {
            finish();
        }
        return START_NOT_STICKY;
    }

    /** Saved (or gave up): wait a moment so the page can set the next reminders, then close. */
    void finish() {
        ui.post(() -> {
            ui.removeCallbacksAndMessages(null);
            ui.postDelayed(() -> {
                CookieManager.getInstance().flush();
                if (web != null) { try { web.stopLoading(); web.destroy(); } catch (Throwable ignored) { } web = null; }
                stopSelf();
            }, 4000);
        });
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (web != null) { try { web.destroy(); } catch (Throwable ignored) { } web = null; }
        super.onDestroy();
    }
}
