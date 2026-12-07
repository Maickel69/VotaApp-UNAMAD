package com.example.proyectofinal

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.Firebase
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.auth.auth

/**
 * ============================================================================
 * PANTALLA PRINCIPAL: MainActivity (Panel Cloud + Búsqueda + Categorías + Perfil)
 * ============================================================================
 */
class MainActivity : AppCompatActivity() {

    private lateinit var swipeRefreshMain: SwipeRefreshLayout
    private lateinit var tvUsuarioActual: TextView
    private lateinit var btnCerrarSesion: Button
    private lateinit var tvTotalEncuestas: TextView
    private lateinit var tvActivasEncuestas: TextView
    private lateinit var tvTotalVotos: TextView
    private lateinit var btnCrearEncuesta: Button
    private lateinit var etBuscarEncuesta: EditText
    private lateinit var cgCategorias: ChipGroup
    private lateinit var rgFiltro: RadioGroup
    private lateinit var rbFiltroTodas: RadioButton
    private lateinit var rbFiltroActivas: RadioButton
    private lateinit var rbFiltroCerradas: RadioButton
    private lateinit var llResumenFiltro: LinearLayout
    private lateinit var tvContadorResultados: TextView
    private lateinit var btnLimpiarFiltros: Button
    private lateinit var llContenedorEncuestas: LinearLayout
    private lateinit var llEstadoVacio: LinearLayout
    private lateinit var tvSinEncuestas: TextView
    private lateinit var btnLimpiarFiltrosVacio: Button
    private lateinit var btnCargarDemo: Button

    private var cacheEncuestas: List<Encuesta> = emptyList()
    private var perfilActual: UsuarioPerfil? = null
    private var dialogoCodigoObligatorio: androidx.appcompat.app.AlertDialog? = null

    private var codigoIntranetPendiente: String = ""
    private var carreraIntranetPendiente: String = ""
    private var nombreIntranetPendiente: String = ""
    private var dialogRegViews: RegistroDialogRefs? = null

    private data class RegistroDialogRefs(
        val tilCodigo: TextInputLayout,
        val etCodigo: TextInputEditText,
        val etNombre: TextInputEditText,
        val spCarrera: Spinner,
        val btnVerificar: MaterialButton,
        val llEstadoIntranet: LinearLayout
    )

    private val verificarIntranetDialogLauncher = registerForActivityResult(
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
            codigoIntranetPendiente = codigo
            carreraIntranetPendiente = carrera
            nombreIntranetPendiente = nombre
            aplicarVerificacionEnDialogo()
            Toast.makeText(
                this,
                "Código $codigo verificado desde Intranet UNAMAD.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        configurarEdgeToEdgeConHeader(findViewById(R.id.main), findViewById(R.id.topBar))

        if (Firebase.auth.currentUser == null) {
            irALogin()
            return
        }

        codigoIntranetPendiente = savedInstanceState?.getString(KEY_CODIGO_PENDIENTE, "") ?: ""
        carreraIntranetPendiente = savedInstanceState?.getString(KEY_CARRERA_PENDIENTE, "") ?: ""
        nombreIntranetPendiente = savedInstanceState?.getString(KEY_NOMBRE_PENDIENTE, "") ?: ""

        vincularVistas()
        configurarEventos()
        actualizarSaludo()
        AppUpdateChecker.verificarEnSegundoPlano(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CODIGO_PENDIENTE, codigoIntranetPendiente)
        outState.putString(KEY_CARRERA_PENDIENTE, carreraIntranetPendiente)
        outState.putString(KEY_NOMBRE_PENDIENTE, nombreIntranetPendiente)
    }

    override fun onResume() {
        super.onResume()
        if (Firebase.auth.currentUser != null) {
            actualizarSaludo()
            cargarEncuestasDesdeNube()
        }
    }

    private fun actualizarSaludo() {
        tvUsuarioActual.text = "Hola, ${FirebaseRepository.currentDisplayName()}"
        val uid = FirebaseRepository.currentUid() ?: return
        FirebaseRepository.obtenerPerfilUsuario(uid) { perfil ->
            if (isFinishing || isDestroyed) return@obtenerPerfilUsuario
            perfilActual = perfil
            if (perfil == null || perfil.codigoUniversitario.isBlank()) {
                AdminRepository.verificarAccesoAdmin(uid) { esAdmin, _ ->
                    if (isFinishing || isDestroyed) return@verificarAccesoAdmin
                    if (esAdmin) {
                        startActivity(Intent(this, AdminDashboardActivity::class.java))
                        finish()
                    } else {
                        mostrarDialogoRegistroCodigoObligatorio(perfil)
                    }
                }
            } else {
                val infoExtra = if (perfil.carrera.isNotBlank()) " • ${perfil.codigoUniversitario}" else " (${perfil.codigoUniversitario})"
                tvUsuarioActual.text = "Hola, ${perfil.nombre.ifBlank { FirebaseRepository.currentDisplayName() }}$infoExtra"
            }
        }
    }

    private fun vincularVistas() {
        swipeRefreshMain = findViewById(R.id.swipeRefreshMain)
        tvUsuarioActual = findViewById(R.id.tvUsuarioActual)
        btnCerrarSesion = findViewById(R.id.btnCerrarSesion)
        tvTotalEncuestas = findViewById(R.id.tvTotalEncuestas)
        tvActivasEncuestas = findViewById(R.id.tvActivasEncuestas)
        tvTotalVotos = findViewById(R.id.tvTotalVotos)
        btnCrearEncuesta = findViewById(R.id.btnCrearEncuesta)
        etBuscarEncuesta = findViewById(R.id.etBuscarEncuesta)
        cgCategorias = findViewById(R.id.cgCategorias)
        rgFiltro = findViewById(R.id.rgFiltro)
        rbFiltroTodas = findViewById(R.id.rbFiltroTodas)
        rbFiltroActivas = findViewById(R.id.rbFiltroActivas)
        rbFiltroCerradas = findViewById(R.id.rbFiltroCerradas)
        llResumenFiltro = findViewById(R.id.llResumenFiltro)
        tvContadorResultados = findViewById(R.id.tvContadorResultados)
        btnLimpiarFiltros = findViewById(R.id.btnLimpiarFiltros)
        llContenedorEncuestas = findViewById(R.id.llContenedorEncuestas)
        llEstadoVacio = findViewById(R.id.llEstadoVacio)
        tvSinEncuestas = findViewById(R.id.tvSinEncuestas)
        btnLimpiarFiltrosVacio = findViewById(R.id.btnLimpiarFiltrosVacio)
        btnCargarDemo = findViewById(R.id.btnCargarDemo)

        swipeRefreshMain.setColorSchemeResources(R.color.accent, R.color.primary)
    }

    private fun configurarEventos() {
        swipeRefreshMain.setOnRefreshListener {
            cargarEncuestasDesdeNube()
        }

        btnCrearEncuesta.setOnClickListener {
            startActivity(Intent(this, CrearEncuestaActivity::class.java))
        }

        rgFiltro.setOnCheckedChangeListener { _, _ ->
            aplicarFiltrosLocales(animarEntrada = false)
        }

        cgCategorias.setOnCheckedStateChangeListener { _, _ ->
            aplicarFiltrosLocales(animarEntrada = false)
        }

        etBuscarEncuesta.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                aplicarFiltrosLocales(animarEntrada = false)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val limpiarFiltrosAction = {
            etBuscarEncuesta.setText("")
            cgCategorias.check(R.id.chipCatTodas)
            rbFiltroTodas.isChecked = true
            aplicarFiltrosLocales(animarEntrada = false)
        }
        btnLimpiarFiltros.setOnClickListener { limpiarFiltrosAction() }
        btnLimpiarFiltrosVacio.setOnClickListener { limpiarFiltrosAction() }

        btnCargarDemo.setOnClickListener {
            btnCargarDemo.isEnabled = false
            FirebaseRepository.sembrarEncuestasDemo { ok, err ->
                if (isFinishing || isDestroyed) return@sembrarEncuestasDemo
                btnCargarDemo.isEnabled = true
                if (ok) {
                    Toast.makeText(this, "Encuestas institucionales cargadas en la nube.", Toast.LENGTH_SHORT).show()
                    cargarEncuestasDesdeNube()
                } else {
                    Toast.makeText(this, "Error al cargar demo: $err", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnCerrarSesion.setOnClickListener {
            mostrarDialogoPerfilYCuenta()
        }
        findViewById<View>(R.id.llPerfilHeader).setOnClickListener {
            mostrarDialogoPerfilYCuenta()
        }
    }

    private fun aplicarVerificacionEnDialogo() {
        val refs = dialogRegViews ?: return
        if (codigoIntranetPendiente.isBlank()) return

        refs.etCodigo.setText(codigoIntranetPendiente)
        refs.tilCodigo.error = null
        refs.llEstadoIntranet.visibility = View.VISIBLE
        refs.btnVerificar.text = "Volver a verificar con Intranet"

        val nombreActual = refs.etNombre.text?.toString()?.trim().orEmpty()
        if ((nombreActual.isBlank() || nombreActual == "Usuario Google" || nombreActual == "Usuario UNAMAD") &&
            nombreIntranetPendiente.isNotBlank()
        ) {
            refs.etNombre.setText(nombreIntranetPendiente)
        }

        if (carreraIntranetPendiente.isNotBlank()) {
            val idx = CatalogoUnamad.CARRERAS_UNAMAD.indexOfFirst {
                it.equals(carreraIntranetPendiente, ignoreCase = true)
            }
            if (idx >= 0) {
                refs.spCarrera.setSelection(idx)
                refs.spCarrera.isEnabled = false
            }
        }
    }

    private fun mostrarDialogoRegistroCodigoObligatorio(perfil: UsuarioPerfil?) {
        if (dialogoCodigoObligatorio?.isShowing == true) return
        val user = Firebase.auth.currentUser ?: return
        val uid = user.uid

        val vista = LayoutInflater.from(this).inflate(R.layout.dialog_registro_codigo, null)
        val tvEmail = vista.findViewById<TextView>(R.id.tvRegEmail)
        val btnVerificarIntranet = vista.findViewById<MaterialButton>(R.id.btnVerificarIntranetReg)
        val llEstadoIntranet = vista.findViewById<LinearLayout>(R.id.llEstadoIntranetReg)
        val tilNombre = vista.findViewById<TextInputLayout>(R.id.tilRegNombre)
        val etNombre = vista.findViewById<TextInputEditText>(R.id.etRegNombre)
        val tilCodigo = vista.findViewById<TextInputLayout>(R.id.tilRegCodigo)
        val etCodigo = vista.findViewById<TextInputEditText>(R.id.etRegCodigo)
        val spCarrera = vista.findViewById<Spinner>(R.id.spRegCarrera)

        tvEmail.text = "Correo: ${user.email ?: "Cuenta Google UNAMAD"}"
        etNombre.setText(
            perfil?.nombre?.ifBlank { FirebaseRepository.currentDisplayName() }
                ?: FirebaseRepository.currentDisplayName()
        )
        spCarrera.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            CatalogoUnamad.CARRERAS_UNAMAD
        )
        val idxActual = CatalogoUnamad.CARRERAS_UNAMAD.indexOfFirst {
            it.equals(perfil?.carrera ?: "", ignoreCase = true)
        }
        if (idxActual >= 0) spCarrera.setSelection(idxActual)

        dialogRegViews = RegistroDialogRefs(
            tilCodigo = tilCodigo,
            etCodigo = etCodigo,
            etNombre = etNombre,
            spCarrera = spCarrera,
            btnVerificar = btnVerificarIntranet,
            llEstadoIntranet = llEstadoIntranet
        )

        val lanzarIntranet = {
            verificarIntranetDialogLauncher.launch(Intent(this, VerificarIntranetActivity::class.java))
        }
        btnVerificarIntranet.setOnClickListener { lanzarIntranet() }
        etCodigo.setOnClickListener { lanzarIntranet() }

        if (codigoIntranetPendiente.isNotBlank()) {
            aplicarVerificacionEnDialogo()
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Registro Obligatorio UNAMAD")
            .setView(vista)
            .setCancelable(false)
            .setPositiveButton("Confirmar Código", null)
            .setNeutralButton("Cambiar Cuenta", null)
            .create()

        dialog.setOnDismissListener {
            dialogRegViews = null
        }

        dialog.setOnShowListener {
            val btnPos = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            val btnNeu = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)

            btnPos.setOnClickListener {
                tilNombre.error = null
                tilCodigo.error = null
                val nombre = etNombre.text?.toString()?.trim().orEmpty()
                val codigo = codigoIntranetPendiente.ifBlank { etCodigo.text?.toString().orEmpty() }
                    .trim().uppercase()
                val carrera = carreraIntranetPendiente.ifBlank {
                    spCarrera.selectedItem?.toString() ?: ""
                }

                if (codigo.isBlank() || !Regex("^[0-9A-Z-]{4,20}$").matches(codigo)) {
                    tilCodigo.error = "Primero verifica tu código desde Intranet UNAMAD"
                    Toast.makeText(
                        this,
                        "Pulsa «Obtener código desde Intranet UNAMAD» para validar tu matrícula.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                if (nombre.length < 2) {
                    tilNombre.error = "Ingresa tu nombre completo"
                    etNombre.requestFocus()
                    return@setOnClickListener
                }

                btnPos.isEnabled = false
                btnPos.text = "Guardando..."
                user.updateProfile(
                    UserProfileChangeRequest.Builder().setDisplayName(nombre).build()
                )
                FirebaseRepository.guardarPerfilUsuario(
                    uid,
                    nombre,
                    codigo,
                    user.email ?: "",
                    carrera
                ) { ok, err ->
                    if (isFinishing || isDestroyed) return@guardarPerfilUsuario
                    if (ok) {
                        codigoIntranetPendiente = ""
                        carreraIntranetPendiente = ""
                        nombreIntranetPendiente = ""
                        dialog.dismiss()
                        dialogoCodigoObligatorio = null
                        actualizarSaludo()
                        Toast.makeText(
                            this,
                            "Código universitario ($codigo) registrado de forma permanente.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        btnPos.isEnabled = true
                        btnPos.text = "Confirmar Código"
                        tilCodigo.error = err ?: "No se pudo registrar el código"
                    }
                }
            }

            btnNeu.setOnClickListener {
                codigoIntranetPendiente = ""
                carreraIntranetPendiente = ""
                nombreIntranetPendiente = ""
                dialog.dismiss()
                dialogoCodigoObligatorio = null
                Firebase.auth.signOut()
                irALogin()
            }
        }

        dialogoCodigoObligatorio = dialog
        dialog.show()
    }

    private fun mostrarDialogoPerfilYCuenta() {
        val user = Firebase.auth.currentUser ?: return
        val uid = user.uid

        FirebaseRepository.obtenerPerfilUsuario(uid) { perfil ->
            if (isFinishing || isDestroyed) return@obtenerPerfilUsuario
            if (perfil == null || perfil.codigoUniversitario.isBlank()) {
                mostrarDialogoRegistroCodigoObligatorio(perfil)
                return@obtenerPerfilUsuario
            }

            val codigoFijo = perfil.codigoUniversitario.trim().uppercase()
            val vista = LayoutInflater.from(this).inflate(R.layout.dialog_perfil_cuenta, null)
            val tvEmail = vista.findViewById<TextView>(R.id.tvPerfilEmail)
            val tvCodigo = vista.findViewById<TextView>(R.id.tvPerfilCodigoFijo)
            val tilNombre = vista.findViewById<TextInputLayout>(R.id.tilPerfilNombre)
            val etNombre = vista.findViewById<TextInputEditText>(R.id.etPerfilNombre)
            val spCarrera = vista.findViewById<Spinner>(R.id.spPerfilCarrera)
            val switchTema = vista.findViewById<MaterialSwitch>(R.id.swPerfilModoOscuro)

            tvEmail.text = user.email ?: "Correo no especificado"
            tvCodigo.text = "Código: $codigoFijo (Permanente)"
            etNombre.setText(perfil.nombre.ifBlank { FirebaseRepository.currentDisplayName() })

            spCarrera.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                CatalogoUnamad.CARRERAS_UNAMAD
            )
            val idxActual = CatalogoUnamad.CARRERAS_UNAMAD.indexOfFirst {
                it.equals(perfil.carrera, ignoreCase = true)
            }
            if (idxActual >= 0) spCarrera.setSelection(idxActual)

            switchTema.isChecked = esModoOscuroActivo()
            switchTema.setOnCheckedChangeListener { _, _ ->
                alternarModoOscuro()
            }

            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle("Mi Cuenta UNAMAD")
                .setView(vista)
                .setPositiveButton("Guardar Perfil", null)
                .setNeutralButton("Cerrar Sesión") { _, _ ->
                    Firebase.auth.signOut()
                    irALogin()
                }
                .setNegativeButton("Cerrar", null)
                .create()

            dialog.setOnShowListener {
                val btnGuardar = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                btnGuardar.setOnClickListener {
                    val nuevoNombre = etNombre.text?.toString()?.trim().orEmpty()
                    val nuevaCarrera = spCarrera.selectedItem?.toString() ?: ""
                    if (nuevoNombre.length < 2) {
                        tilNombre.error = "Ingresa al menos 2 caracteres"
                        etNombre.requestFocus()
                        return@setOnClickListener
                    }
                    tilNombre.error = null
                    btnGuardar.isEnabled = false
                    btnGuardar.text = "Guardando..."
                    user.updateProfile(
                        UserProfileChangeRequest.Builder().setDisplayName(nuevoNombre).build()
                    )
                    FirebaseRepository.guardarPerfilUsuario(
                        uid,
                        nuevoNombre,
                        codigoFijo,
                        user.email ?: "",
                        nuevaCarrera
                    ) { ok, err ->
                        if (isFinishing || isDestroyed) return@guardarPerfilUsuario
                        if (ok) {
                            dialog.dismiss()
                            actualizarSaludo()
                            Toast.makeText(this, "Perfil actualizado.", Toast.LENGTH_SHORT).show()
                        } else {
                            btnGuardar.isEnabled = true
                            btnGuardar.text = "Guardar Perfil"
                            Toast.makeText(this, err ?: "No se pudo guardar el perfil.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            dialog.show()
        }
    }

    private fun irALogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    private fun cargarEncuestasDesdeNube() {
        swipeRefreshMain.isRefreshing = true
        FirebaseRepository.listarEncuestas("TODAS") { todas, conteos, error ->
            if (isFinishing || isDestroyed) return@listarEncuestas
            swipeRefreshMain.isRefreshing = false

            if (error != null) {
                Toast.makeText(this, "Error Firestore: $error", Toast.LENGTH_LONG).show()
            }

            cacheEncuestas = todas
            tvTotalEncuestas.text = conteos.first.toString()
            tvActivasEncuestas.text = conteos.second.toString()
            tvTotalVotos.text = conteos.third.toString()

            aplicarFiltrosLocales(animarEntrada = true)
        }
    }

    private fun aplicarFiltrosLocales(animarEntrada: Boolean) {
        val query = etBuscarEncuesta.text.toString().trim().lowercase()

        val catSeleccionada = when (cgCategorias.checkedChipId) {
            R.id.chipCatVotacion -> "Votación"
            R.id.chipCatSatisfaccion -> "Satisfacción"
            R.id.chipCatAcademica -> "Académica"
            R.id.chipCatGeneral -> "General"
            else -> "TODAS"
        }

        val hayFiltroActivo = query.isNotEmpty() || catSeleccionada != "TODAS" || !rbFiltroTodas.isChecked

        val filtradas = cacheEncuestas.filter { enc ->
            val cumpleEstado = when {
                rbFiltroActivas.isChecked -> enc.activa
                rbFiltroCerradas.isChecked -> !enc.activa
                else -> true
            }
            val cumpleCat = when (catSeleccionada) {
                "TODAS" -> true
                "Votación" -> enc.categoria.equals("Votación", ignoreCase = true) ||
                    enc.categoria.equals("Votación Estudiantil", ignoreCase = true)
                else -> enc.categoria.equals(catSeleccionada, ignoreCase = true)
            }
            val cumpleBusqueda = query.isEmpty() ||
                enc.titulo.lowercase().contains(query) ||
                enc.descripcion.lowercase().contains(query) ||
                enc.creadorNombre.lowercase().contains(query) ||
                enc.categoria.lowercase().contains(query)

            cumpleEstado && cumpleCat && cumpleBusqueda
        }

        if (hayFiltroActivo && cacheEncuestas.isNotEmpty()) {
            llResumenFiltro.visibility = View.VISIBLE
            tvContadorResultados.text = "Mostrando ${filtradas.size} de ${cacheEncuestas.size} encuestas"
        } else {
            llResumenFiltro.visibility = View.GONE
        }

        renderizarTarjetas(filtradas, animarEntrada)
    }

    private fun renderizarTarjetas(listaEncuestas: List<Encuesta>, animarEntrada: Boolean) {
        llContenedorEncuestas.removeAllViews()

        if (listaEncuestas.isEmpty()) {
            llEstadoVacio.visibility = View.VISIBLE
            val sinDatosEnNube = cacheEncuestas.isEmpty()
            btnCargarDemo.visibility = if (sinDatosEnNube) View.VISIBLE else View.GONE
            btnLimpiarFiltrosVacio.visibility = if (sinDatosEnNube) View.GONE else View.VISIBLE
            tvSinEncuestas.text = if (sinDatosEnNube) {
                "Aún no hay encuestas registradas en la nube. Crea una nueva o carga las encuestas institucionales de demostración."
            } else {
                "No se encontraron encuestas que coincidan con tu búsqueda o filtro."
            }
            return
        }
        llEstadoVacio.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        val miUid = FirebaseRepository.currentUid()

        for ((index, encuesta) in listaEncuestas.withIndex()) {
            val itemVista = inflater.inflate(R.layout.item_encuesta, llContenedorEncuestas, false)

            val tvTitulo = itemVista.findViewById<TextView>(R.id.tvItemTitulo)
            val tvEstado = itemVista.findViewById<TextView>(R.id.tvItemEstado)
            val tvCategoria = itemVista.findViewById<TextView>(R.id.tvItemCategoria)
            val tvAcceso = itemVista.findViewById<TextView>(R.id.tvItemAcceso)
            val spaceHeader = itemVista.findViewById<View>(R.id.spaceItemHeader)
            val tvFecha = itemVista.findViewById<TextView>(R.id.tvItemFecha)
            val tvDescripcion = itemVista.findViewById<TextView>(R.id.tvItemDescripcion)
            val tvInfo = itemVista.findViewById<TextView>(R.id.tvItemInfo)
            val btnVotar = itemVista.findViewById<Button>(R.id.btnItemVotar)
            val btnResultados = itemVista.findViewById<Button>(R.id.btnItemResultados)
            val llAccionesCreador = itemVista.findViewById<LinearLayout>(R.id.llAccionesCreador)
            val btnEditar = itemVista.findViewById<Button>(R.id.btnItemEditar)
            val btnEliminar = itemVista.findViewById<Button>(R.id.btnItemEliminar)

            tvTitulo.text = encuesta.titulo
            tvCategoria.text = encuesta.categoria
            tvFecha.text = "${encuesta.fechaCreacion}  •  Por ${encuesta.creadorNombre}"
            tvDescripcion.text = encuesta.descripcion
            val labelPreg = if (encuesta.totalPreguntas == 1) "Pregunta" else "Preguntas"
            val labelPart = if (encuesta.totalVotos == 1) "Participante" else "Participantes"
            tvInfo.text = "${encuesta.totalPreguntas} $labelPreg   •   ${encuesta.totalVotos} $labelPart"

            if (encuesta.tieneRestriccionAcceso()) {
                tvAcceso.visibility = View.VISIBLE
                spaceHeader.visibility = View.GONE
                tvAcceso.text = encuesta.etiquetaRestriccion()
            } else {
                tvAcceso.visibility = View.GONE
                spaceHeader.visibility = View.VISIBLE
            }

            if (encuesta.activa) {
                tvEstado.text = "Activa"
                tvEstado.setBackgroundResource(R.drawable.bg_badge_active)
                tvEstado.setTextColor(ContextCompat.getColor(this, R.color.success))
                btnVotar.isEnabled = true
                btnVotar.text = "Emitir Voto"
            } else {
                tvEstado.text = "Cerrada"
                tvEstado.setBackgroundResource(R.drawable.bg_badge_closed)
                tvEstado.setTextColor(ContextCompat.getColor(this, R.color.danger))
                btnVotar.isEnabled = false
                btnVotar.text = "Cerrada"
            }

            val esCreador = miUid != null && encuesta.creadorUid == miUid
            llAccionesCreador.visibility = if (esCreador) View.VISIBLE else View.GONE

            btnVotar.setOnClickListener {
                if (!encuesta.activa) {
                    Toast.makeText(this, "Esta encuesta se encuentra cerrada para votaciones.", Toast.LENGTH_SHORT).show()
                } else if (encuesta.totalPreguntas == 0) {
                    Toast.makeText(this, "Esta encuesta no tiene preguntas registradas aún.", Toast.LENGTH_SHORT).show()
                } else {
                    val (permitido, motivo) = encuesta.verificarAcceso(perfilActual, miUid)
                    if (!permitido) {
                        Toast.makeText(this, motivo, Toast.LENGTH_LONG).show()
                        if (perfilActual?.codigoUniversitario.isNullOrBlank()) {
                            mostrarDialogoPerfilYCuenta()
                        }
                    } else {
                        val intent = Intent(this, RegistrarVotoActivity::class.java).apply {
                            putExtra(EXTRA_ID_ENCUESTA, encuesta.id)
                        }
                        startActivity(intent)
                    }
                }
            }

            btnResultados.setOnClickListener {
                val intent = Intent(this, ResultadosActivity::class.java).apply {
                    putExtra(EXTRA_ID_ENCUESTA, encuesta.id)
                }
                startActivity(intent)
            }

            btnEditar.setOnClickListener {
                val intent = Intent(this, CrearEncuestaActivity::class.java).apply {
                    putExtra(EXTRA_ID_ENCUESTA, encuesta.id)
                }
                startActivity(intent)
            }

            btnEliminar.setOnClickListener {
                mostrarDialogoEliminar(encuesta)
            }

            llContenedorEncuestas.addView(itemVista)

            if (animarEntrada) {
                itemVista.alpha = 0f
                itemVista.translationY = 18f * resources.displayMetrics.density
                itemVista.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((index.coerceAtMost(5) * 40).toLong())
                    .setDuration(240L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }
    }

    private fun mostrarDialogoEliminar(encuesta: Encuesta) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirmar Eliminación")
            .setMessage("¿Está seguro de eliminar permanentemente la encuesta:\n\"${encuesta.titulo}\"?\n\nSe eliminarán todas sus preguntas, alternativas y registros de votación en la nube.")
            .setIcon(android.R.drawable.ic_dialog_alert)
            .setPositiveButton("Sí, Eliminar") { dialog, _ ->
                FirebaseRepository.eliminarEncuesta(encuesta.id) { exito, err ->
                    if (isFinishing || isDestroyed) return@eliminarEncuesta
                    if (exito) {
                        Toast.makeText(this, "Encuesta eliminada correctamente.", Toast.LENGTH_SHORT).show()
                        cargarEncuestasDesdeNube()
                    } else {
                        Toast.makeText(this, "Error al eliminar: $err", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    companion object {
        const val EXTRA_ID_ENCUESTA = "extra_id_encuesta"
        private const val KEY_CODIGO_PENDIENTE = "key_codigo_pendiente"
        private const val KEY_CARRERA_PENDIENTE = "key_carrera_pendiente"
        private const val KEY_NOMBRE_PENDIENTE = "key_nombre_pendiente"
    }
}
