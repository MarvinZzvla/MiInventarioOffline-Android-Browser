package com.vendetta.miinventario

import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    companion object {
        // Si la app estuvo en segundo plano más de este tiempo, recarga el WebView
        private const val BACKGROUND_REFRESH_THRESHOLD_MS = 2 * 60 * 1000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Habilitar cookies globalmente
        CookieManager.getInstance().setAcceptCookie(true)
        android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        hideSystemUI()

        setContent {
            WebViewApp()
        }
    }

    @Composable
    fun WebViewApp() {
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = rememberCoroutineScope()
        val appName = stringResource(R.string.app_name)

        // Leer URL guardada en DataStore
        val savedUrl by UrlDataStore.getUrl(context).collectAsState(initial = null)
        var tempUrl by remember { mutableStateOf("") }

        if (savedUrl == null) {
            // Pedir URL la primera vez
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(30.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                    contentDescription = appName,
                    modifier = Modifier.size(180.dp)
                )

                Spacer(Modifier.height(12.dp))

                Text(appName, style = MaterialTheme.typography.headlineMedium)

                Spacer(Modifier.height(24.dp))

                Text("Introduce la URL:", style = MaterialTheme.typography.titleLarge)

                Spacer(Modifier.height(20.dp))

                OutlinedTextField(
                    value = if (tempUrl.isNotBlank()) tempUrl else "192.168.1.100:3000",
                    onValueChange = { tempUrl = it },
                    label = { Text("https://192.168.1.100:3000") },
                    singleLine = true
                )

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = {
                        if (tempUrl.isNotBlank()) {
                            scope.launch {
                                UrlDataStore.saveUrl(context, tempUrl)
                            }
                        }
                    }
                ) {
                    Text("Guardar y abrir")
                }
            }

        } else {
            // Abrir WebView directamente si hay URL guardada
            WebViewScreen(
                url = savedUrl!!,
                onLoadError = { description ->
                    // Si la página no carga, borrar la URL guardada para no
                    // quedar atrapado en un loop intentando abrir una URL mala
                    scope.launch {
                        UrlDataStore.clearUrl(context)
                    }
                    Toast.makeText(
                        context,
                        "No se pudo cargar la página: $description. Introduce la URL de nuevo.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }

    @Composable
    fun WebViewScreen(url: String, onLoadError: (String) -> Unit) {
        val lifecycleOwner = LocalLifecycleOwner.current
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        var backgroundedAt by remember { mutableStateOf<Long?>(null) }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        backgroundedAt = System.currentTimeMillis()
                    }
                    Lifecycle.Event.ON_START -> {
                        val pausedAt = backgroundedAt ?: return@LifecycleEventObserver
                        val elapsed = System.currentTimeMillis() - pausedAt
                        if (elapsed >= BACKGROUND_REFRESH_THRESHOLD_MS) {
                            webViewRef?.reload()
                        }
                        backgroundedAt = null
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    webViewRef = this
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadsImagesAutomatically = true
                        useWideViewPort = true
                        // Respeta el viewport responsive de la página (Tailwind)
                        loadWithOverviewMode = true
                        // Modales fixed/responsive: que el usuario no rompa el layout con zoom manual
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                        // Permite que modales/overlays abran ventanas/popups por JS
                        javaScriptCanOpenWindowsAutomatically = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }

                    // Aceleración por hardware: necesaria para backdrop-filter/blur,
                    // sombras y transiciones de modales
                    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)

                    // Avisa si el Android System WebView del dispositivo es muy viejo
                    // para soportar el CSS moderno que genera Tailwind (oklch, color-mix,
                    // @property, cascade layers -> requieren Chromium 111+)
                    warnIfWebViewOutdated(context)

                    // Cookies
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    // WebViewClient moderno para evitar ERR_CACHE_MISS
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            url: String?
                        ): Boolean {
                            // Dejar que WebView maneje la navegación
                            return false
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)
                            // Solo reaccionar a errores de la página principal,
                            // no de recursos secundarios (imágenes, scripts, etc.)
                            if (request?.isForMainFrame == true) {
                                val description = error?.description?.toString() ?: "error desconocido"
                                onLoadError(description)
                            }
                        }
                    }

                    webChromeClient = WebChromeClient()

                    loadUrl(url)
                }
            },
            update = { webView ->
                webViewRef = webView
            }
        )
    }

    // Versión mínima de Chromium necesaria para el CSS moderno de Tailwind v4
    // (oklch, color-mix, @property, cascade layers).
    private val MIN_CHROMIUM_VERSION = 111

    private fun warnIfWebViewOutdated(context: android.content.Context) {
        val userAgent = WebSettings.getDefaultUserAgent(context)
        val version = Regex("Chrome/(\\d+)").find(userAgent)
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return

        android.util.Log.i(
            "WebViewCompat",
            "Android System WebView -> Chromium $version | UA: $userAgent"
        )

        if (version < MIN_CHROMIUM_VERSION) {
            Toast.makeText(
                context,
                "Tu Android System WebView (Chromium $version) está desactualizado. " +
                        "Actualízalo desde Play Store para que los estilos de Tailwind " +
                        "(modales, colores) se vean igual que en Chrome.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun hideSystemUI() {
        window.decorView.systemUiVisibility =
            (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }
}
