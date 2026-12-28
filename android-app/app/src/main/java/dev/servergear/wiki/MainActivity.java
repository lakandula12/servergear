package dev.servergear.wiki;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;

/**
 * The Server gear wiki, full screen. A copy ships inside the app (assets/wiki) so it always works offline;
 * on launch the app fetches the latest wiki from GitHub Pages (see {@link WikiUpdater}) and shows that from then on.
 * If a newer app build is out, a banner links to it.
 */
public class MainActivity extends Activity {

    private static final String BUNDLED = "file:///android_asset/wiki/index.html";
    private WebView web;
    private LinearLayout root;
    private View banner;
    private LinearLayout status;     // the wiki update's progress, across the top while it runs
    private TextView statusText;
    private ProgressBar statusBar;
    private WikiUpdater running;
    private long lastCheck;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#1b1822"));
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#1b1822"));
        root.addView(web, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);
        s.setAllowFileAccess(true);   // the downloaded wiki lives in the app's own files

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("file".equals(u.getScheme())) return false;   // pages inside the wiki stay here
                try {   // downloads, GitHub and Modrinth open in the browser
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException ignored) { }
                return true;
            }
        });

        if (saved != null) web.restoreState(saved);
        else web.loadUrl(home());
    }

    /** checks for a newer wiki every time the app comes to the front (at most every 2 minutes), not only on a cold start */
    @Override
    protected void onResume() {
        super.onResume();
        long now = System.currentTimeMillis();
        if ((running != null && running.isAlive()) || now - lastCheck < 120_000) return;
        lastCheck = now;
        running = new WikiUpdater(this, versionCode(), new WikiUpdater.Listener() {
            @Override public void downloading(int total) {
                runOnUiThread(() -> { if (!isFinishing()) showStatus("Updating the wiki…", 0, total, "#2b6f73"); });
            }
            @Override public void progress(int done, int total) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    showStatus("Updating the wiki… " + (done * 100 / Math.max(1, total)) + "%  ·  " + done + " of " + total + " files", done, total, "#2b6f73");
                });
            }
            @Override public void wikiUpdated() {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    web.loadUrl(samePage(web.getUrl()));
                    showStatus("Wiki updated ✓", 1, 1, "#2f7a45");
                    hideStatusLater(2500);
                });
            }
            @Override public void failed() {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    showStatus("Wiki update paused: no connection. It carries on next time you open the app.", -1, 0, "#7a5a2f");
                    hideStatusLater(6000);
                });
            }
            @Override public void newApp(String url) {
                runOnUiThread(() -> { if (!isFinishing() && banner == null) showBanner(url); });
            }
        });
        running.start();
    }

    /** the downloaded wiki if there is one, else the copy inside the app */
    /** the page being read (and its #place) in the wiki now shown: the wiki has several pages since build 37 */
    private String samePage(String url) {
        String page = "index.html", hash = "";
        if (url != null) {
            int h = url.indexOf('#');
            if (h >= 0) { hash = url.substring(h); url = url.substring(0, h); }
            String last = url.substring(url.lastIndexOf('/') + 1);
            if (last.endsWith(".html")) page = last;
        }
        File f = WikiUpdater.current(this);
        if (f != null) {
            File p = new File(f.getParentFile(), page);
            return p.isFile() ? Uri.fromFile(p) + hash : Uri.fromFile(f).toString();
        }
        return "file:///android_asset/wiki/" + page + hash;
    }

    private String home() {
        File f = WikiUpdater.current(this);
        return f != null ? Uri.fromFile(f).toString() : BUNDLED;
    }

    private long versionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    /** the update bar: a line of text and a progress bar (done of total; -1 hides the bar) */
    private void showStatus(String text, int done, int total, String colour) {
        if (status == null) {
            status = new LinearLayout(this);
            status.setOrientation(LinearLayout.VERTICAL);
            status.setPadding(dp(16), dp(8), dp(16), dp(8));
            statusText = new TextView(this);
            statusText.setTextColor(Color.WHITE);
            statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            status.addView(statusText);
            statusBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            statusBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            statusBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#55ffffff")));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
            bl.topMargin = dp(6);
            status.addView(statusBar, bl);
            root.addView(status, banner != null ? 1 : 0);
        }
        status.removeCallbacks(hide);
        status.setVisibility(View.VISIBLE);
        status.setBackgroundColor(Color.parseColor(colour));
        statusText.setText(text);
        status.setContentDescription(text);
        if (done < 0) statusBar.setVisibility(View.GONE);
        else { statusBar.setVisibility(View.VISIBLE); statusBar.setMax(Math.max(1, total)); statusBar.setProgress(done); }
    }

    private final Runnable hide = () -> { if (status != null) status.setVisibility(View.GONE); };

    private void hideStatusLater(long ms) { if (status != null) { status.removeCallbacks(hide); status.postDelayed(hide, ms); } }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private void showBanner(String url) {
        FrameLayout bar = new FrameLayout(this);
        banner = bar;
        bar.setBackgroundColor(Color.parseColor("#2b6f73"));
        TextView msg = new TextView(this);
        msg.setText("A new version of the app is out. Tap Update to install it.");
        msg.setTextColor(Color.WHITE);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        msg.setPadding(dp(16), dp(12), dp(140), dp(12));
        View.OnClickListener update = v -> AppUpdater.start(this, versionCode(), url);
        msg.setOnClickListener(update);
        TextView btn = new TextView(this);
        btn.setText("Update");
        btn.setTextColor(Color.parseColor("#2b6f73"));
        btn.setBackgroundColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        btn.setPadding(dp(14), dp(6), dp(14), dp(6));
        btn.setOnClickListener(update);
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setPadding(dp(16), dp(10), dp(16), dp(10));
        close.setContentDescription("Dismiss");
        close.setOnClickListener(v -> bar.setVisibility(View.GONE));
        bar.addView(msg, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        bl.rightMargin = dp(48);
        bar.addView(btn, bl);
        bar.addView(close, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(bar, 0);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // the wiki's search panel closes first (search.js answers true when it was open)
        web.evaluateJavascript("(window.wikiSearchClose ? window.wikiSearchClose() : false)", r -> {
            if ("true".equals(r)) return;
            if (web.canGoBack()) web.goBack();
            else super.onBackPressed();
        });
    }
}
