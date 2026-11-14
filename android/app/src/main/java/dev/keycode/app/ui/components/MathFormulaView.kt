package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.serialization.json.JsonPrimitive

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MathFormulaBox(
    formula: String,
    modifier: Modifier = Modifier,
    isDisplayMode: Boolean = true,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val isDark = palette.canvas.luminance() < 0.18f
    val textColor = String.format("#%06X", 0xFFFFFF and palette.foreground.toArgb())

    val shape = RoundedCornerShape(12.dp)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val escaped = JsonPrimitive(formula.trim()).toString()

    val htmlContent = remember(formula, isDark, isDisplayMode) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
          <link rel="stylesheet" href="file:///android_asset/katex/katex.min.css">
          <script src="file:///android_asset/katex/katex.min.js"></script>
          <style>
            * { box-sizing: border-box; }
            html, body {
              margin: 0;
              padding: 0;
              background-color: transparent;
              color: $textColor;
              overflow-x: auto;
              overflow-y: hidden;
              display: flex;
              justify-content: ${if (isDisplayMode) "center" else "flex-start"};
              align-items: center;
              min-height: 100%;
            }
            #container {
              padding: 8px 12px;
              width: 100%;
              text-align: ${if (isDisplayMode) "center" else "left"};
            }
            .katex-display { margin: 2px 0 !important; }
            .katex { font-size: 1.18em !important; }
          </style>
        </head>
        <body>
          <div id="container"></div>
          <script>
            try {
              katex.render($escaped, document.getElementById('container'), {
                displayMode: $isDisplayMode,
                throwOnError: false
              });
            } catch (e) {
              document.getElementById('container').innerText = $escaped;
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt.copy(alpha = 0.55f))
            .border(1.dp, palette.separator.copy(alpha = 0.7f), shape),
    ) {
        // Meta header with copy action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Functions,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "公式 (LaTeX)",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                )
            }
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(formula))
                    Toast.makeText(context, "公式源码已复制", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "复制公式",
                    tint = palette.mutedText,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        // Web rendered formula
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(0x00000000)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = true
                    settings.allowContentAccess = false
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = true
                    tag = htmlContent
                    loadDataWithBaseURL("file:///android_asset/katex/", htmlContent, "text/html", "utf-8", null)
                    webViewRef = this
                }
            },
            update = { wv ->
                if (wv.tag != htmlContent) {
                    wv.tag = htmlContent
                    wv.loadDataWithBaseURL("file:///android_asset/katex/", htmlContent, "text/html", "utf-8", null)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp, max = 220.dp),
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }
}
