package com.lungan.noteapp.core

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Renders LaTeX / math expressions with KaTeX (loaded from CDN).
 *
 * For full offline support, download KaTeX 0.16.x and copy its files into
 * app/src/main/assets/katex/  (katex.min.css, katex.min.js, fonts/*)
 * Then change ASSET_BASE below to "file:///android_asset/katex/".
 */
private const val KATEX_CDN_CSS =
    "https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.css"
private const val KATEX_CDN_JS =
    "https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/katex.min.js"
private const val KATEX_AUTO RENDER_JS =
    "https://cdn.jsdelivr.net/npm/katex@0.16.11/dist/contrib/auto-render.min.js"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MathRenderer(
    text: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = Color.Transparent
) {
    val context = LocalContext.current
    val html = remember(text) { buildHtml(text, backgroundColor) }

    Box(modifier = modifier.background(backgroundColor)) {
        AndroidView(
            factory = {
                WebView(it).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    loadDataWithBaseURL(
                        "https://cdn.jsdelivr.net",
                        html,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
            },
            update = { wv ->
                wv.loadDataWithBaseURL(
                    "https://cdn.jsdelivr.net",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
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
    val bgCss = if (bg == Color.Transparent) "transparent" else "#${alpha(bg)}"
    return """
        <!doctype html>
        <html>
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
        <link rel="stylesheet" href="$KATEX_CDN_CSS">
        <script defer src="$KATEX_CDN_JS"></script>
        <script defer src="$KATEX_AUTO RENDER_JS"></script>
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
          document.addEventListener("DOMContentLoaded", function() {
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
          });
        </script>
        </body>
        </html>
    """.trimIndent()
}

private fun alpha(c: Color): String {
    val a = (c.alpha * 255).toInt().toString(16).padStart(2, '0')
    val r = (c.red * 255).toInt().toString(16).padStart(2, '0')
    val g = (c.green * 255).toInt().toString(16).padStart(2, '0')
    val b = (c.blue * 255).toInt().toString(16).padStart(2, '0')
    return "$r$g$b"  // ARGB would be aarrggbb; we return rgb for CSS
}
