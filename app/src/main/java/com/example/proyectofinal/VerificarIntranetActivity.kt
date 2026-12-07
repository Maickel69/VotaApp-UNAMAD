package com.example.proyectofinal

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONObject
import org.json.JSONTokener

/**
 * ============================================================================
 * VERIFICACIÓN INSTITUCIONAL NATIVA: VerificarIntranetActivity
 * ============================================================================
 * Presenta una interfaz 100 % nativa Swiss Civic (sin mostrar jamás la página
 * web de Intranet ni sus anuncios emergentes). Envía las credenciales de forma
 * cifrada contra https://intranet.unamad.edu.pe, extrae código universitario,
 * Escuela Profesional y nombre desde /alumno/notas, y destruye la sesión al
 * instante.
 */
class VerificarIntranetActivity : AppCompatActivity() {

    private lateinit var btnBackIntranet: ImageButton
    private lateinit var pbIntranet: LinearProgressIndicator
    private lateinit var tvEstadoConexionIntranet: TextView
    private lateinit var llErrorIntranet: LinearLayout
    private lateinit var tvErrorIntranet: TextView
    private lateinit var tilUsuarioIntranet: TextInputLayout
    private lateinit var etUsuarioIntranet: TextInputEditText
    private lateinit var tilPasswordIntranet: TextInputLayout
    private lateinit var etPasswordIntranet: TextInputEditText
    private lateinit var llEstadoExtraccion: LinearLayout
    private lateinit var tvEstadoExtraccion: TextView
    private lateinit var btnValidarIntranet: MaterialButton
    private lateinit var webViewIntranet: WebView

    private var paginaLoginLista = false
    private var autenticandoEnCurso = false
    private var usuarioPendiente: String? = null
    private var passwordPendiente: String? = null
    private var navegandoANotas = false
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
        configurarMotorInvisible()

        prepararSesionLimpia()
    }

    private fun vincularVistas() {
        btnBackIntranet = findViewById(R.id.btnBackIntranet)
        pbIntranet = findViewById(R.id.pbIntranet)
        tvEstadoConexionIntranet = findViewById(R.id.tvEstadoConexionIntranet)
        llErrorIntranet = findViewById(R.id.llErrorIntranet)
        tvErrorIntranet = findViewById(R.id.tvErrorIntranet)
        tilUsuarioIntranet = findViewById(R.id.tilUsuarioIntranet)
        etUsuarioIntranet = findViewById(R.id.etUsuarioIntranet)
        tilPasswordIntranet = findViewById(R.id.tilPasswordIntranet)
        etPasswordIntranet = findViewById(R.id.etPasswordIntranet)
        llEstadoExtraccion = findViewById(R.id.llEstadoExtraccion)
        tvEstadoExtraccion = findViewById(R.id.tvEstadoExtraccion)
        btnValidarIntranet = findViewById(R.id.btnValidarIntranet)
        webViewIntranet = findViewById(R.id.webViewIntranet)
    }

    private fun configurarEventos() {
        btnBackIntranet.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }

        btnValidarIntranet.setOnClickListener {
            iniciarValidacionCredenciales()
        }

        etPasswordIntranet.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                iniciarValidacionCredenciales()
                true
            } else {
                false
            }
        }
    }

    private fun prepararSesionLimpia() {
        paginaLoginLista = false
        navegandoANotas = false
        tvEstadoConexionIntranet.text = "Conectando con Intranet UNAMAD..."
        tvEstadoConexionIntranet.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
        limpiarSesionWebView {
            if (!isFinishing && !isDestroyed) {
                webViewIntranet.loadUrl(URL_INTRANET_HOME)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configurarMotorInvisible() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webViewIntranet, false)

        with(webViewIntranet.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = false // Más rápido: no descarga afiches ni banners de Intranet
            blockNetworkImage = true
            @Suppress("DEPRECATION")
            saveFormData = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        webViewIntranet.addJavascriptInterface(IntranetBridge(), "VotaAppIntranet")

        webViewIntranet.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return true
                return !esUrlPermitida(uri)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view == null || url == null || isFinishing || isDestroyed || extraccionCompletada) return

                val uri = Uri.parse(url)
                val host = uri.host?.lowercase().orEmpty()
                if (!host.endsWith("intranet.unamad.edu.pe")) return

                val path = uri.path?.lowercase().orEmpty()
                if (navegandoANotas && path.contains("/alumno/notas")) {
                    extraerDatosDesdeNotas(view)
                    return
                }

                // Verificar si el formulario #main_form_login ya está listo en el DOM
                view.evaluateJavascript(
                    "(function(){ return !!document.getElementById('main_form_login'); })();"
                ) { res ->
                    if (isFinishing || isDestroyed || extraccionCompletada) return@evaluateJavascript
                    if (res == "true") {
                        paginaLoginLista = true
                        tvEstadoConexionIntranet.text = "Conexión cifrada lista"
                        tvEstadoConexionIntranet.setTextColor(
                            ContextCompat.getColor(this@VerificarIntranetActivity, R.color.primary)
                        )
                        val u = usuarioPendiente
                        val p = passwordPendiente
                        if (autenticandoEnCurso && !u.isNullOrBlank() && !p.isNullOrBlank()) {
                            usuarioPendiente = null
                            passwordPendiente = null
                            enviarFormularioEnSegundoPlano(u, p)
                        }
                    } else if (navegandoANotas) {
                        // Si /alumno/notas redirigió a otra ruta (ej. cuenta no estudiantil)
                        mostrarErrorValidacion(
                            "Esta cuenta de Intranet no dispone de ficha estudiantil en /alumno/notas."
                        )
                    }
                }
            }
        }
    }

    private fun iniciarValidacionCredenciales() {
        if (autenticandoEnCurso || extraccionCompletada) return

        val usuario = etUsuarioIntranet.text?.toString()?.trim().orEmpty()
        val password = etPasswordIntranet.text?.toString().orEmpty()

        tilUsuarioIntranet.error = null
        tilPasswordIntranet.error = null
        llErrorIntranet.visibility = View.GONE

        if (usuario.isBlank()) {
            tilUsuarioIntranet.error = "Ingresa tu usuario o código de Intranet"
            etUsuarioIntranet.requestFocus()
            return
        }
        if (password.isBlank()) {
            tilPasswordIntranet.error = "Ingresa tu contraseña de Intranet"
            etPasswordIntranet.requestFocus()
            return
        }

        ocultarTeclado()
        mostrarEstadoCargando(true, "Verificando credenciales con Intranet UNAMAD...")

        if (paginaLoginLista) {
            enviarFormularioEnSegundoPlano(usuario, password)
        } else {
            usuarioPendiente = usuario
            passwordPendiente = password
            webViewIntranet.loadUrl(URL_INTRANET_HOME)
        }
    }

    private fun enviarFormularioEnSegundoPlano(usuario: String, password: String) {
        val uJson = JSONObject.quote(usuario)
        val pJson = JSONObject.quote(password)

        val jsSubmit = """
            (function() {
                try {
                    var hasCaptcha = !!document.querySelector('.g-recaptcha, iframe[src*="recaptcha"], .cf-turnstile');
                    if (hasCaptcha) {
                        VotaAppIntranet.onLoginError('La Intranet activó una verificación adicional temporal. Intenta más tarde.');
                        return;
                    }
                    var form = document.getElementById('main_form_login');
                    if (!form) {
                        VotaAppIntranet.onLoginError('No se pudo conectar con el servidor de Intranet UNAMAD.');
                        return;
                    }
                    var fd = new FormData(form);
                    fd.set('username', $uJson);
                    fd.set('password', $pJson);
                    var actionUrl = form.getAttribute('action') || '/login?returnurl=%2F';

                    fetch(actionUrl, {
                        method: 'POST',
                        body: fd,
                        credentials: 'same-origin',
                        headers: { 'X-Requested-With': 'XMLHttpRequest' }
                    }).then(function(resp) {
                        return resp.text().then(function(txt) {
                            return { ok: resp.ok, status: resp.status, text: txt };
                        });
                    }).then(function(res) {
                        if (res.ok) {
                            VotaAppIntranet.onLoginSuccess();
                        } else {
                            var msg = 'Usuario o contraseña incorrectos.';
                            try {
                                var j = JSON.parse(res.text);
                                if (j && j.message) msg = j.message;
                                if (j && j.reason) msg = j.reason;
                            } catch (e) {}
                            VotaAppIntranet.onLoginError(msg);
                        }
                    }).catch(function() {
                        VotaAppIntranet.onLoginError('Error de red al conectar con intranet.unamad.edu.pe.');
                    });
                } catch (err) {
                    VotaAppIntranet.onLoginError('No se pudo procesar la respuesta de Intranet.');
                }
            })();
        """.trimIndent()

        webViewIntranet.evaluateJavascript(jsSubmit, null)
    }

    private inner class IntranetBridge {
        @JavascriptInterface
        fun onLoginSuccess() {
            runOnUiThread {
                if (isFinishing || isDestroyed || extraccionCompletada) return@runOnUiThread
                navegandoANotas = true
                reintentosLectura = 0
                tvEstadoExtraccion.text = "Credenciales válidas. Obteniendo código y Escuela Profesional..."
                webViewIntranet.loadUrl(URL_INTRANET_NOTAS)
            }
        }

        @JavascriptInterface
        fun onLoginError(mensaje: String?) {
            runOnUiThread {
                if (isFinishing || isDestroyed || extraccionCompletada) return@runOnUiThread
                etPasswordIntranet.setText("")
                mostrarErrorValidacion(
                    mensaje?.takeIf { it.isNotBlank() } ?: "Usuario o contraseña incorrectos."
                )
            }
        }
    }

    private fun extraerDatosDesdeNotas(view: WebView) {
        val jsExtract = """
            (function() {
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
                    codigo: codigo,
                    escuela: escuela,
                    nombre: nombre
                });
            })();
        """.trimIndent()

        view.evaluateJavascript(jsExtract) { rawResult ->
            if (isFinishing || isDestroyed || extraccionCompletada) return@evaluateJavascript
            val json = parsearJsonResultadoJs(rawResult)
            val rawCodigo = json?.optString("codigo", "")?.trim()?.uppercase().orEmpty()
            val rawEscuela = json?.optString("escuela", "")?.trim().orEmpty()
            val rawNombre = json?.optString("nombre", "")?.trim().orEmpty()

            if (REGEX_CODIGO.matches(rawCodigo)) {
                extraccionCompletada = true
                val carreraNormalizada = CatalogoUnamad.normalizarCarrera(rawEscuela)
                tvEstadoExtraccion.text = "¡Código $rawCodigo verificado! Cerrando sesión temporal..."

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
            } else if (reintentosLectura < 4) {
                reintentosLectura++
                view.postDelayed({
                    if (!isFinishing && !isDestroyed && !extraccionCompletada) {
                        extraerDatosDesdeNotas(view)
                    }
                }, 400L)
            } else {
                prepararSesionLimpia()
                mostrarErrorValidacion(
                    "No se encontró un código universitario válido en esta cuenta de Intranet."
                )
            }
        }
    }

    private fun mostrarEstadoCargando(cargando: Boolean, mensaje: String = "") {
        autenticandoEnCurso = cargando
        pbIntranet.visibility = if (cargando) View.VISIBLE else View.GONE
        llEstadoExtraccion.visibility = if (cargando) View.VISIBLE else View.GONE
        if (mensaje.isNotBlank()) {
            tvEstadoExtraccion.text = mensaje
        }
        btnValidarIntranet.isEnabled = !cargando
        etUsuarioIntranet.isEnabled = !cargando
        etPasswordIntranet.isEnabled = !cargando
    }

    private fun mostrarErrorValidacion(mensaje: String) {
        mostrarEstadoCargando(false)
        navegandoANotas = false
        tvErrorIntranet.text = mensaje
        llErrorIntranet.visibility = View.VISIBLE
    }

    private fun ocultarTeclado() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        currentFocus?.windowToken?.let { imm?.hideSoftInputFromWindow(it, 0) }
    }

    private fun esUrlPermitida(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return host == "unamad.edu.pe" || host.endsWith(".unamad.edu.pe")
    }

    private fun parsearJsonResultadoJs(rawResult: String?): JSONObject? {
        if (rawResult.isNullOrBlank() || rawResult == "null") return null
        return try {
            when (val unwrapped = JSONTokener(rawResult).nextValue()) {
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
