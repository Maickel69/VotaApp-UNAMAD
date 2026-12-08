package com.example.proyectofinal

import android.content.Intent
import android.os.Bundle
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.auth

/**
 * ============================================================================
 * PANTALLA DE ACCESO: LoginActivity (Firebase Authentication + Intranet UNAMAD)
 * ============================================================================
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private lateinit var btnTemaLogin: MaterialButton
    private lateinit var tvBienvenidaLogin: TextView
    private lateinit var tvSubtituloLogin: TextView
    private lateinit var llCamposRegistro: LinearLayout
    private lateinit var btnVerificarIntranetLogin: MaterialButton
    private lateinit var llEstadoIntranetLogin: LinearLayout
    private lateinit var tilAuthNombre: TextInputLayout
    private lateinit var tilAuthCodigo: TextInputLayout
    private lateinit var tilAuthEmail: TextInputLayout
    private lateinit var tilAuthPassword: TextInputLayout
    private lateinit var etAuthNombre: EditText
    private lateinit var etAuthCodigo: EditText
    private lateinit var spCarreraRegistro: Spinner
    private lateinit var etAuthEmail: EditText
    private lateinit var etAuthPassword: EditText
    private lateinit var tvToggleAuthModo: TextView
    private lateinit var tvForgotPassword: TextView
    private lateinit var pbAuth: LinearProgressIndicator
    private lateinit var btnAuthAccion: Button
    private lateinit var btnGoogleSignIn: Button

    private var modoRegistro: Boolean = false
    private var codigoVerificadoIntranet: String = ""
    private var carreraVerificadaIntranet: String = ""

    private val verificarIntranetLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK || result.data == null) return@registerForActivityResult
        val codigo = result.data?.getStringExtra(VerificarIntranetActivity.EXTRA_CODIGO)
            ?.trim()?.uppercase().orEmpty()
        val carrera = result.data?.getStringExtra(VerificarIntranetActivity.EXTRA_CARRERA)
            ?.trim().orEmpty()
        val nombre = result.data?.getStringExtra(VerificarIntranetActivity.EXTRA_NOMBRE)
            ?.trim().orEmpty()

        if (codigo.isNotBlank()) {
            codigoVerificadoIntranet = codigo
            carreraVerificadaIntranet = carrera
            if (etAuthNombre.text.isNullOrBlank() && nombre.isNotBlank()) {
                etAuthNombre.setText(nombre)
            }
            aplicarVerificacionIntranet()
            Toast.makeText(
                this,
                "Código $codigo obtenido correctamente desde Intranet UNAMAD.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken
            if (idToken != null) {
                autenticarConGoogleEnFirebase(
                    idToken,
                    account.displayName ?: "Usuario Google",
                    account.email ?: ""
                )
            } else {
                mostrarCargando(false)
                Toast.makeText(this, "No se obtuvo el token de Google.", Toast.LENGTH_SHORT).show()
            }
        } catch (e: ApiException) {
            mostrarCargando(false)
            Toast.makeText(this, "Acceso con Google cancelado (${e.statusCode}).", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_login)

        configurarEdgeToEdgeConHeader(findViewById(R.id.scrollLogin), findViewById(R.id.topBar))

        auth = Firebase.auth

        if (auth.currentUser != null) {
            vincularVistas()
            mostrarCargando(true)
            redirigirSegunRol(auth.currentUser!!.uid)
            return
        }

        vincularVistas()
        modoRegistro = savedInstanceState?.getBoolean(KEY_MODO_REGISTRO, false) ?: false
        codigoVerificadoIntranet = savedInstanceState?.getString(KEY_CODIGO_VERIFICADO, "") ?: ""
        carreraVerificadaIntranet = savedInstanceState?.getString(KEY_CARRERA_VERIFICADA, "") ?: ""
        aplicarEstadoModo()
        if (codigoVerificadoIntranet.isNotBlank()) {
            aplicarVerificacionIntranet()
        }
        configurarEventos()
        AppUpdateChecker.verificarEnSegundoPlano(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_MODO_REGISTRO, modoRegistro)
        outState.putString(KEY_CODIGO_VERIFICADO, codigoVerificadoIntranet)
        outState.putString(KEY_CARRERA_VERIFICADA, carreraVerificadaIntranet)
    }

    private fun vincularVistas() {
        btnTemaLogin = findViewById(R.id.btnTemaLogin)
        tvBienvenidaLogin = findViewById(R.id.tvBienvenidaLogin)
        tvSubtituloLogin = findViewById(R.id.tvSubtituloLogin)
        llCamposRegistro = findViewById(R.id.llCamposRegistro)
        btnVerificarIntranetLogin = findViewById(R.id.btnVerificarIntranetLogin)
        llEstadoIntranetLogin = findViewById(R.id.llEstadoIntranetLogin)
        tilAuthNombre = findViewById(R.id.tilAuthNombre)
        tilAuthCodigo = findViewById(R.id.tilAuthCodigo)
        tilAuthEmail = findViewById(R.id.tilAuthEmail)
        tilAuthPassword = findViewById(R.id.tilAuthPassword)
        etAuthNombre = findViewById(R.id.etAuthNombre)
        etAuthCodigo = findViewById(R.id.etAuthCodigo)
        // El código solo puede venir de la verificación con Intranet.
        etAuthCodigo.isFocusable = false
        etAuthCodigo.isCursorVisible = false
        spCarreraRegistro = findViewById(R.id.spCarreraRegistro)
        spCarreraRegistro.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            CatalogoUnamad.CARRERAS_UNAMAD
        )
        etAuthEmail = findViewById(R.id.etAuthEmail)
        etAuthPassword = findViewById(R.id.etAuthPassword)
        tvToggleAuthModo = findViewById(R.id.tvToggleAuthModo)
        tvForgotPassword = findViewById(R.id.tvForgotPassword)
        pbAuth = findViewById(R.id.pbAuth)
        btnAuthAccion = findViewById(R.id.btnAuthAccion)
        btnGoogleSignIn = findViewById(R.id.btnGoogleSignIn)

        val oscuro = esModoOscuroActivo()
        btnTemaLogin.text = if (oscuro) "Claro" else "Oscuro"
        btnTemaLogin.icon = ContextCompat.getDrawable(
            this,
            if (oscuro) R.drawable.ic_theme_light else R.drawable.ic_theme_dark
        )
    }

    private fun aplicarVerificacionIntranet() {
        etAuthCodigo.setText(codigoVerificadoIntranet)
        tilAuthCodigo.error = null
        llEstadoIntranetLogin.visibility = View.VISIBLE
        btnVerificarIntranetLogin.text = "Volver a verificar con Intranet"

        if (carreraVerificadaIntranet.isNotBlank()) {
            val idx = CatalogoUnamad.CARRERAS_UNAMAD.indexOfFirst {
                it.equals(carreraVerificadaIntranet, ignoreCase = true)
            }
            if (idx >= 0) {
                spCarreraRegistro.setSelection(idx)
                spCarreraRegistro.isEnabled = false
            }
        }
    }

    private fun limpiarErrores() {
        tilAuthNombre.error = null
        tilAuthCodigo.error = null
        tilAuthEmail.error = null
        tilAuthPassword.error = null
    }

    private fun aplicarEstadoModo() {
        llCamposRegistro.visibility = if (modoRegistro) View.VISIBLE else View.GONE
        btnAuthAccion.text = if (modoRegistro) "Crear Cuenta Institucional" else "Iniciar Sesión"
        tvToggleAuthModo.text = if (modoRegistro) "Ya tengo cuenta" else "Crear cuenta"
        tvBienvenidaLogin.text = if (modoRegistro) "Crear cuenta nueva" else "Bienvenido de nuevo"
        tvSubtituloLogin.text = if (modoRegistro) {
            "Verifica tu Intranet UNAMAD y completa tus datos para participar."
        } else {
            "Ingresa con tu cuenta para participar o gestionar encuestas."
        }
        tvForgotPassword.visibility = if (modoRegistro) View.GONE else View.VISIBLE
        limpiarErrores()
    }

    private fun configurarEventos() {
        btnTemaLogin.setOnClickListener {
            alternarModoOscuro()
        }

        val abrirVerificacionIntranet = {
            verificarIntranetLauncher.launch(Intent(this, VerificarIntranetActivity::class.java))
        }
        btnVerificarIntranetLogin.setOnClickListener { abrirVerificacionIntranet() }
        etAuthCodigo.setOnClickListener { abrirVerificacionIntranet() }

        tvToggleAuthModo.setOnClickListener {
            (llCamposRegistro.parent as? ViewGroup)?.let {
                TransitionManager.beginDelayedTransition(it)
            }
            modoRegistro = !modoRegistro
            aplicarEstadoModo()
        }

        val ejecutarAccionPrincipal = {
            limpiarErrores()
            if (modoRegistro) {
                registrarConCorreo()
            } else {
                iniciarSesionConCorreo()
            }
        }

        btnAuthAccion.setOnClickListener { ejecutarAccionPrincipal() }

        etAuthPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                ejecutarAccionPrincipal()
                true
            } else {
                false
            }
        }

        tvForgotPassword.setOnClickListener {
            mostrarDialogoRecuperarPassword()
        }

        btnGoogleSignIn.setOnClickListener {
            iniciarGoogleSignIn()
        }
    }

    private fun mostrarDialogoRecuperarPassword() {
        val vista = LayoutInflater.from(this).inflate(R.layout.dialog_recuperar_password, null)
        val tilEmail = vista.findViewById<TextInputLayout>(R.id.tilRecuperarEmail)
        val etEmail = vista.findViewById<TextInputEditText>(R.id.etRecuperarEmail)
        etEmail.setText(etAuthEmail.text.toString().trim())

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Recuperar Contraseña")
            .setView(vista)
            .setPositiveButton("Enviar Enlace", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            val btnEnviar = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            btnEnviar.setOnClickListener {
                val correo = etEmail.text?.toString()?.trim().orEmpty()
                if (correo.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(correo).matches()) {
                    tilEmail.error = "Ingresa un correo electrónico válido"
                    etEmail.requestFocus()
                    return@setOnClickListener
                }
                tilEmail.error = null
                btnEnviar.isEnabled = false
                btnEnviar.text = "Enviando..."
                auth.sendPasswordResetEmail(correo)
                    .addOnSuccessListener {
                        if (!isFinishing && !isDestroyed) {
                            dialog.dismiss()
                            Toast.makeText(this, "Enlace enviado a $correo.", Toast.LENGTH_LONG).show()
                        }
                    }
                    .addOnFailureListener { e ->
                        if (!isFinishing && !isDestroyed) {
                            btnEnviar.isEnabled = true
                            btnEnviar.text = "Enviar Enlace"
                            tilEmail.error = e.localizedMessage ?: "No se pudo enviar el enlace"
                        }
                    }
            }
        }
        dialog.show()
    }

    private fun iniciarSesionConCorreo() {
        val email = etAuthEmail.text.toString().trim()
        val password = etAuthPassword.text.toString()

        if (email.isEmpty()) {
            tilAuthEmail.error = "Ingresa tu correo electrónico"
            etAuthEmail.requestFocus()
            return
        }
        if (password.isEmpty()) {
            tilAuthPassword.error = "Ingresa tu contraseña"
            etAuthPassword.requestFocus()
            return
        }

        mostrarCargando(true)
        auth.signInWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val uid = result.user?.uid ?: auth.currentUser?.uid
                if (uid != null) {
                    redirigirSegunRol(uid)
                } else {
                    mostrarCargando(false)
                    irAMain()
                }
            }
            .addOnFailureListener { e ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                mostrarCargando(false)
                Toast.makeText(this, "No se pudo iniciar sesión: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
    }

    private fun registrarConCorreo() {
        val nombre = etAuthNombre.text.toString().trim()
        val codigo = codigoVerificadoIntranet.trim().uppercase()
        val carrera = carreraVerificadaIntranet.ifBlank {
            spCarreraRegistro.selectedItem?.toString() ?: ""
        }
        val email = etAuthEmail.text.toString().trim()
        val password = etAuthPassword.text.toString()

        if (codigo.isBlank() || !Regex("^[0-9A-Z-]{4,20}$").matches(codigo)) {
            tilAuthCodigo.error = "Primero verifica tu código desde Intranet UNAMAD"
            Toast.makeText(this, "Verifica tu código universitario con tu Intranet UNAMAD.", Toast.LENGTH_SHORT).show()
            return
        }
        if (nombre.length < 2) {
            tilAuthNombre.error = "Ingresa tu nombre completo"
            etAuthNombre.requestFocus()
            return
        }
        if (email.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            tilAuthEmail.error = "Ingresa un correo electrónico válido"
            etAuthEmail.requestFocus()
            return
        }
        if (password.length < 6) {
            tilAuthPassword.error = "La contraseña debe tener al menos 6 caracteres"
            etAuthPassword.requestFocus()
            return
        }

        mostrarCargando(true)
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener { result ->
                val user = result.user
                if (user != null) {
                    val profileUpdates = UserProfileChangeRequest.Builder()
                        .setDisplayName(nombre)
                        .build()
                    user.updateProfile(profileUpdates).addOnCompleteListener {
                        FirebaseRepository.guardarPerfilUsuario(
                            user.uid, nombre, codigo, email, carrera
                        ) { ok, err ->
                            if (isFinishing || isDestroyed) return@guardarPerfilUsuario
                            mostrarCargando(false)
                            if (!ok && !err.isNullOrBlank()) {
                                Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                            }
                            irAMain()
                        }
                    }
                } else {
                    mostrarCargando(false)
                    irAMain()
                }
            }
            .addOnFailureListener { e ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                mostrarCargando(false)
                Toast.makeText(this, "No se pudo crear la cuenta: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
    }

    private fun iniciarGoogleSignIn() {
        val webClientIdRes = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (webClientIdRes == 0) {
            Toast.makeText(this, "Configuración OAuth no disponible.", Toast.LENGTH_LONG).show()
            return
        }

        mostrarCargando(true)
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(webClientIdRes))
            .requestEmail()
            .build()
        val client = GoogleSignIn.getClient(this, gso)
        // Limpiar sesión previa en el cliente OAuth para permitir elegir cualquier cuenta @unamad.edu.pe
        client.signOut().addOnCompleteListener {
            googleSignInLauncher.launch(client.signInIntent)
        }
    }

    private fun autenticarConGoogleEnFirebase(idToken: String, nombre: String, email: String) {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(credential)
            .addOnSuccessListener { result ->
                val user = result.user
                if (user != null) {
                    AdminRepository.verificarAccesoAdmin(user.uid) { esAdmin, _ ->
                        if (isFinishing || isDestroyed) return@verificarAccesoAdmin
                        if (esAdmin) {
                            mostrarCargando(false)
                            irAAdminDashboard()
                        } else {
                            FirebaseRepository.guardarPerfilUsuario(
                                user.uid,
                                user.displayName ?: nombre,
                                "",
                                user.email ?: email
                            ) { _, _ ->
                                if (isFinishing || isDestroyed) return@guardarPerfilUsuario
                                mostrarCargando(false)
                                irAMain()
                            }
                        }
                    }
                } else {
                    mostrarCargando(false)
                    irAMain()
                }
            }
            .addOnFailureListener { e ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                mostrarCargando(false)
                Toast.makeText(this, "Error Firebase Google Auth: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
    }

    private fun mostrarCargando(cargando: Boolean) {
        pbAuth.visibility = if (cargando) View.VISIBLE else View.GONE
        btnAuthAccion.isEnabled = !cargando
        btnGoogleSignIn.isEnabled = !cargando
        btnAuthAccion.text = when {
            cargando && modoRegistro -> "Creando cuenta..."
            cargando -> "Iniciando sesión..."
            modoRegistro -> "Crear Cuenta Institucional"
            else -> "Iniciar Sesión"
        }
    }

    private fun redirigirSegunRol(uid: String) {
        AdminRepository.verificarAccesoAdmin(uid) { esAdmin, _ ->
            if (isFinishing || isDestroyed) return@verificarAccesoAdmin
            mostrarCargando(false)
            if (esAdmin) {
                irAAdminDashboard()
            } else {
                irAMain()
            }
        }
    }

    private fun irAAdminDashboard() {
        startActivity(Intent(this, AdminDashboardActivity::class.java))
        finish()
    }

    private fun irAMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private const val KEY_MODO_REGISTRO = "key_modo_registro"
        private const val KEY_CODIGO_VERIFICADO = "key_codigo_verificado"
        private const val KEY_CARRERA_VERIFICADA = "key_carrera_verificada"
    }
}
