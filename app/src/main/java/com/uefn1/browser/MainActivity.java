package com.uefn1.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * First runnable UI milestone.
 * The platform WebView is a temporary page-rendering adapter; it is NOT the
 * planned independent rendering engine and does not constitute V8 integration.
 */
public final class MainActivity extends Activity {
    private WebView webView;
    private EditText address;
    private ProgressBar progress;
    private TextView engineButton;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(245, 247, 250));
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(10), dp(8), dp(10), dp(8));
        toolbar.setBackgroundColor(Color.rgb(245, 247, 250));

        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(16);
        address.setHint("URL または検索語句");
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        toolbar.addView(address, new LinearLayout.LayoutParams(0, dp(46), 1));

        TextView go = new TextView(this);
        go.setText("移動");
        go.setTextSize(15);
        go.setTextColor(Color.WHITE);
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(14), 0, dp(14), 0);
        go.setBackgroundColor(Color.rgb(35, 105, 220));
        toolbar.addView(go, new LinearLayout.LayoutParams(dp(58), dp(46)));
        go.setOnClickListener(v -> navigate());

        engineButton = new TextView(this);
        engineButton.setTextSize(12);
        engineButton.setTextColor(Color.rgb(35, 70, 120));
        engineButton.setGravity(Gravity.CENTER);
        engineButton.setText("JS: AUTO");
        toolbar.addView(engineButton, new LinearLayout.LayoutParams(dp(70), dp(46)));
        engineButton.setOnClickListener(v -> showEngineSelection());

        root.addView(toolbar);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        webView = new WebView(this);
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                address.setText(url);
                progress.setVisibility(View.VISIBLE);
            }
            @Override public void onPageFinished(WebView view, String url) {
                address.setText(url);
                progress.setProgress(100);
                progress.setVisibility(View.GONE);
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value);
                progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
            }
        });
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setDatabaseEnabled(true);
        webView.getSettings().setLoadsImagesAutomatically(true);
        webView.getSettings().setMediaPlaybackRequiresUserGesture(true);
        webView.setBackgroundColor(Color.WHITE);
        root.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        updateEngineButton();

        address.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO ||
                (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                navigate();
                return true;
            }
            return false;
        });

        if (state != null) webView.restoreState(state);
        else webView.loadUrl("https://www.google.com/");
    }

    private void showEngineSelection() {
        BrowserApplication app = (BrowserApplication) getApplication();
        com.uefn1.browser.engine.EngineSelectionPreferences preferences = app.getEngineSelectionPreferences();
        String[] labels = {"自動選択（AUTO）", "V8", "JavaScriptCore", "SpiderMonkey"};
        String[] ids = {null, "v8", "javascriptcore", "spidermonkey"};
        int selected = 0;
        if (preferences.getMode() == com.uefn1.browser.engine.EngineSelector.Mode.MANUAL) {
            for (int i = 1; i < ids.length; i++) if (ids[i].equals(preferences.getPinnedEngineId())) selected = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("JavaScriptエンジン")
                .setMessage("BrowserEnginePipeline経由の処理に適用します。WebView内のJavaScriptエンジンは切り替わりません。")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    if (which == 0) preferences.selectAuto();
                    else preferences.pin(ids[which], false);
                    updateEngineButton();
                    dialog.dismiss();
                })
                .setNegativeButton("閉じる", null)
                .show();
    }

    private void updateEngineButton() {
        if (engineButton == null) return;
        BrowserApplication app = (BrowserApplication) getApplication();
        com.uefn1.browser.engine.EngineSelectionPreferences preferences = app.getEngineSelectionPreferences();
        if (preferences.getMode() == com.uefn1.browser.engine.EngineSelector.Mode.AUTO) {
            engineButton.setText("JS: AUTO");
        } else {
            String id = preferences.getPinnedEngineId();
            String label = "v8".equals(id) ? "V8" : "javascriptcore".equals(id) ? "JSC" : "SM";
            engineButton.setText("JS: " + label);
        }
    }

    private void navigate() {
        String value = address.getText().toString().trim();
        if (value.isEmpty()) return;
        String target;
        if (value.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) target = value;
        else if (value.matches("^[^\\s]+\\.[^\\s]+$")) target = "https://" + value;
        else target = "https://www.google.com/search?q=" + android.net.Uri.encode(value);
        webView.loadUrl(target);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (webView != null) webView.saveState(out);
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
