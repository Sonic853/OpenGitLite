package com.Sonic853.OpenGit.activities;

import android.os.Bundle;
import android.util.Log;
import android.view.MenuItem;
import android.webkit.WebView;
import androidx.appcompat.widget.Toolbar;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.compat.StreamReads;
import com.google.android.material.color.MaterialColors;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class HelpActivity extends UpdatableActivity {
    private static final String HELP_ASSET = "help/index.html";
    private static final String HELP_URL = "file:///android_asset/" + HELP_ASSET;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_help);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setTitle(R.string.title_activity_help);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        WebView webView = (WebView) findViewById(R.id.webview_help);
        loadHelp(webView);
    }

    private void loadHelp(WebView webView) {
        int background = getColor(R.color.appearance_background);
        webView.setBackgroundColor(background);
        // Supply literal colors so older WebViews don't need CSS variables or dark-mode support.
        String colors = String.format(Locale.ROOT, """
                <style>
                    body { background-color: %s; color: %s; }
                    a { color: %s; }
                    img.fab { background-color: %s; }
                    img.actionbar, img.list:not(.white) { background-color: %s; }
                    span.git { color: %s; }
                    em { color: %s; }
                </style>
                """,
                cssColor(background),
                cssColor(getColor(R.color.appearance_text)),
                cssColor(MaterialColors.getColor(webView, androidx.appcompat.R.attr.colorAccent)),
                cssColor(MaterialColors.getColor(webView, R.attr.appearanceFabBackground)),
                cssColor(MaterialColors.getColor(webView, androidx.appcompat.R.attr.colorPrimary)),
                cssColor(getColor(R.color.appearance_help_code)),
                cssColor(getColor(R.color.appearance_secondary_text)));
        try (InputStream page = getAssets().open(HELP_ASSET)) {
            String html = new String(StreamReads.readAllBytes(page), StandardCharsets.UTF_8);
            webView.loadDataWithBaseURL(HELP_URL, html.replace("<!-- app colors -->", colors), "text/html", "UTF-8", HELP_URL);
        } catch (IOException e) {
            Log.e("HelpActivity", "Could not read offline help", e);
            webView.loadUrl(HELP_URL);
        }
    }

    private static String cssColor(int color) {
        return String.format(Locale.ROOT, "#%06x", color & 0xffffff);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }
}
