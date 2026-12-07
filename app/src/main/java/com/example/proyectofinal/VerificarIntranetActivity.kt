package com.example.proyectofinal

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONObject

/**
 * ============================================================================
 * VERIFICACIÓN INSTITUCIONAL: VerificarIntranetActivity (Intranet UNAMAD)
 * ============================================================================
 * Permite al estudiante autenticarse directamente en https://intranet.unamad.edu.pe
 * dentro de un WebView seguro. Tras iniciar sesión, navega a /alumno/notas para
 * extraer automáticamente su código universitario y Escuela Profesional, limpia
 * inmediatamente las cookies/sesión y devuelve el resultado verificado.
 */
class VerificarIntranetActivity : AppCompatActivity() {

    private lateinit var btnBackIntranet: ImageButton
    private lateinit var btnRecargarIntranet: ImageButton
    private lateinit var pbIntranet: LinearProgressIndicator
    private lateinit var webViewIntranet: WebView
    private lateinit var llEstadoExtraccion: LinearLayout
    private lateinit var tvEstadoExtraccion: TextView

    private var yaRedirigioANotas = false
    private var extraccionCompletada = false
    private var reintentosLectura = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_verificar_intranet)

        configurarEdgeToEdgeConHeader(
            findViewById(R.id.rootVerificarIntranet),
            findViewById(R.id.topBar)
        )

        vincularVistas()
        configurarEventos()
        configurarWebView()

        // Limpiar cualquier sesión previa antes de iniciar para evitar cruzar cuentas
        limpiarSesionWebView {
            if (!isFinishing && !isDestroyed) {
                webViewIntranet.loadUrl(URL_INTRANET_HOME)
            }
        }
    }

    private fun vincularVistas() {
        btnBackIntranet = findViewById(R.id.btnBackIntranet)
        btnRecargarIntranet = findViewById(R.id.btnRecargarIntranet)
        pbIntranet = findViewById(R.id.pbIntranet)
        webViewIntranet = findViewById(R.id.webViewIntranet)
        llEstadoExtraccion = findViewById(R.id.llEstadoExtraccion)
        tvEstadoExtraccion = findViewById(R.id.tvEstadoExtraccion)
    }

    private fun configurarEventos() {
        btnBackIntranet.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        btnRecargarIntranet.setOnClickListener {
            yaRedirigioANotas = false
            reintentosLectura = 0
            llEstadoExtraccion.visibility = View.GONE
            webViewIntranet.reload()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (llEstadoExtraccion.visibility != View.VISIBLE && webViewIntranet.canGoBack()) {
                    webViewIntranet.goBack()
                } else {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configurarWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webViewIntranet, false)

        with(webViewIntranet.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            saveFormData = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = false
            displayZoomControls = false
            loadWithOverviewMode = true
            useWideViewPort = true
        }

        webViewIntranet.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (isFinishing || isDestroyed) return
                if (newProgress in 1..99) {
                    pbIntranet.visibility = View.VISIBLE
                    pbIntranet.progress = newProgress
                } else {
                    pbIntranet.visibility = View.GONE
                }
            }
        }

        webViewIntranet.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                return !esUrlPermitida(uri)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view == null || url == null || isFinishing || isDestroyed || extraccionCompletada) return

                val uri = Uri.parse(url)
                val host = uri.host?.lowercase() ?: ""
                if (!host.endsWith("intranet.unamad.edu.pe")) {
                    llEstadoExtraccion.visibility = View.GONE
                    return
                }

                val path = uri.path?.lowercase() ?: ""
                if (path.contains("/account/login") || path.contains("/account/forgotpassword")) {
                    yaRedirigioANotas = false
                    reintentosLectura = 0
                    llEstadoExtraccion.visibility = View.GONE
                    return
                }

                inspeccionarYExtraer(view)
            }
        }
    }

    private fun esUrlPermitida(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return host == "unamad.edu.pe" ||
            host.endsWith(".unamad.edu.pe") ||
            host == "accounts.google.com" ||
            host == "login.microsoftonline.com"
    }

    private fun inspeccionarYExtraer(view: WebView) {
        val js = """
            (function() {
                var hasPwd = !!document.querySelector('input[type="password"]');
                if (hasPwd) {
                    return JSON.stringify({ state: 'LOGIN_FORM' });
                }
                var path = (window.location.pathname || '').toLowerCase();
                if (path.indexOf('/alumno/notas') === -1) {
                    return JSON.stringify({ state: 'LOGGED_IN_NEED_NOTAS' });
                }

                var codigo = '';
                var escuela = '';
                var nombre = '';

                var rows = document.querySelectorAll('.m-portlet__body .row');
                for (var i = 0; i < rows.length; i++) {
                    var labels = rows[i].querySelectorAll('label');
                    for (var j = 0; j < labels.length - 1; j++) {
                        var lblText = (labels[j].textContent || '').trim().toLowerCase();
                        var valText = (labels[j + 1].textContent || '').trim();
                        if (lblText.indexOf('código') !== -1 || lblText.indexOf('codigo') !== -1) {
                            if (valText && !codigo) codigo = valText;
                        } else if (lblText.indexOf('escuela') !== -1 || lblText.indexOf('carrera') !== -1) {
                            if (valText && !escuela) escuela = valText;
                        } else if (lblText.indexOf('estudiante') !== -1 || lblText.indexOf('alumno') !== -1 || lblText.indexOf('nombre') !== -1) {
                            if (valText && !nombre) nombre = valText;
                        }
                    }
                }

                if (!codigo) {
                    var elCod = document.querySelector('.m-portlet__body .row:nth-of-type(1) .col-sm-3 label');
                    if (elCod) codigo = (elCod.textContent || '').trim();
                }
                if (!escuela) {
                    var elEsc = document.querySelector('.m-portlet__body .row:nth-of-type(2) .col-sm-5 label');
                    if (elEsc) escuela = (elEsc.textContent || '').trim();
                }
                if (!nombre) {
                    var nameEl = document.querySelector('.m-card-user__name, .m-topbar__username, .user-name');
                    if (nameEl) nombre = (nameEl.textContent || '').trim();
                }

                return JSON.stringify({
                    state: 'NOTAS_PAGE',
                    codigo: codigo,
                    escuela: escuela,
                    nombre: nombre
                });
            })();
        """.trimIndent()

        view.evaluateJavascript(js) { rawResult ->
            if (isFinishing || isDestroyed || extraccionCompletada) return@evaluateJavascript
            val json = parsearJsonResultadoJs(rawResult) ?: return@evaluateJavascript

            when (json.optString("state")) {
                "LOGIN_FORM" -> {
                    yaRedirigioANotas = false
                    reintentosLectura = 0
                    llEstadoExtraccion.visibility = View.GONE
                }

                "LOGGED_IN_NEED_NOTAS" -> {
                    if (!yaRedirigioANotas) {
                        yaRedirigioANotas = true
                        tvEstadoExtraccion.text = "Obteniendo tu código de estudiante y Escuela Profesional..."
                        llEstadoExtraccion.visibility = View.VISIBLE
                        view.loadUrl(URL_INTRANET_NOTAS)
                    } else {
                        // Si la intranet devolvió al inicio tras intentar entrar a /alumno/notas
                        llEstadoExtraccion.visibility = View.GONE
                        Toast.makeText(
                            this,
                            "No se pudo acceder a /alumno/notas con esta cuenta.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

                "NOTAS_PAGE" -> {
                    val rawCodigo = json.optString("codigo", "").trim().uppercase()
                    val rawEscuela = json.optString("escuela", "").trim()
                    val rawNombre = json.optString("nombre", "").trim()

                    if (REGEX_CODIGO.matches(rawCodigo)) {
                        extraccionCompletada = true
                        val carreraNormalizada = CatalogoUnamad.normalizarCarrera(rawEscuela)
                        tvEstadoExtraccion.text = "Código $rawCodigo verificado. Cerrando sesión..."
                        llEstadoExtraccion.visibility = View.VISIBLE

                        limpiarSesionWebView {
                            if (!isFinishing && !isDestroyed) {
                                val data = Intent().apply {
                                    putExtra(EXTRA_CODIGO, rawCodigo)
                                    putExtra(EXTRA_CARRERA, carreraNormalizada)
                                    putExtra(EXTRA_NOMBRE, rawNombre)
                                }
                                setResult(RESULT_OK, data)
                                finish()
                            }
                        }
                    } else if (reintentosLectura < 3) {
                        reintentosLectura++
                        llEstadoExtraccion.visibility = View.VISIBLE
                        view.postDelayed({
                            if (!isFinishing && !isDestroyed && !extraccionCompletada) {
                                inspeccionarYExtraer(view)
                            }
                        }, 450L)
                    } else {
                        llEstadoExtraccion.visibility = View.GONE
                        Toast.makeText(
                            this,
                            "No se detectó un código de estudiante válido en esta página.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    private fun parsearJsonResultadoJs(rawResult: String?): JSONObject? {
        if (rawResult.isNullOrBlank() || rawResult == "null") return null
        return try {
            val unwrapped = org.json.JSONTokener(rawResult).nextValue()
            when (unwrapped) {
                is String -> JSONObject(unwrapped)
                is JSONObject -> unwrapped
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun limpiarSesionWebView(onDone: (() -> Unit)? = null) {
        try {
            webViewIntranet.clearCache(true)
            webViewIntranet.clearFormData()
            webViewIntranet.clearHistory()
            WebStorage.getInstance().deleteAllData()
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies {
                cookieManager.flush()
                onDone?.invoke()
            }
        } catch (_: Exception) {
            onDone?.invoke()
        }
    }

    override fun onDestroy() {
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webViewIntranet.clearCache(true)
            webViewIntranet.clearFormData()
            webViewIntranet.clearHistory()
            webViewIntranet.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CODIGO = "extra_codigo"
        const val EXTRA_CARRERA = "extra_carrera"
        const val EXTRA_NOMBRE = "extra_nombre"

        private const val URL_INTRANET_HOME = "https://intranet.unamad.edu.pe/"
        private const val URL_INTRANET_NOTAS = "https://intranet.unamad.edu.pe/alumno/notas"
        private val REGEX_CODIGO = Regex("^[0-9A-Z-]{4,20}$")
    }
}
