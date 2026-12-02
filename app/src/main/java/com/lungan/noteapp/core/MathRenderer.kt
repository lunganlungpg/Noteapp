package com.lungan.noteapp.core

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Renders LaTeX / math expressions with KaTeX.
 *
 * Loads KaTeX from the bundled assets at file:///android_asset/katex/ if
 * present (created by tools/setup_assets.sh), and transparently falls back
 * to the jsDelivr CDN if the bundled assets are missing.
 */
private const val KATEX_VERSION = "0.16.11"
private const val ASSET_BASE = "file:///android_asset/katex/"
private const val CDN_BASE = "https://cdn.jsdelivr.net/npm/katex@$KATEX_VERSION/dist/"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MathRenderer(
    text: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = Color.Transparent
) {
    val html = androidx.compose.runtime.remember(text, backgroundColor) {
        buildHtml(text, backgroundColor)
    }

    Box(modifier = modifier.background(backgroundColor)) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    webViewClient = WebViewClient()
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    loadDataWithBaseURL(ASSET_BASE, html, "text/html", "UTF-8", null)
                }
            },
            update = { wv ->
                wv.loadDataWithBaseURL(ASSET_BASE, html, "text/html", "UTF-8", null)
            },
            modifier = Modifier.fillMaxSize().padding(8.dp)
        )
    }
}

private fun buildHtml(text: String, bg: Color): String {
    val escaped = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    val bgCss = if (bg == Color.Transparent) "transparent" else rgbHex(bg)
    return """
        <!doctype html>
        <html>
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
        <link rel="stylesheet" href="katex.min.css">
        <script src="katex.min.js"></script>
        <script src="contrib/auto-render.min.js"></script>
        <style>
            html, body {
                margin: 0;
                padding: 8px;
                background: $bgCss;
                color: #1F2933;
                font-family: 'Cursive', serif;
                font-size: 22px;
                line-height: 1.5;
            }
            .katex { font-size: 1.15em; }
            .katex-display { margin: 0.6em 0; }
        </style>
        </head>
        <body>$escaped
        <script>
          // If bundled KaTeX assets exist, render immediately. Otherwise
          // inject CDN <script>/<link> tags as a fallback.
          function doRender() {
              if (window.renderMathInElement) {
                  renderMathInElement(document.body, {
                      delimiters: [
                          {left: "$$", right: "$$", display: true},
                          {left: "$",  right: "$",  display: false},
                          {left: "\\[", right: "\\]", display: true},
                          {left: "\\(", right: "\\)", display: false}
                      ],
                      throwOnError: false
                  });
              }
          }
          if (typeof katex === "undefined") {
              var cdn = "$CDN_BASE";
              var link = document.createElement("link");
              link.rel = "stylesheet";
              link.href = cdn + "katex.min.css";
              document.head.appendChild(link);
              var s1 = document.createElement("script");
              s1.src = cdn + "katex.min.js";
              s1.onload = function() {
                  var s2 = document.createElement("script");
                  s2.src = cdn + "contrib/auto-render.min.js";
                  s2.onload = doRender;
                  document.head.appendChild(s2);
              };
              document.head.appendChild(s1);
          } else {
              doRender();
          }
        </script>
        </body>
        </html>
    """.trimIndent()
}

private fun rgbHex(c: Color): String {
    val r = (c.red * 255).toInt().toString(16).padStart(2, '0')
    val g = (c.green * 255).toInt().toString(16).padStart(2, '0')
    val b = (c.blue * 255).toInt().toString(16).padStart(2, '0')
    return "#$r$g$b"
}
