package `in`.anshul.finances

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import `in`.anshul.finances.ui.theme.DarkBackground
import `in`.anshul.finances.ui.theme.FinancesTheme
import `in`.anshul.finances.ui.theme.LightBackground

private const val APP_URL =
    "https://script.google.com/macros/s/AKfycbzBnPtc9rJPO5Kw1QCnczXo9qzT8KF1vWBi30M7mEh_zMLdwxgok0P3k65Oz2pc2W6rzw/exec"

private val INTERNAL_SCHEMES = setOf("about", "data", "blob", "javascript")

class MainActivity : ComponentActivity() {

    private var webViewRef: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val initialDark =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        applyEdgeToEdge(initialDark)
        super.onCreate(savedInstanceState)

        setContent {
            val darkTheme = isSystemInDarkTheme()
            SideEffect {
                applyEdgeToEdge(darkTheme)
            }

            FinancesTheme(darkTheme = darkTheme) {
                FinancesScreen(
                    onWebViewCreated = { webViewRef = it },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        webViewRef?.onResume()
    }

    override fun onPause() {
        webViewRef?.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onStop() {
        CookieManager.getInstance().flush()
        super.onStop()
    }

    override fun onDestroy() {
        webViewRef?.destroy()
        webViewRef = null
        super.onDestroy()
    }

    private fun applyEdgeToEdge(darkTheme: Boolean) {
        val barColor = (if (darkTheme) DarkBackground else LightBackground).toArgb()
        enableEdgeToEdge(
            statusBarStyle = if (darkTheme) {
                SystemBarStyle.dark(barColor)
            } else {
                SystemBarStyle.light(barColor, barColor)
            },
            navigationBarStyle = if (darkTheme) {
                SystemBarStyle.dark(barColor)
            } else {
                SystemBarStyle.light(barColor, barColor)
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }
}

@Composable
private fun FinancesScreen(
    onWebViewCreated: (WebView) -> Unit,
) {
    val context = LocalContext.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val backgroundArgb = backgroundColor.toArgb()

    var webView by remember { mutableStateOf<WebView?>(null) }
    var isOffline by remember { mutableStateOf(!isNetworkAvailable(context)) }
    var isLoading by remember { mutableStateOf(!isOffline) }
    var hasLoadedContent by remember { mutableStateOf(false) }
    var hasMainFrameError by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var canGoBack by remember { mutableStateOf(false) }
    var lastRequestedUrl by remember { mutableStateOf(APP_URL) }

    val animatedProgress by animateFloatAsState(
        targetValue = loadProgress.coerceIn(0.05f, 1f),
        label = "loadProgress",
    )

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    createConfiguredWebView(
                        context = ctx,
                        backgroundArgb = backgroundArgb,
                        onProgressChanged = { progress ->
                            loadProgress = progress / 100f
                        },
                        onPageStarted = { view, url ->
                            canGoBack = view?.canGoBack() == true
                            if (!url.isNullOrBlank() && url != "about:blank") {
                                lastRequestedUrl = url
                            }
                            if (!hasMainFrameError) {
                                isLoading = true
                            }
                        },
                        onPageFinished = { view, url ->
                            canGoBack = view?.canGoBack() == true
                            if (!hasMainFrameError && url != "about:blank") {
                                hasLoadedContent = true
                                isLoading = false
                            }
                        },
                        onVisitedHistoryUpdated = { view ->
                            canGoBack = view?.canGoBack() == true
                        },
                        onMainFrameError = { failedUrl ->
                            hasMainFrameError = true
                            isOffline = true
                            isLoading = false
                            if (!failedUrl.isNullOrBlank() && failedUrl != "about:blank") {
                                lastRequestedUrl = failedUrl
                            }
                        },
                        onExternalLink = { uri ->
                            openInExternalBrowser(ctx, uri)
                        },
                    ).also { created ->
                        webView = created
                        onWebViewCreated(created)
                        if (isNetworkAvailable(ctx)) {
                            created.loadUrl(APP_URL)
                        } else {
                            isOffline = true
                            isLoading = false
                        }
                    }
                },
                update = { view ->
                    view.setBackgroundColor(backgroundArgb)
                },
            )

            if (isLoading && !isOffline) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(backgroundColor),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.TopCenter),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Transparent,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }

            if (isOffline) {
                OfflineScreen(
                    onRetry = {
                        if (isNetworkAvailable(context)) {
                            hasMainFrameError = false
                            isOffline = false
                            isLoading = true
                            loadProgress = 0f
                            val target = webView
                            if (target != null && hasLoadedContent && !target.url.isNullOrBlank() && target.url != "about:blank") {
                                target.reload()
                            } else {
                                target?.loadUrl(lastRequestedUrl)
                            }
                        } else {
                            isOffline = true
                            isLoading = false
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun OfflineScreen(
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "You're offline",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Check your connection and try again",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = onRetry) {
                Text(text = "Try again")
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: Context,
    backgroundArgb: Int,
    onProgressChanged: (Int) -> Unit,
    onPageStarted: (WebView?, String?) -> Unit,
    onPageFinished: (WebView?, String?) -> Unit,
    onVisitedHistoryUpdated: (WebView?) -> Unit,
    onMainFrameError: (String?) -> Unit,
    onExternalLink: (Uri) -> Unit,
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        setBackgroundColor(backgroundArgb)

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        val webView = this
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgressChanged(newProgress)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme in INTERNAL_SCHEMES) {
                    return false
                }
                if (isAllowedInAppHost(uri)) {
                    return false
                }
                onExternalLink(uri)
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                onPageStarted(view, url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                onPageFinished(view, url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                onVisitedHistoryUpdated(view)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    onMainFrameError(request.url?.toString())
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 500) {
                    onMainFrameError(request.url?.toString())
                }
            }
        }
    }
}

private fun isAllowedInAppHost(uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "https" && scheme != "http") return false
    val host = uri.host?.lowercase() ?: return false
    return host == "script.google.com" || host.endsWith(".googleusercontent.com")
}

private fun openInExternalBrowser(context: Context, uri: Uri) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private fun isNetworkAvailable(context: Context): Boolean {
    val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
