package com.example.proyectofinal

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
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
import kotlinx.coroutines.launch

/**
 * ============================================================================
 * PANTALLA PRINCIPAL: MainActivity (Panel Cloud + Búsqueda + Categorías + Perfil)
 * ============================================================================
 * La pantalla es un único RecyclerView con cuatro tipos de ítem (cabecera,
 * controles, estado vacío y tarjeta de encuesta). El estado vive en MainViewModel.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var swipeRefreshMain: SwipeRefreshLayout
    private lateinit var rvMain: RecyclerView
    private lateinit var adapter: MainAdapter
    private var ultimoEstado: MainUiState = MainUiState()

    // Vistas de los ítems: se asignan cuando el RecyclerView crea cada ViewHolder
    private lateinit var tvUsuarioActual: TextView
    private lateinit var btnCerrarSesion: Button
    private lateinit var topBarView: View
    private var topBarBasePaddingTop: Int = 0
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

    private val viewModel: MainViewModel by viewModels()
    private var ultimoErrorMostrado: String? = null
    private var ultimoSaludo: String = "Hola"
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

    // ========================================================================
    // CICLO DE VIDA
    // ========================================================================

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
        aplicarTemaGuardado()
        configurarBannerConectividad()

        if (Firebase.auth.currentUser == null) {
            irALogin()
            return
        }

        codigoIntranetPendiente = savedInstanceState?.getString(KEY_CODIGO_PENDIENTE, "") ?: ""
        carreraIntranetPendiente = savedInstanceState?.getString(KEY_CARRERA_PENDIENTE, "") ?: ""
        nombreIntranetPendiente = savedInstanceState?.getString(KEY_NOMBRE_PENDIENTE, "") ?: ""

        vincularVistas()
        configurarEdgeToEdgeRecycler(rvMain)
        observarEstado()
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

    // ========================================================================
    // VISTAS, ESTADO Y SALUDO
    // ========================================================================

    private fun vincularVistas() {
        swipeRefreshMain = findViewById(R.id.swipeRefreshMain)
        rvMain = findViewById(R.id.rvMain)
        swipeRefreshMain.setColorSchemeResources(R.color.accent, R.color.primary)

        adapter = MainAdapter()
        rvMain.layoutManager = LinearLayoutManager(this)
        rvMain.adapter = adapter

        swipeRefreshMain.setOnRefreshListener { cargarEncuestasDesdeNube() }
    }

    private fun observarEstado() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> renderizarEstado(state) }
            }
        }
    }

    private fun renderizarEstado(state: MainUiState) {
        if (isFinishing || isDestroyed) return
        ultimoEstado = state
        swipeRefreshMain.isRefreshing = state.cargando

        val error = state.error
        if (error != null && error != ultimoErrorMostrado) {
            ultimoErrorMostrado = error
            Toast.makeText(this, "Error Firestore: $error", Toast.LENGTH_LONG).show()
        }

        actualizarVistasDeEstado()

        adapter.submitList(construirItems(state))
    }

    private fun construirItems(state: MainUiState): List<MainItem> = buildList {
        add(MainItem.Header)
        add(MainItem.Controles)
        if (state.filtradas.isEmpty()) {
            add(MainItem.Vacio(state.encuestas.isEmpty()))
        } else {
            state.filtradas.forEach { add(MainItem.EncuestaItem(it)) }
        }
    }

    /**
     * Refresca las vistas de los ítems no reciclables. Es seguro llamarlo antes
     * de que el RecyclerView los haya creado: en ese caso no hace nada.
     */
    private fun actualizarVistasDeEstado() {
        val state = ultimoEstado

        if (::tvTotalEncuestas.isInitialized) {
            tvTotalEncuestas.text = state.totalEncuestas.toString()
            tvActivasEncuestas.text = state.activas.toString()
            tvTotalVotos.text = state.totalVotos.toString()
        }

        if (::btnCrearEncuesta.isInitialized) {
            btnCrearEncuesta.visibility = if (state.soloAdminsCreanEncuestas) View.GONE else View.VISIBLE
        }

        if (::llResumenFiltro.isInitialized) {
            if (state.hayFiltroActivo && state.encuestas.isNotEmpty()) {
                llResumenFiltro.visibility = View.VISIBLE
                tvContadorResultados.text =
                    "Mostrando ${state.filtradas.size} de ${state.encuestas.size} encuestas"
            } else {
                llResumenFiltro.visibility = View.GONE
            }
        }
    }

    private fun actualizarSaludo() {
        ultimoSaludo = "Hola, ${FirebaseRepository.currentDisplayName()}"
        pintarSaludo()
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
                val infoExtra = if (perfil.carrera.isNotBlank()) {
                    " • ${perfil.codigoUniversitario}"
                } else {
                    " (${perfil.codigoUniversitario})"
                }
                ultimoSaludo = "Hola, ${perfil.nombre.ifBlank { FirebaseRepository.currentDisplayName() }}$infoExtra"
                pintarSaludo()
            }
        }
    }

    private fun pintarSaludo() {
        if (::tvUsuarioActual.isInitialized) tvUsuarioActual.text = ultimoSaludo
    }

    /**
     * Aplica el inset superior sobre la cabecera. Siempre parte del padding base
     * capturado del XML, así que es idempotente (rotar o re-adjuntar no acumula).
     */
    private fun aplicarInsetCabecera() {
        if (!::topBarView.isInitialized) return
        val bars = ViewCompat.getRootWindowInsets(topBarView)
            ?.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            ) ?: return
        topBarView.setPadding(
            topBarView.paddingLeft,
            topBarBasePaddingTop + bars.top,
            topBarView.paddingRight,
            topBarView.paddingBottom
        )
    }

    // ========================================================================
    // FILTROS Y CARGA
    // ========================================================================

    private fun restaurarFiltrosEnUi() {
        etBuscarEncuesta.setText(ultimoEstado.query)
        when (ultimoEstado.categoria) {
            "Votación" -> cgCategorias.check(R.id.chipCatVotacion)
            "Satisfacción" -> cgCategorias.check(R.id.chipCatSatisfaccion)
            "Académica" -> cgCategorias.check(R.id.chipCatAcademica)
            "General" -> cgCategorias.check(R.id.chipCatGeneral)
            else -> cgCategorias.check(R.id.chipCatTodas)
        }
        when (ultimoEstado.estado) {
            FiltroEstadoMain.ACTIVAS -> rbFiltroActivas.isChecked = true
            FiltroEstadoMain.CERRADAS -> rbFiltroCerradas.isChecked = true
            else -> rbFiltroTodas.isChecked = true
        }
    }

    private fun configurarEventosControles() {
        btnCrearEncuesta.setOnClickListener {
            startActivity(Intent(this, CrearEncuestaActivity::class.java))
        }
        rgFiltro.setOnCheckedChangeListener { _, _ -> aplicarFiltrosLocales() }
        cgCategorias.setOnCheckedStateChangeListener { _, _ -> aplicarFiltrosLocales() }
        etBuscarEncuesta.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                aplicarFiltrosLocales()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        btnLimpiarFiltros.setOnClickListener { limpiarFiltros() }
    }

    private fun limpiarFiltros() {
        etBuscarEncuesta.setText("")
        cgCategorias.check(R.id.chipCatTodas)
        rbFiltroTodas.isChecked = true
        aplicarFiltrosLocales()
    }

    private fun aplicarFiltrosLocales() {
        val query = etBuscarEncuesta.text.toString().trim()
        val categoria = when (cgCategorias.checkedChipId) {
            R.id.chipCatVotacion -> "Votación"
            R.id.chipCatSatisfaccion -> "Satisfacción"
            R.id.chipCatAcademica -> "Académica"
            R.id.chipCatGeneral -> "General"
            else -> "TODAS"
        }
        val estado = when {
            rbFiltroActivas.isChecked -> FiltroEstadoMain.ACTIVAS
            rbFiltroCerradas.isChecked -> FiltroEstadoMain.CERRADAS
            else -> FiltroEstadoMain.TODAS
        }
        viewModel.setFiltros(query, categoria, estado)
    }

    private fun cargarEncuestasDesdeNube() {
        viewModel.cargar()
    }

    private fun cargarEncuestasDemo(boton: View) {
        boton.isEnabled = false
        FirebaseRepository.sembrarEncuestasDemo { ok, err ->
            if (isFinishing || isDestroyed) return@sembrarEncuestasDemo
            boton.isEnabled = true
            if (ok) {
                Toast.makeText(this, "Encuestas institucionales cargadas en la nube.", Toast.LENGTH_SHORT).show()
                cargarEncuestasDesdeNube()
            } else {
                Toast.makeText(this, "Error al cargar demo: $err", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun emitirVoto(encuesta: Encuesta) {
        if (!encuesta.activa) {
            Toast.makeText(this, "Esta encuesta se encuentra cerrada para votaciones.", Toast.LENGTH_SHORT).show()
        } else if (encuesta.estadoVentana() != EstadoVentana.ABIERTA) {
            Toast.makeText(
                this,
                encuesta.etiquetaVentana() ?: "La votación no está abierta.",
                Toast.LENGTH_LONG
            ).show()
        } else if (encuesta.totalPreguntas == 0) {
            Toast.makeText(this, "Esta encuesta no tiene preguntas registradas aún.", Toast.LENGTH_SHORT).show()
        } else {
            val miUid = FirebaseRepository.currentUid()
            val (permitido, motivo) = encuesta.verificarAcceso(perfilActual, miUid)
            if (!permitido) {
                Toast.makeText(this, motivo, Toast.LENGTH_LONG).show()
                if (perfilActual?.codigoUniversitario.isNullOrBlank()) {
                    mostrarDialogoPerfilYCuenta()
                }
            } else {
                startActivity(
                    Intent(this, RegistrarVotoActivity::class.java).apply {
                        putExtra(EXTRA_ID_ENCUESTA, encuesta.id)
                    }
                )
            }
        }
    }

    private fun bindEncuesta(itemVista: View, encuesta: Encuesta) {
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
        val ventanaLabel = encuesta.etiquetaVentana()
        tvInfo.text = buildString {
            append("${encuesta.totalPreguntas} $labelPreg   •   ${encuesta.totalVotos} $labelPart")
            if (ventanaLabel != null) append("   •   $ventanaLabel")
        }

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
            btnVotar.isEnabled = false
            btnVotar.text = "Cerrada"
        }

        val esCreador = FirebaseRepository.currentUid()?.let { it == encuesta.creadorUid } == true
        llAccionesCreador.visibility = if (esCreador) View.VISIBLE else View.GONE

        btnVotar.setOnClickListener { emitirVoto(encuesta) }
        btnResultados.setOnClickListener {
            startActivity(
                Intent(this, ResultadosActivity::class.java).apply {
                    putExtra(EXTRA_ID_ENCUESTA, encuesta.id)
                }
            )
        }
        btnEditar.setOnClickListener {
            startActivity(
                Intent(this, CrearEncuestaActivity::class.java).apply {
                    putExtra(EXTRA_ID_ENCUESTA, encuesta.id)
                }
            )
        }
        btnEliminar.setOnClickListener { mostrarDialogoEliminar(encuesta) }
    }

    private fun bindVacio(itemView: View, sinDatosEnNube: Boolean) {
        itemView.findViewById<TextView>(R.id.tvSinEncuestas).text = if (sinDatosEnNube) {
            "Aún no hay encuestas registradas en la nube. Crea una nueva o carga las encuestas institucionales de demostración."
        } else {
            "No se encontraron encuestas que coincidan con tu búsqueda o filtro."
        }
        itemView.findViewById<View>(R.id.btnCargarDemo).visibility =
            if (sinDatosEnNube) View.VISIBLE else View.GONE
        itemView.findViewById<View>(R.id.btnLimpiarFiltrosVacio).visibility =
            if (sinDatosEnNube) View.GONE else View.VISIBLE
    }

    // ========================================================================
    // DIÁLOGOS DE CUENTA Y REGISTRO
    // ========================================================================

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

    /** El código verificado en la Intranet ya lo tiene otra cuenta: se puede reportar. */
    private fun ofrecerReporteSuplantacion(codigo: String, nombre: String, carrera: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.acc_codigo_ocupado_titulo)
            .setMessage(getString(R.string.acc_codigo_ocupado_mensaje, codigo))
            .setPositiveButton(R.string.acc_btn_reportar_suplantacion) { _, _ ->
                FirebaseRepository.reportarSuplantacion(codigo, nombre, carrera) { ok, err ->
                    if (isFinishing || isDestroyed) return@reportarSuplantacion
                    val texto = if (ok) {
                        getString(R.string.acc_reporte_enviado)
                    } else {
                        err?.takeIf { it.startsWith("Ya reportaste") }
                            ?: getString(R.string.acc_reporte_error, err ?: "")
                    }
                    Toast.makeText(this, texto, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(R.string.acc_btn_cerrar, null)
            .show()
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
        // El código solo puede venir de la verificación con Intranet.
        etCodigo.isFocusable = false
        etCodigo.isCursorVisible = false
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
                val codigo = codigoIntranetPendiente.trim().uppercase()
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
                        if (FirebaseRepository.esErrorCodigoOcupado(err)) {
                            ofrecerReporteSuplantacion(codigo, nombre, carrera)
                        }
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
            val tvAvisoCarrera = vista.findViewById<TextView>(R.id.tvPerfilAvisoCarrera)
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

            // La carrera solo se fija una vez; después únicamente un administrador puede corregirla.
            if (perfil.carrera.isNotBlank()) {
                spCarrera.isEnabled = false
                tvAvisoCarrera.visibility = View.VISIBLE
            }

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

    private fun mostrarDialogoEliminar(encuesta: Encuesta) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirmar Eliminación")
            .setMessage("¿Está seguro de eliminar permanentemente la encuesta:\n\"${encuesta.titulo}\"?\n\nSe eliminarán todas sus preguntas, alternativas y registros de votación en la nube.")
            .setIcon(android.R.drawable.ic_dialog_alert)
            .setPositiveButton("Sí, Eliminar") { dialog, _ ->
                viewModel.eliminar(encuesta.id) { exito, err ->
                    if (isFinishing || isDestroyed) return@eliminar
                    if (exito) {
                        Toast.makeText(this, "Encuesta eliminada correctamente.", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Error al eliminar: $err", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    // ========================================================================
    // RECYCLERVIEW: UN SOLO ADAPTADOR CON CUATRO TIPOS DE ÍTEM
    // ========================================================================

    private sealed interface MainItem {
        data object Header : MainItem
        data object Controles : MainItem
        data class Vacio(val sinDatosEnNube: Boolean) : MainItem
        data class EncuestaItem(val encuesta: Encuesta) : MainItem
    }

    private class MainVH(view: View) : RecyclerView.ViewHolder(view)

    private inner class MainAdapter : ListAdapter<MainItem, RecyclerView.ViewHolder>(MAIN_ITEM_DIFF) {

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = when (val item = getItem(position)) {
            MainItem.Header -> 1L
            MainItem.Controles -> 2L
            is MainItem.Vacio -> 3L
            is MainItem.EncuestaItem -> 1000L + item.encuesta.id.hashCode()
        }

        override fun getItemViewType(position: Int): Int = when (getItem(position)) {
            MainItem.Header -> TIPO_HEADER
            MainItem.Controles -> TIPO_CONTROLES
            is MainItem.Vacio -> TIPO_VACIO
            is MainItem.EncuestaItem -> TIPO_ENCUESTA
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                TIPO_HEADER -> {
                    val vh = MainVH(inflater.inflate(R.layout.item_main_header, parent, false))
                    vh.setIsRecyclable(false)
                    tvUsuarioActual = vh.itemView.findViewById(R.id.tvUsuarioActual)
                    btnCerrarSesion = vh.itemView.findViewById(R.id.btnCerrarSesion)
                    vh.itemView.findViewById<View>(R.id.llPerfilHeader)
                        .setOnClickListener { mostrarDialogoPerfilYCuenta() }
                    btnCerrarSesion.setOnClickListener { mostrarDialogoPerfilYCuenta() }
                    topBarView = vh.itemView.findViewById(R.id.topBar)
                    topBarBasePaddingTop = topBarView.paddingTop
                    pintarSaludo()
                    vh
                }

                TIPO_CONTROLES -> {
                    val vh = MainVH(inflater.inflate(R.layout.item_main_controles, parent, false))
                    vh.setIsRecyclable(false)
                    tvTotalEncuestas = vh.itemView.findViewById(R.id.tvTotalEncuestas)
                    tvActivasEncuestas = vh.itemView.findViewById(R.id.tvActivasEncuestas)
                    tvTotalVotos = vh.itemView.findViewById(R.id.tvTotalVotos)
                    btnCrearEncuesta = vh.itemView.findViewById(R.id.btnCrearEncuesta)
                    etBuscarEncuesta = vh.itemView.findViewById(R.id.etBuscarEncuesta)
                    cgCategorias = vh.itemView.findViewById(R.id.cgCategorias)
                    rgFiltro = vh.itemView.findViewById(R.id.rgFiltro)
                    rbFiltroTodas = vh.itemView.findViewById(R.id.rbFiltroTodas)
                    rbFiltroActivas = vh.itemView.findViewById(R.id.rbFiltroActivas)
                    rbFiltroCerradas = vh.itemView.findViewById(R.id.rbFiltroCerradas)
                    llResumenFiltro = vh.itemView.findViewById(R.id.llResumenFiltro)
                    tvContadorResultados = vh.itemView.findViewById(R.id.tvContadorResultados)
                    btnLimpiarFiltros = vh.itemView.findViewById(R.id.btnLimpiarFiltros)
                    restaurarFiltrosEnUi()
                    configurarEventosControles()
                    actualizarVistasDeEstado()
                    vh
                }

                TIPO_VACIO -> {
                    val vh = MainVH(inflater.inflate(R.layout.item_main_vacio, parent, false))
                    vh.itemView.findViewById<View>(R.id.btnLimpiarFiltrosVacio)
                        .setOnClickListener { limpiarFiltros() }
                    vh.itemView.findViewById<Button>(R.id.btnCargarDemo)
                        .setOnClickListener { boton -> cargarEncuestasDemo(boton) }
                    vh
                }

                else -> MainVH(inflater.inflate(R.layout.item_encuesta, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = getItem(position)) {
                is MainItem.EncuestaItem -> bindEncuesta(holder.itemView, item.encuesta)
                is MainItem.Vacio -> bindVacio(holder.itemView, item.sinDatosEnNube)
                else -> Unit
            }
        }

        override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
            super.onViewAttachedToWindow(holder)
            if (holder.itemViewType == TIPO_HEADER) {
                topBarView.post { aplicarInsetCabecera() }
            }
        }
    }

    companion object {
        const val EXTRA_ID_ENCUESTA = "extra_id_encuesta"
        private const val KEY_CODIGO_PENDIENTE = "key_codigo_pendiente"
        private const val KEY_CARRERA_PENDIENTE = "key_carrera_pendiente"
        private const val KEY_NOMBRE_PENDIENTE = "key_nombre_pendiente"

        private const val TIPO_HEADER = 0
        private const val TIPO_CONTROLES = 1
        private const val TIPO_VACIO = 2
        private const val TIPO_ENCUESTA = 3

        private fun firmaEncuesta(enc: Encuesta): String = listOf(
            enc.id, enc.titulo, enc.descripcion, enc.categoria, enc.activa,
            enc.fechaCreacion, enc.creadorUid, enc.creadorNombre,
            enc.carreraRestringida, enc.codigosPermitidos,
            enc.preguntas.size, enc.totalPreguntas, enc.totalVotos
        ).joinToString("|")

        private val MAIN_ITEM_DIFF = object : DiffUtil.ItemCallback<MainItem>() {
            override fun areItemsTheSame(oldItem: MainItem, newItem: MainItem): Boolean =
                when {
                    oldItem is MainItem.EncuestaItem && newItem is MainItem.EncuestaItem ->
                        oldItem.encuesta.id == newItem.encuesta.id
                    oldItem is MainItem.Vacio && newItem is MainItem.Vacio -> true
                    else -> oldItem == newItem
                }

            override fun areContentsTheSame(oldItem: MainItem, newItem: MainItem): Boolean =
                when {
                    oldItem is MainItem.EncuestaItem && newItem is MainItem.EncuestaItem ->
                        firmaEncuesta(oldItem.encuesta) == firmaEncuesta(newItem.encuesta)
                    oldItem is MainItem.Vacio && newItem is MainItem.Vacio ->
                        oldItem.sinDatosEnNube == newItem.sinDatosEnNube
                    else -> true
                }
        }
    }
}
