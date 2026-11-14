package dev.keycode.app.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Html
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Visibility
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import java.io.File

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreviewBox(
    code: String,
    lang: String = "html",
    modifier: Modifier = Modifier,
    wrapCode: Boolean = false,
) {
    val palette = LocalKeyCodePalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val isDark = palette.canvas.luminance() < 0.18f

    var showPreview by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val shape = RoundedCornerShape(14.dp)

    val renderedHtml = remember(code, isDark, lang) {
        if (lang.equals("svg", ignoreCase = true) || (code.trimStart().startsWith("<svg") && !code.contains("<html"))) {
            """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                * { box-sizing: border-box; }
                html, body {
                  margin: 0; padding: 12px;
                  background: transparent;
                  display: flex; justify-content: center; align-items: center;
                  min-height: 100vh;
                }
                svg { max-width: 100%; height: auto; }
              </style>
            </head>
            <body>$code</body>
            </html>
            """.trimIndent()
        } else {
            code
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardAlt)
            .border(1.dp, palette.separator, shape),
    ) {
        // Tab header: [ 预览 ] [ 源码 ] + Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.cardAlt)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Mode switcher tabs
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HtmlTabChip(
                    label = "网页预览",
                    icon = Icons.Rounded.Visibility,
                    selected = showPreview,
                    onClick = { showPreview = true },
                )
                HtmlTabChip(
                    label = "源码",
                    icon = Icons.Rounded.Code,
                    selected = !showPreview,
                    onClick = { showPreview = false },
                )
            }

            // Quick Actions: Open in Browser + Copy code
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = {
                        runCatching {
                            val tempFile = File(context.cacheDir, "keycode_preview.html")
                            tempFile.writeText(renderedHtml)
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                tempFile,
                            )
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "text/html")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            val chooser = Intent.createChooser(intent, "在浏览器中打开").apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(chooser)
                        }.onFailure { err ->
                            Toast.makeText(context, "无法唤起浏览器: ${err.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = "在浏览器中查看",
                        tint = palette.mutedText,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制代码",
                        tint = palette.mutedText,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Content Area with smooth crossfade transition
        AnimatedContent(
            targetState = showPreview,
            transitionSpec = {
                fadeIn(tween(MotionTokens.FadeDurationMs)) togetherWith fadeOut(tween(MotionTokens.ExitDurationMs))
            },
            label = "html-preview-toggle",
        ) { previewMode ->
            if (previewMode) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 380.dp)
                        .background(if (isDark) Color(0xFF1E293B) else Color.White),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                        return false
                                    }
                                }
                                tag = renderedHtml
                                loadDataWithBaseURL("https://localhost/", renderedHtml, "text/html", "utf-8", null)
                                webViewRef = this
                            }
                        },
                        update = { wv ->
                            if (wv.tag != renderedHtml) {
                                wv.tag = renderedHtml
                                wv.loadDataWithBaseURL("https://localhost/", renderedHtml, "text/html", "utf-8", null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 380.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.codeBackground)
                        .then(if (wrapCode) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                        .padding(12.dp),
                ) {
                    Text(
                        text = code,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 19.sp,
                        ),
                        color = palette.codeText,
                        softWrap = wrapCode,
                    )
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.destroy()
            webViewRef = null
        }
    }
}

@Composable
private fun HtmlTabChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val bg = if (selected) palette.accentSoft else Color.Transparent
    val tint = if (selected) palette.accent else palette.mutedText

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = tint,
        )
    }
}
