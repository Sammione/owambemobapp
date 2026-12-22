package com.owambefit.app;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

/**
 * Opens the OwambeFit website full screen. Pages on the site stay in the app;
 * WhatsApp, phone, email and map links open in their own apps.
 */
public class MainActivity extends Activity {

    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final String SITE_HOST = Uri.parse(BuildConfig.SITE_URL).getHost();

    /** Pulling down on these would wipe a half-filled form or interrupt a payment check. */
    private static final String[] NO_REFRESH = {
            "/list", "/login", "/halls", "/vendors", "/hub/", "/bookings"
    };

    private WebView webView;
    private SwipeRefreshLayout refresh;
    private ProgressBar progress;
    private View splash;
    private View offline;
    private ValueCallback<Uri[]> fileCallback;

    private boolean pageAllowsRefresh = true;
    private boolean panelOpen = false;
    private boolean loadFailed = false;
    private boolean webViewGone = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        webView.setBackgroundColor(getColor(R.color.page));

        refresh = new SwipeRefreshLayout(this);
        refresh.setColorSchemeColors(getColor(R.color.brand_indigo));
        refresh.setProgressBackgroundColorSchemeColor(getColor(R.color.brand_gold));
        refresh.addView(webView, matchParent());
        refresh.setOnRefreshListener(() -> webView.reload());
        // Only pull-to-refresh when the page is scrolled to the top.
        refresh.setOnChildScrollUpCallback((parent, child) -> webView.getScrollY() > 0);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(getColor(R.color.brand_gold)));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        progress.setVisibility(View.GONE);

        offline = buildOfflineScreen();
        splash = buildSplash();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.page));
        root.addView(refresh, matchParent());
        root.addView(offline, matchParent());
        root.addView(progress, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP));
        root.addView(splash, matchParent());
        setContentView(root);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // Use the site's own phone layout. Overview mode is off because it shrinks the whole
        // page whenever a single element is wider than the screen.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " OwambeFitApp/" + BuildConfig.VERSION_NAME);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new SiteBridge(), "OwambeApp");
        webView.setWebViewClient(new SiteClient());
        webView.setWebChromeClient(new SiteChrome());
        webView.setDownloadListener((url, agent, disposition, type, length) -> openOutside(Uri.parse(url)));

        // restoreState gives null when there was nothing to restore.
        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(startUrl(getIntent()));
        }
    }

    /** What the website can ask of the app. Any page can call this, so keep it harmless. */
    private class SiteBridge {
        /** The site turns refresh off while its basket or support panel is open. */
        @JavascriptInterface
        public void setRefreshEnabled(boolean enabled) {
            runOnUiThread(() -> {
                panelOpen = !enabled;
                updateRefresh();
            });
        }
    }

    private class SiteClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame() && isWeb(request.getUrl())) return false;
            return handleUrl(view, request);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            loadFailed = false;
            panelOpen = false;
        }

        /** Also runs when the site changes page without a full load. */
        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            pageAllowsRefresh = allowsRefresh(Uri.parse(url));
            updateRefresh();
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            if (!loadFailed) showPage();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            refresh.setRefreshing(false);
            if (!loadFailed) showPage();
            CookieManager.getInstance().flush();
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (!request.isForMainFrame()) return;
            loadFailed = true;
            refresh.setRefreshing(false);
            offline.setVisibility(View.VISIBLE);
            splash.setVisibility(View.GONE);
            useSiteBars();
        }

        /** Phones short of memory can stop the page. Start it again instead of crashing. */
        @TargetApi(Build.VERSION_CODES.O)
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            webViewGone = true;
            refresh.removeView(view);
            view.destroy();
            recreate();
            return true;
        }
    }

    private class SiteChrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int percent) {
            progress.setProgress(percent);
            progress.setVisibility(percent < 100 ? View.VISIBLE : View.GONE);
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            try {
                startActivityForResult(params.createIntent(), FILE_CHOOSER_REQUEST);
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                toast(R.string.no_photo_app);
                return false;
            }
            return true;
        }
    }

    // ---------- Links ----------

    private static boolean isWeb(Uri uri) {
        return "https".equals(uri.getScheme()) || "http".equals(uri.getScheme());
    }

    private static boolean isSite(Uri uri) {
        return uri != null && "https".equals(uri.getScheme()) && SITE_HOST.equals(uri.getHost());
    }

    /** Other apps can send a link here, so open only our own site's pages. */
    private static String startUrl(Intent intent) {
        Uri link = intent == null ? null : intent.getData();
        return isSite(link) ? link.toString() : BuildConfig.SITE_URL;
    }

    /** Returns true when the link was handed to another app. */
    private boolean handleUrl(WebView view, WebResourceRequest request) {
        Uri uri = request.getUrl();
        if (isWeb(uri) && !opensOutside(view, request)) return false;
        openOutside(uri);
        return true;
    }

    private static boolean opensOutside(WebView view, WebResourceRequest request) {
        Uri uri = request.getUrl();
        String host = uri.getHost() == null ? "" : uri.getHost();
        String path = uri.getPath() == null ? "" : uri.getPath();

        if (host.equals("wa.me") || host.endsWith("whatsapp.com") || host.equals("maps.google.com")
                || (host.startsWith("www.google.") && path.startsWith("/maps"))) {
            return true;
        }

        // A link someone taps on our site to another website opens in their browser. Paystack
        // stays here so the payment can return to the app, and so do the bank pages after it,
        // because those aren't opened from our site.
        boolean fromSite = view.getUrl() != null && isSite(Uri.parse(view.getUrl()));
        boolean payment = host.equals("paystack.com") || host.endsWith(".paystack.com")
                || host.equals("paystack.co") || host.endsWith(".paystack.co");
        return fromSite && request.hasGesture() && !request.isRedirect() && !isSite(uri) && !payment;
    }

    private void openOutside(Uri uri) {
        try {
            Intent intent;
            if ("intent".equals(uri.getScheme())) {
                // The page wrote this one, so limit it to screens meant to be opened from the web.
                intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
                intent.setComponent(null);
                intent.setSelector(null);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, uri);
            }
            startActivity(intent);
        } catch (Exception e) {
            toast(R.string.no_link_app);
        }
    }

    // ---------- Pull to refresh ----------

    private static boolean allowsRefresh(Uri uri) {
        if (!isSite(uri)) return false; // never reload a payment page by accident
        String path = uri.getPath() == null ? "/" : uri.getPath();
        for (String prefix : NO_REFRESH) {
            if (path.startsWith(prefix)) return false;
        }
        return true;
    }

    private void updateRefresh() {
        refresh.setEnabled(pageAllowsRefresh && !panelOpen);
    }

    // ---------- Screens the app draws itself ----------

    private void showPage() {
        offline.setVisibility(View.GONE);
        if (splash.getVisibility() == View.VISIBLE) {
            splash.setVisibility(View.GONE);
            useSiteBars();
        }
    }

    /** After the indigo opening screen, colour the phone's top and bottom bars like the site. */
    private void useSiteBars() {
        boolean light = getResources().getBoolean(R.bool.light_bars);
        getWindow().setStatusBarColor(getColor(R.color.page));
        int flags = light ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0;
        // Before Android 8 the bottom bar's icons are always white, so leave it indigo there.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getWindow().setNavigationBarColor(getColor(R.color.page));
            if (light) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private View buildSplash() {
        ImageView crest = new ImageView(this);
        crest.setImageResource(R.mipmap.ic_launcher_foreground);
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(getColor(R.color.brand_gold)));

        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(getColor(R.color.brand_indigo));
        screen.setClickable(true);
        screen.addView(crest, new FrameLayout.LayoutParams(dp(220), dp(220), Gravity.CENTER));
        FrameLayout.LayoutParams below = new FrameLayout.LayoutParams(
                dp(28), dp(28), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        below.bottomMargin = dp(72);
        screen.addView(spinner, below);
        return screen;
    }

    private View buildOfflineScreen() {
        TextView title = new TextView(this);
        title.setText(R.string.offline_title);
        title.setTextColor(getColor(R.color.page_ink));
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);

        TextView body = new TextView(this);
        body.setText(R.string.offline_body);
        body.setTextColor(getColor(R.color.page_muted));
        body.setTextSize(15);
        body.setGravity(Gravity.CENTER);
        body.setPadding(0, dp(8), 0, dp(24));

        GradientDrawable gold = new GradientDrawable();
        gold.setColor(getColor(R.color.brand_gold));
        gold.setCornerRadius(dp(12));

        Button retry = new Button(this);
        retry.setText(R.string.try_again);
        retry.setAllCaps(false);
        retry.setTextSize(16);
        retry.setTextColor(getColor(R.color.brand_indigo));
        retry.setBackground(gold);
        retry.setPadding(dp(28), 0, dp(28), 0);
        retry.setOnClickListener(v -> {
            if (webView.getUrl() == null) {
                webView.loadUrl(BuildConfig.SITE_URL);
            } else {
                webView.reload();
            }
        });

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setGravity(Gravity.CENTER);
        screen.setPadding(dp(32), dp(32), dp(32), dp(32));
        screen.setBackgroundColor(getColor(R.color.page));
        screen.setClickable(true);
        screen.setVisibility(View.GONE);
        screen.addView(title);
        screen.addView(body);
        screen.addView(retry, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        return screen;
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(int text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    // ---------- Activity events ----------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (isSite(intent.getData())) webView.loadUrl(intent.getData().toString());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQUEST) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /** Back closes an open basket or support panel first, then goes back a page, then leaves. */
    @Override
    public void onBackPressed() {
        if (offline.getVisibility() == View.VISIBLE) {
            goBackOrLeave();
            return;
        }
        webView.evaluateJavascript("!!(window.owambeHandleBack && window.owambeHandleBack())",
                closed -> {
                    if (!"true".equals(closed)) goBackOrLeave();
                });
    }

    private void goBackOrLeave() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (!webViewGone) webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        if (!webViewGone) {
            refresh.removeView(webView);
            webView.destroy();
        }
        super.onDestroy();
    }
}
