package app.dailyseder;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.browser.customtabs.CustomTabColorSchemeParams;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** Daily Seder, shown inside the app itself (no Chrome needed after the one-time sign-in). */
public class MainActivity extends ComponentActivity {
    static final String HOST = "daily-seder.vercel.app";
    static final String SB_HOST = "gbyviogjnlbxbkhtqcry.supabase.co";
    static final String HOME = "https://" + HOST + "/";
    static final long SIGNIN_WINDOW = 30 * 60_000L;

    /** The open app screen, if any: a reminder's Done ticks the item there. */
    static volatile MainActivity live;

    private WebView web;
    private SharedPreferences prefs;
    private String injectJs = "";
    private boolean docStartScript;

    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private ValueCallback<Uri[]> fileCallback;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private int tries;          // fresh loads tried since the page last showed
    private String lastError;   // last page error, shown if Seder won't open
    private long loadedAt;
    private String userAgent;

    private final ActivityResultLauncher<String> notifyPerm =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    prefs.edit().putBoolean("notifyDenied", true).apply();
                    // Android stops asking after two no's: open the app's notification settings instead.
                    if (Build.VERSION.SDK_INT >= 33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
                        openNotifySettings();
                }
                answerNotify();
            });

    private final ActivityResultLauncher<String[]> locationPerm =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
                boolean ok = hasLocation();
                if (geoCallback != null) geoCallback.invoke(geoOrigin, ok, false);
                geoCallback = null;
            });

    private final ActivityResultLauncher<Intent> filePick =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                if (fileCallback != null)
                    fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.getResultCode(), r.getData()));
                fileCallback = null;
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("seder", MODE_PRIVATE);
        Reminders.channel(this);
        live = this;

        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int bg = ContextCompat.getColor(this, night ? R.color.bg_dark : R.color.bg);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        web = new WebView(this);
        web.setBackgroundColor(bg);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(!night);
        bars.setAppearanceLightNavigationBars(!night);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(Math.round(getResources().getConfiguration().fontScale * 100));
        CookieManager.getInstance().setAcceptCookie(true);
        // Mark the app's own requests, so a sync problem can be told apart from Chrome.
        s.setUserAgentString(s.getUserAgentString() + " DailySederApp/" + versionName(this));
        userAgent = s.getUserAgentString();
        // A new version starts clean: no saved web pages or answers from before, and the
        // server copy of the seder wins over this phone's copy (see SederApp.freshStart).
        int ver = versionCode();
        if (prefs.getInt("cleanVer", 0) != ver) {
            web.clearCache(true);
            PageCopy.clear(this);
            prefs.edit().putInt("cleanVer", ver).putBoolean("freshStart", true).apply();
        }

        injectJs = readAsset(this, "inject.js");
        web.addJavascriptInterface(new Bridge(this, this, web, null), "SederApp");
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, injectJs, Collections.singleton("https://" + HOST));
            docStartScript = true;
        }
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web.canGoBack()) web.goBack();
                else { setEnabled(false); getOnBackPressedDispatcher().onBackPressed(); setEnabled(true); }
            }
        });

        if (!handleSignIn(getIntent())) {
            if (saved != null && web.restoreState(saved) != null) return;
            web.loadUrl(HOME);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSignIn(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        // Set the next reminder again each time the app is opened, in case the phone dropped it.
        Reminders.arm(this);
        applyDone();
    }

    @Override
    protected void onDestroy() {
        if (live == this) live = null;
        super.onDestroy();
    }

    /** Tick off anything Done was tapped for on a reminder (the page waits until your seder has loaded). */
    void applyDone() {
        if (web != null && Reminders.hasDone(this)) web.evaluateJavascript("window.__sederApplyDone&&window.__sederApplyDone()", null);
    }

    @Override
    protected void onPause() {
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    /** The one-time sign-in in Chrome comes back as dailyseder://signin?d=... */
    private boolean handleSignIn(Intent intent) {
        Uri d = intent == null ? null : intent.getData();
        if (d == null || !"dailyseder".equals(d.getScheme()) || !"signin".equals(d.getHost())) return false;
        long started = prefs.getLong("signinAt", 0);
        String payload = d.getQueryParameter("d");
        intent.setData(null);
        // Only accept a sign-in the app itself asked for, a short while ago.
        if (payload == null || System.currentTimeMillis() - started > SIGNIN_WINDOW) {
            if (web.getUrl() == null) web.loadUrl(HOME);
            return true;
        }
        prefs.edit().putString("pending", payload).putLong("signinAt", 0)
                .putLong("handoffAt", System.currentTimeMillis()).apply();
        web.loadUrl(HOME);
        return true;
    }

    /** Google won't sign in inside an app's web view, so sign in once in Chrome and come back. */
    private void startSignIn() {
        long last = prefs.getLong("handoffAt", 0);
        openHandover(System.currentTimeMillis() - last < 5 * 60_000L); // just came back and still signed out: start over
    }

    void openHandover(boolean again) {
        prefs.edit().putLong("signinAt", System.currentTimeMillis()).apply();
        Uri url = Uri.parse(HOME + "app-signin.html" + (again ? "?fresh=1" : ""));
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int bg = ContextCompat.getColor(this, night ? R.color.bg_dark : R.color.bg);
        CustomTabsIntent tab = new CustomTabsIntent.Builder()
                .setDefaultColorSchemeParams(new CustomTabColorSchemeParams.Builder().setToolbarColor(bg).build())
                .setShowTitle(true)
                .build();
        if (installed("com.android.chrome")) tab.intent.setPackage("com.android.chrome");
        try {
            tab.launchUrl(this, url);
        } catch (ActivityNotFoundException e) {
            openOutside(url);
        }
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private void openOutside(Uri u) {
        try {
            Intent i;
            if ("intent".equals(u.getScheme())) {
                i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
            } else {
                i = new Intent(Intent.ACTION_VIEW, u);
            }
            startActivity(i);
        } catch (Exception ignored) { }
    }

    private boolean hasLocation() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    String notifyState() {
        if (Reminders.allowed(this)) return "granted";
        return prefs.getBoolean("notifyDenied", false) ? "denied" : "default";
    }

    void askNotify() {
        if (Build.VERSION.SDK_INT >= 33 && !Reminders.allowed(this)
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifyPerm.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else if (!Reminders.allowed(this)) {
            // Notifications, or just the Reminders kind, are switched off: open the right settings page.
            openNotifySettings();
            answerNotify();
        } else {
            answerNotify();
        }
    }

    private boolean askingNotify;

    /** Reminders are set but the phone won't show them: say so and offer to turn them on.
     *  Asks on the first open, then at most once a week after "Not now". */
    void maybeAskNotify(String json) {
        if (askingNotify || isFinishing()) return;
        if (Reminders.allowed(this)) { maybeAskExact(json); return; }
        try { if (new org.json.JSONArray(json).length() == 0) return; } catch (Exception e) { return; }
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("notifyAskAt", 0) < 7L * 24 * 60 * 60_000L) return;
        prefs.edit().putLong("notifyAskAt", now).apply();
        askingNotify = true;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Turn on reminder notifications?")
                .setMessage("Your reminders are set, but Daily Seder isn't allowed to show notifications on this phone, so they won't appear.")
                .setPositiveButton("Turn on", (d, w) -> askNotify())
                .setNegativeButton("Not now", null)
                .setOnDismissListener(d -> askingNotify = false)
                .show();
    }

    /** Reminders come on the minute only with "Alarms & reminders" allowed. Asks once; without it they come a few minutes late. */
    void maybeAskExact(String json) {
        if (Build.VERSION.SDK_INT < 31 || prefs.getBoolean("exactAsked", false)) return;
        android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null || am.canScheduleExactAlarms()) return;
        try { if (new org.json.JSONArray(json).length() == 0) return; } catch (Exception e) { return; }
        prefs.edit().putBoolean("exactAsked", true).apply();
        askingNotify = true;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Get reminders right on time?")
                .setMessage("Allow Daily Seder under Alarms & reminders. Without it, reminders can come a few minutes late.")
                .setPositiveButton("Allow", (d, w) -> {
                    Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()));
                    try { startActivity(i); } catch (Exception ignored) { }
                })
                .setNegativeButton("Not now", null)
                .setOnDismissListener(d -> askingNotify = false)
                .show();
    }

    private void openNotifySettings() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 26 && androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled() && Reminders.channelOff(this)) {
            i = new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, Reminders.CHANNEL);
        } else {
            i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        }
        i.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
        try { startActivity(i); } catch (Exception ignored) { }
    }

    private void answerNotify() {
        if (Reminders.allowed(this)) prefs.edit().remove("notifyDenied").apply();
        web.evaluateJavascript("window.__sederPerm&&window.__sederPerm('" + notifyState() + "')", null);
    }

    static String readAsset(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return "";
        }
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            String host = u.getHost() == null ? "" : u.getHost();
            if ("https".equals(u.getScheme()) && HOST.equals(host)) return false;
            if (!req.isForMainFrame()) return false;
            String path = u.getPath() == null ? "" : u.getPath();
            if ((host.endsWith(".supabase.co") && path.contains("/auth/v1/authorize")) || host.equals("accounts.google.com")) {
                startSignIn();
                return true;
            }
            openOutside(u);
            return true;
        }

        /** Open from the app's saved copy of the page, so the screen doesn't wait for the website. */
        @Override
        public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            android.webkit.WebResourceResponse r = PageCopy.open(getApplicationContext(), req.getUrl(), req.getMethod());
            return r != null ? r : super.shouldInterceptRequest(view, req);
        }

        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            // Older phones without the early-script feature: add it as soon as the page starts.
            if (url != null && url.startsWith("https://" + HOST)) view.evaluateJavascript(injectJs, null);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (url == null || !url.startsWith("https://" + HOST)) return;
            long at = loadedAt = System.currentTimeMillis();
            ui.postDelayed(() -> checkShown(at), 8000);
            // Then fetch a fresh copy of the page in the background, for the next time the app opens.
            ui.postDelayed(() -> { if (at == loadedAt && !isFinishing()) PageCopy.refresh(MainActivity.this, userAgent); }, 4000);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
            if (!req.isForMainFrame()) return;
            String what = String.valueOf(err.getDescription());
            if (what.contains("ERR_ABORTED")) return; // a newer load took its place
            lastError = "Couldn't reach Daily Seder (" + what + ")";
            // Never fall back to saved copies: they can be out of date and hide newer ticks.
            ui.post(() -> showRetry());
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // The page's engine stopped: start the screen over rather than close the app.
            recreate();
            return true;
        }
    }

    /** If Seder is still a blank page a few seconds after loading, load it fresh; if that fails too, say so. */
    private void checkShown(long at) {
        if (at != loadedAt || isFinishing()) return;
        String url = web.getUrl();
        if (url == null || !url.startsWith("https://" + HOST)) return;
        web.evaluateJavascript("(function(){var b=document.body;return b&&(b.innerText||'').trim().length>2?'ok':'blank'})()", r -> {
            if (at != loadedAt) return;
            if (r != null && r.contains("ok")) {
                tries = 0;
                if (web.getSettings().getCacheMode() != WebSettings.LOAD_DEFAULT) web.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
                return;
            }
            if (tries++ < 1) {
                PageCopy.drop(this);
                web.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
                web.loadUrl(HOME);
            } else {
                web.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
                showRetry();
            }
        });
    }

    static String versionName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    @SuppressWarnings("deprecation")
    private int versionCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; }
        catch (Exception e) { return 0; }
    }

    private void showRetry() {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        String bg = night ? "#111318" : "#F9F9FF", fg = night ? "#E2E2E9" : "#1A1B20";
        String why = lastError == null ? "" : lastError.replace("&", "&amp;").replace("<", "&lt;");
        String html = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<body style='margin:0;font-family:sans-serif;background:" + bg + ";color:" + fg
                + ";display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;text-align:center;padding:24px;box-sizing:border-box'>"
                + "<p style='font-size:20px;margin:0 0 20px'>Daily Seder didn't open.</p>"
                + "<a href='" + HOME + "' style='font-size:18px;padding:12px 28px;border-radius:24px;background:#3F5F90;color:#fff;text-decoration:none'>Try again</a>"
                + "<p style='font-size:12px;opacity:.6;margin-top:28px'>" + why + "</p></body>";
        tries = 0;
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null);
    }

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onConsoleMessage(ConsoleMessage m) {
            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                lastError = m.message() + " (" + String.valueOf(m.sourceId()).replaceAll(".*/", "") + ":" + m.lineNumber() + ")";
            return false;
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
            if (!origin.startsWith("https://" + HOST)) { callback.invoke(origin, false, false); return; }
            if (hasLocation()) { callback.invoke(origin, true, false); return; }
            geoCallback = callback;
            geoOrigin = origin;
            locationPerm.launch(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION});
        }

        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = cb;
            try { filePick.launch(params.createIntent()); }
            catch (Exception e) { fileCallback = null; return false; }
            return true;
        }
    }

    /** What the Daily Seder page can ask of the phone. */
    static class Bridge {
        private final MainActivity a;      // null in the hidden copy that saves a reminder's Done
        private final Context app;
        private final WebView web;
        private final Runnable onSaved;
        Bridge(Context c, MainActivity a, WebView web, Runnable onSaved) {
            this.a = a; this.app = c.getApplicationContext(); this.web = web; this.onSaved = onSaved;
        }

        /** True in the hidden copy: no sign-in, no questions, nothing shown. */
        @JavascriptInterface public boolean headless() { return a == null; }

        /** Items Done was tapped for on a reminder, waiting to be ticked: [{id, day, at}]. */
        @JavascriptInterface public String takeDone() { return Reminders.doneQueue(app).toString(); }

        /** These ticks ("id|day") are in the seder now. */
        @JavascriptInterface public void doneSaved(String keys) { Reminders.doneSaved(app, keys); }

        /** The hidden copy is finished (saved, or nothing it could do). */
        @JavascriptInterface public void doneFinished() { if (onSaved != null) onSaved.run(); }

        @JavascriptInterface public String takePending() {
            if (a == null) return "";
            SharedPreferences p = app.getSharedPreferences("seder", MODE_PRIVATE);
            String v = p.getString("pending", null);
            if (v != null) p.edit().remove("pending").apply();
            return v == null ? "" : v;
        }

        /** Signed in but missing the unlock key: get it from Chrome (at most once every 2 minutes). */
        @JavascriptInterface public void needKey() {
            if (a == null) return;
            SharedPreferences p = app.getSharedPreferences("seder", MODE_PRIVATE);
            long now = System.currentTimeMillis();
            if (now - p.getLong("keyAskAt", 0) < 2 * 60_000L) return;
            p.edit().putLong("keyAskAt", now).apply();
            a.runOnUiThread(() -> a.openHandover(false));
        }

        /** True once after the app is updated: the page then drops this phone's copy and uses the server's. */
        @JavascriptInterface public boolean freshStart() {
            if (a == null) return false;
            SharedPreferences p = app.getSharedPreferences("seder", MODE_PRIVATE);
            boolean v = p.getBoolean("freshStart", false);
            if (v) p.edit().putBoolean("freshStart", false).apply();
            return v;
        }

        @JavascriptInterface public String version() { return versionName(app); }

        @JavascriptInterface public String notifyPermission() {
            if (a != null) return a.notifyState();
            return Reminders.allowed(app) ? "granted" : "default";
        }

        @JavascriptInterface public void requestNotify() { if (a != null) a.runOnUiThread(a::askNotify); }

        @JavascriptInterface public void schedule(String json) {
            Reminders.save(app, json);
            if (a != null) a.runOnUiThread(() -> a.maybeAskNotify(json));
        }

        @JavascriptInterface public void notify(String title, String body) { Reminders.show(app, title, body, (title + body).hashCode()); }

        /** Reach the seder's server from the phone itself, for when the page's own requests can't get through.
         *  Only the Daily Seder website and its own server; the answer goes back to the page. */
        @JavascriptInterface public void http(final String id, final String method, final String url, final String headers, final String body) {
            new Thread(() -> {
                JSONObject out = new JSONObject();
                HttpURLConnection c = null;
                try {
                    URL u = new URL(url);
                    String h = u.getHost();
                    if (!"https".equals(u.getProtocol()) || !(HOST.equals(h) || SB_HOST.equals(h))) throw new Exception("not allowed");
                    c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setUseCaches(false);
                    c.setRequestMethod(method);
                    JSONObject hs = new JSONObject(headers == null || headers.isEmpty() ? "{}" : headers);
                    for (Iterator<String> it = hs.keys(); it.hasNext(); ) {
                        String k = it.next();
                        String lk = k.toLowerCase();
                        if (lk.equals("host") || lk.equals("content-length") || lk.equals("accept-encoding") || lk.equals("connection")) continue;
                        c.setRequestProperty(k, hs.getString(k));
                    }
                    if (body != null && !method.equals("GET") && !method.equals("HEAD")) {
                        byte[] b = body.getBytes(StandardCharsets.UTF_8);
                        c.setDoOutput(true);
                        c.setFixedLengthStreamingMode(b.length);
                        try (OutputStream os = c.getOutputStream()) { os.write(b); }
                    }
                    int st = c.getResponseCode();
                    JSONObject rh = new JSONObject();
                    for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
                        if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                        String lk = e.getKey().toLowerCase();
                        if (lk.equals("content-encoding") || lk.equals("content-length") || lk.equals("transfer-encoding") || lk.equals("set-cookie")) continue;
                        rh.put(lk, e.getValue().get(0));
                    }
                    InputStream in = st >= 400 ? c.getErrorStream() : c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close(); }
                    out.put("status", st);
                    out.put("headers", rh);
                    out.put("body", new String(bo.toByteArray(), StandardCharsets.UTF_8));
                } catch (Throwable t) {
                    try { out.put("error", t.getClass().getSimpleName() + ": " + t.getMessage()); } catch (Exception ignored) {}
                } finally {
                    if (c != null) c.disconnect();
                }
                final String js = "window.__sederHttpDone&&window.__sederHttpDone(" + JSONObject.quote(id) + "," + JSONObject.quote(out.toString()) + ")";
                web.post(() -> { try { web.evaluateJavascript(js, null); } catch (Throwable ignored) { } });
            }).start();
        }
    }
}
