package com.example.proyectofinal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale
import kotlinx.coroutines.launch

class AdminDashboardActivity : AppCompatActivity() {

    private lateinit var swipeRefreshAdmin: SwipeRefreshLayout
    private lateinit var tvAdminSesion: TextView
    private lateinit var btnTemaAdmin: MaterialButton
    private lateinit var btnCerrarSesionAdmin: MaterialButton
    private lateinit var tvKpiEncuestas: TextView
    private lateinit var tvKpiActivas: TextView
    private lateinit var tvKpiVotos: TextView
    private lateinit var tvKpiEstudiantes: TextView
    private lateinit var switchSoloAdminsCrean: MaterialSwitch
    private lateinit var cardReportesSuplantacion: View
    private lateinit var tvReportesSuplantacion: TextView
    private lateinit var pbCargaDashboard: LinearProgressIndicator
    private lateinit var etBuscarAdmin: TextInputEditText
    private lateinit var tilBuscarAdmin: TextInputLayout

    private lateinit var llTabEncuestas: LinearLayout
    private lateinit var cgFiltroEncuestasAdmin: ChipGroup
    private lateinit var tvEmptyEncuestas: TextView
    private lateinit var llListaEncuestasAdmin: LinearLayout

    private lateinit var llTabEstudiantes: LinearLayout
    private lateinit var tvResumenEstudiantes: TextView
    private lateinit var tvEmptyEstudiantes: TextView
    private lateinit var llListaEstudiantesAdmin: LinearLayout

    private lateinit var llTabAuditoria: LinearLayout
    private lateinit var llResumenCarrerasAuditoria: LinearLayout
    private lateinit var tvEmptyAuditoria: TextView
    private lateinit var llListaAuditoriaGlobal: LinearLayout

    private lateinit var bottomNavAdmin: BottomNavigationView
    private lateinit var fabNuevaEncuesta: ExtendedFloatingActionButton
    private lateinit var scrollAdminDashboard: NestedScrollView

    private val viewModel: AdminDashboardViewModel by viewModels()
    private var ultimoEstado: AdminDashboardUiState = AdminDashboardUiState()
    private var ultimoErrorMostrado: String? = null
    private var tabActual: Int = R.id.nav_encuestas
    private var actualizandoSwitchConfig: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        aplicarTemaGuardado()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_admin_dashboard)
        configurarBannerConectividad()

        configurarEdgeToEdgeDashboard(
            findViewById(R.id.rootAdminDashboard),
            findViewById(R.id.topBar),
            findViewById(R.id.bottomNavAdmin)
        )

        val uid = AdminRepository.currentUid()
        if (uid.isNullOrBlank()) {
            volverALogin()
            return
        }

        vincularVistas()
        configurarEventos()
        observarEstado()

        if (savedInstanceState != null) {
            tabActual = savedInstanceState.getInt(KEY_TAB_ACTUAL, R.id.nav_encuestas)
            bottomNavAdmin.selectedItemId = tabActual
        }
        actualizarTabVisible(tabActual)
        AppUpdateChecker.verificarEnSegundoPlano(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB_ACTUAL, tabActual)
    }

    override fun onResume() {
        super.onResume()
        val uid = AdminRepository.currentUid()
        if (uid.isNullOrBlank()) {
            volverALogin()
            return
        }
        viewModel.cargar()
    }

    private fun vincularVistas() {
        swipeRefreshAdmin = findViewById(R.id.swipeRefreshAdmin)
        tvAdminSesion = findViewById(R.id.tvAdminSesion)
        btnTemaAdmin = findViewById(R.id.btnTemaAdmin)
        btnCerrarSesionAdmin = findViewById(R.id.btnCerrarSesionAdmin)

        tvKpiEncuestas = findViewById(R.id.tvKpiEncuestas)
        tvKpiActivas = findViewById(R.id.tvKpiActivas)
        tvKpiVotos = findViewById(R.id.tvKpiVotos)
        tvKpiEstudiantes = findViewById(R.id.tvKpiEstudiantes)
        switchSoloAdminsCrean = findViewById(R.id.switchSoloAdminsCrean)
        cardReportesSuplantacion = findViewById(R.id.cardReportesSuplantacion)
        tvReportesSuplantacion = findViewById(R.id.tvReportesSuplantacion)
        pbCargaDashboard = findViewById(R.id.pbCargaDashboard)
        etBuscarAdmin = findViewById(R.id.etBuscarAdmin)
        tilBuscarAdmin = findViewById(R.id.tilBuscarAdmin)

        llTabEncuestas = findViewById(R.id.llTabEncuestas)
        cgFiltroEncuestasAdmin = findViewById(R.id.cgFiltroEncuestasAdmin)
        tvEmptyEncuestas = findViewById(R.id.tvEmptyEncuestas)
        llListaEncuestasAdmin = findViewById(R.id.llListaEncuestasAdmin)

        llTabEstudiantes = findViewById(R.id.llTabEstudiantes)
        tvResumenEstudiantes = findViewById(R.id.tvResumenEstudiantes)
        tvEmptyEstudiantes = findViewById(R.id.tvEmptyEstudiantes)
        llListaEstudiantesAdmin = findViewById(R.id.llListaEstudiantesAdmin)

        llTabAuditoria = findViewById(R.id.llTabAuditoria)
        llResumenCarrerasAuditoria = findViewById(R.id.llResumenCarrerasAuditoria)
        tvEmptyAuditoria = findViewById(R.id.tvEmptyAuditoria)
        llListaAuditoriaGlobal = findViewById(R.id.llListaAuditoriaGlobal)

        bottomNavAdmin = findViewById(R.id.bottomNavAdmin)
        fabNuevaEncuesta = findViewById(R.id.fabNuevaEncuesta)
        scrollAdminDashboard = findViewById(R.id.scrollAdminDashboard)

        swipeRefreshAdmin.setColorSchemeResources(R.color.accent, R.color.admin_gold)

        val nombre = AdminRepository.currentDisplayName()
        val email = AdminRepository.currentEmail()
        // Una sola línea legible: el correo identifica la sesión; el nombre solo si no hay correo.
        tvAdminSesion.text = email.ifBlank { nombre }

        val oscuro = esModoOscuroActivo()
        btnTemaAdmin.icon = ContextCompat.getDrawable(
            this,
            if (oscuro) R.drawable.ic_theme_light else R.drawable.ic_theme_dark
        )
    }

    private fun configurarEventos() {
        swipeRefreshAdmin.setOnRefreshListener { viewModel.cargar() }

        btnTemaAdmin.setOnClickListener {
            alternarModoOscuro()
        }

        cardReportesSuplantacion.setOnClickListener { mostrarListaReportes() }

        switchSoloAdminsCrean.setOnCheckedChangeListener { _, isChecked ->
            if (actualizandoSwitchConfig) return@setOnCheckedChangeListener
            viewModel.actualizarSoloAdminsCreanEncuestas(isChecked) { ok, err ->
                if (isFinishing || isDestroyed) return@actualizarSoloAdminsCreanEncuestas
                if (ok) {
                    val msg = if (isChecked) {
                        getString(R.string.admin_config_solo_admins_on)
                    } else {
                        getString(R.string.admin_config_solo_admins_off)
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, getString(R.string.admin_config_error_guardar, err ?: ""), Toast.LENGTH_LONG).show()
                }
            }
        }

        btnCerrarSesionAdmin.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Cerrar Sesión Administrativa")
                .setMessage("¿Deseas salir del panel VotaApp Admin?")
                .setPositiveButton("Cerrar Sesión") { _, _ ->
                    AdminRepository.signOut()
                    val webClientIdRes = resources.getIdentifier("default_web_client_id", "string", packageName)
                    if (webClientIdRes != 0) {
                        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                            .requestIdToken(getString(webClientIdRes))
                            .requestEmail()
                            .build()
                        GoogleSignIn.getClient(this, gso).signOut()
                    }
                    volverALogin()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        etBuscarAdmin.doAfterTextChanged {
            viewModel.setQuery(it?.toString().orEmpty())
        }

        cgFiltroEncuestasAdmin.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: R.id.chipEncuestasTodas
            viewModel.setFiltroEstado(
                when (checkedId) {
                    R.id.chipEncuestasActivas -> FiltroEstadoAdmin.ACTIVAS
                    R.id.chipEncuestasCerradas -> FiltroEstadoAdmin.CERRADAS
                    else -> FiltroEstadoAdmin.TODAS
                }
            )
        }

        bottomNavAdmin.setOnItemSelectedListener { item ->
            tabActual = item.itemId
            actualizarTabVisible(tabActual)
            renderizarContenidoSegunTab()
            true
        }

        fabNuevaEncuesta.setOnClickListener {
            startActivity(Intent(this, AdminEditarEncuestaActivity::class.java))
        }

        scrollAdminDashboard.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (scrollY > oldScrollY + 8) fabNuevaEncuesta.shrink()
            else if (scrollY < oldScrollY - 8) fabNuevaEncuesta.extend()
        })
    }

    private fun actualizarTabVisible(itemId: Int) {
        tilBuscarAdmin.hint = when (itemId) {
            R.id.nav_estudiantes -> "Buscar por nombre, código, escuela o correo"
            R.id.nav_auditoria -> "Buscar consulta a auditar"
            else -> "Buscar consulta, categoría o creador"
        }

        llTabEncuestas.visibility = if (itemId == R.id.nav_encuestas) View.VISIBLE else View.GONE
        llTabEstudiantes.visibility = if (itemId == R.id.nav_estudiantes) View.VISIBLE else View.GONE
        llTabAuditoria.visibility = if (itemId == R.id.nav_auditoria) View.VISIBLE else View.GONE

        if (itemId == R.id.nav_encuestas) {
            fabNuevaEncuesta.extend()
            fabNuevaEncuesta.show()
        } else {
            fabNuevaEncuesta.hide()
        }
    }

    private fun observarEstado() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> renderizarEstado(state) }
            }
        }
    }

    private fun renderizarEstado(state: AdminDashboardUiState) {
        if (isFinishing || isDestroyed) return
        ultimoEstado = state
        pbCargaDashboard.visibility = if (state.cargando) View.VISIBLE else View.GONE
        if (!state.cargando) swipeRefreshAdmin.isRefreshing = false

        tvKpiEncuestas.text = state.kpis.totalEncuestas.toString()
        tvKpiActivas.text = state.kpis.encuestasActivas.toString()
        tvKpiVotos.text = state.kpis.totalVotos.toString()
        tvKpiEstudiantes.text = state.kpis.totalEstudiantes.toString()

        if (switchSoloAdminsCrean.isChecked != state.soloAdminsCreanEncuestas) {
            actualizandoSwitchConfig = true
            switchSoloAdminsCrean.isChecked = state.soloAdminsCreanEncuestas
            actualizandoSwitchConfig = false
        }

        val pendientes = state.reportesPendientes.size
        cardReportesSuplantacion.visibility = if (pendientes > 0) View.VISIBLE else View.GONE
        tvReportesSuplantacion.text =
            resources.getQuantityString(R.plurals.admin_reportes_banner, pendientes, pendientes)

        val error = state.error
        if (error != null && error != ultimoErrorMostrado) {
            ultimoErrorMostrado = error
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        }

        renderizarContenidoSegunTab()
    }

    private fun renderizarContenidoSegunTab() {
        when (tabActual) {
            R.id.nav_encuestas -> renderizarEncuestas()
            R.id.nav_estudiantes -> renderizarEstudiantes()
            R.id.nav_auditoria -> renderizarAuditoriaGlobal()
        }
    }

    private fun renderizarEncuestas() {
        val filtradas = ultimoEstado.encuestasFiltradas

        llListaEncuestasAdmin.removeAllViews()
        if (filtradas.isEmpty()) {
            tvEmptyEncuestas.visibility = View.VISIBLE
            return
        }
        tvEmptyEncuestas.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        for (enc in filtradas) {
            val card = inflater.inflate(R.layout.item_admin_encuesta, llListaEncuestasAdmin, false)

            val tvCategoria = card.findViewById<TextView>(R.id.tvEncuestaCategoria)
            val tvRestriccion = card.findViewById<TextView>(R.id.tvEncuestaRestriccion)
            val tvEstado = card.findViewById<TextView>(R.id.tvEncuestaEstado)
            val tvTitulo = card.findViewById<TextView>(R.id.tvEncuestaTitulo)
            val tvDescripcion = card.findViewById<TextView>(R.id.tvEncuestaDescripcion)
            val tvCreador = card.findViewById<TextView>(R.id.tvEncuestaCreador)
            val tvMetrics = card.findViewById<TextView>(R.id.tvEncuestaMetrics)

            val btnEditar = card.findViewById<MaterialButton>(R.id.btnEncuestaEditar)
            val btnAuditoria = card.findViewById<MaterialButton>(R.id.btnEncuestaAuditoria)
            val btnMas = card.findViewById<MaterialButton>(R.id.btnEncuestaMas)

            tvCategoria.text = enc.categoria.ifBlank { "General" }
            tvRestriccion.text = enc.etiquetaRestriccion()
            tvTitulo.text = enc.titulo
            tvDescripcion.text = enc.descripcion.ifBlank { "Sin descripción registrada." }
            val creador = enc.creadorNombre.ifBlank { "Administrador" }
            val fecha = enc.fechaCreacion.ifBlank { "Sin fecha" }
            tvCreador.text = "Creador: $creador • $fecha"
            val textoPreguntas = if (enc.totalPreguntas == 1) "1 pregunta" else "${enc.totalPreguntas} preguntas"
            val textoVotos = if (enc.totalVotos == 1) "1 voto" else "${enc.totalVotos} votos"
            tvMetrics.text = "$textoPreguntas · $textoVotos"

            if (enc.activa) {
                tvEstado.text = "Activa"
                tvEstado.setBackgroundResource(R.drawable.bg_badge_active)
                tvEstado.setTextColor(ContextCompat.getColor(this, R.color.success))
            } else {
                tvEstado.text = "Cerrada"
                tvEstado.setBackgroundResource(R.drawable.bg_badge_closed)
                tvEstado.setTextColor(ContextCompat.getColor(this, R.color.danger))
            }

            btnEditar.setOnClickListener {
                startActivity(
                    Intent(this, AdminEditarEncuestaActivity::class.java).apply {
                        putExtra(EXTRA_ENCUESTA_ID, enc.id)
                    }
                )
            }

            btnAuditoria.setOnClickListener {
                abrirAuditoria(enc.id)
            }

            btnMas.setOnClickListener { v ->
                val popup = PopupMenu(this, v)
                popup.menu.add(
                    0,
                    MENU_ENCUESTA_CAMBIAR_ESTADO,
                    1,
                    if (enc.activa) "Cerrar consulta" else "Activar consulta"
                )
                popup.menu.add(0, MENU_ENCUESTA_REINICIAR_VOTOS, 2, "Reiniciar votos")
                val tituloEliminar = SpannableString("Eliminar consulta").apply {
                    setSpan(
                        ForegroundColorSpan(ContextCompat.getColor(this@AdminDashboardActivity, R.color.danger)),
                        0,
                        length,
                        0
                    )
                }
                popup.menu.add(0, MENU_ENCUESTA_ELIMINAR, 3, tituloEliminar)
                popup.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        MENU_ENCUESTA_CAMBIAR_ESTADO -> cambiarEstadoEncuesta(enc)
                        MENU_ENCUESTA_REINICIAR_VOTOS -> confirmarReiniciarVotos(enc)
                        MENU_ENCUESTA_ELIMINAR -> confirmarEliminarEncuesta(enc)
                    }
                    true
                }
                popup.show()
            }

            llListaEncuestasAdmin.addView(card)
        }
    }

    private fun cambiarEstadoEncuesta(enc: Encuesta) {
        if (enc.activa) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Cerrar consulta")
                .setMessage("«${enc.titulo}» dejará de recibir votos. Podrás reactivarla cuando quieras.")
                .setPositiveButton("Cerrar") { _, _ -> ejecutarCambioEstadoEncuesta(enc) }
                .setNegativeButton("Cancelar", null)
                .show()
        } else {
            ejecutarCambioEstadoEncuesta(enc)
        }
    }

    private fun ejecutarCambioEstadoEncuesta(enc: Encuesta) {
        val nuevoEstado = !enc.activa
        pbCargaDashboard.visibility = View.VISIBLE
        viewModel.cambiarEstado(enc.id, nuevoEstado) { ok, err ->
            if (isFinishing || isDestroyed) return@cambiarEstado
            if (ok) {
                Toast.makeText(
                    this,
                    if (nuevoEstado) "Encuesta activada." else "Encuesta cerrada.",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                pbCargaDashboard.visibility = View.GONE
                Toast.makeText(this, err ?: "No se pudo cambiar estado.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmarReiniciarVotos(enc: Encuesta) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Reiniciar Votos")
            .setMessage("¿Seguro que deseas eliminar los ${enc.totalVotos} votos de «${enc.titulo}» y poner sus contadores en 0?")
            .setPositiveButton("Reiniciar") { _, _ ->
                pbCargaDashboard.visibility = View.VISIBLE
                viewModel.reiniciarVotos(enc.id) { ok, err ->
                    if (isFinishing || isDestroyed) return@reiniciarVotos
                    if (ok) {
                        Toast.makeText(this, "Votos reiniciados en 0.", Toast.LENGTH_SHORT).show()
                    } else {
                        pbCargaDashboard.visibility = View.GONE
                        Toast.makeText(this, err ?: "Error al reiniciar votos.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmarEliminarEncuesta(enc: Encuesta) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Eliminar Encuesta")
            .setMessage("Esta acción eliminará permanentemente «${enc.titulo}» y toda su subcolección de votos. ¿Continuar?")
            .setPositiveButton("Eliminar") { _, _ ->
                pbCargaDashboard.visibility = View.VISIBLE
                viewModel.eliminarEncuesta(enc.id) { ok, err ->
                    if (isFinishing || isDestroyed) return@eliminarEncuesta
                    if (ok) {
                        Toast.makeText(this, "Encuesta eliminada.", Toast.LENGTH_SHORT).show()
                    } else {
                        pbCargaDashboard.visibility = View.GONE
                        Toast.makeText(this, err ?: "Error al eliminar encuesta.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun renderizarEstudiantes() {
        val filtrados = ultimoEstado.estudiantesFiltrados
        val total = ultimoEstado.estudiantes.size

        tvResumenEstudiantes.text = if (filtrados.size == total) {
            if (total == 1) "1 estudiante registrado" else "$total estudiantes registrados"
        } else {
            "${filtrados.size} de $total estudiantes"
        }

        llListaEstudiantesAdmin.removeAllViews()
        if (filtrados.isEmpty()) {
            tvEmptyEstudiantes.visibility = View.VISIBLE
            return
        }
        tvEmptyEstudiantes.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        for (est in filtrados) {
            val card = inflater.inflate(R.layout.item_admin_estudiante, llListaEstudiantesAdmin, false)

            val tvNombre = card.findViewById<TextView>(R.id.tvEstNombre)
            val tvCodigo = card.findViewById<TextView>(R.id.tvEstCodigo)
            val tvCarrera = card.findViewById<TextView>(R.id.tvEstCarrera)
            val tvEmail = card.findViewById<TextView>(R.id.tvEstEmail)
            val tvUid = card.findViewById<TextView>(R.id.tvEstUid)

            val btnCopiarCodigo = card.findViewById<MaterialButton>(R.id.btnEstCopiarCodigo)
            val btnCopiarUid = card.findViewById<MaterialButton>(R.id.btnEstCopiarUid)
            val btnEditar = card.findViewById<MaterialButton>(R.id.btnEstEditar)
            val btnEliminar = card.findViewById<MaterialButton>(R.id.btnEstEliminar)

            tvNombre.text = if (est.nombre.isBlank()) "Sin nombre registrado" else formatoTitulo(est.nombre)
            val codigo = est.codigoUniversitario.trim()
            tvCodigo.text = codigo.ifBlank { "SIN CÓDIGO" }
            tvCarrera.text = est.carrera.ifBlank { "Escuela Profesional no especificada" }
            tvEmail.text = est.email.ifBlank { "Sin correo electrónico" }
            tvUid.text = "UID: ${est.uid}"

            btnCopiarCodigo.isEnabled = codigo.isNotBlank()
            btnCopiarCodigo.setOnClickListener {
                copiarTexto("Código Universitario", codigo, "Código $codigo copiado.")
            }

            btnCopiarUid.setOnClickListener {
                copiarTexto("UID Estudiante", est.uid, "UID copiado al portapapeles.")
            }

            btnEditar.setOnClickListener {
                mostrarDialogoEditarEstudiante(est)
            }

            btnEliminar.setOnClickListener {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Eliminar Perfil de Estudiante")
                    .setMessage("¿Eliminar el documento users/${est.uid} (${est.nombre.ifBlank { est.email }}) de Firestore?")
                    .setPositiveButton("Eliminar") { _, _ ->
                        pbCargaDashboard.visibility = View.VISIBLE
                        AdminRepository.eliminarPerfilEstudiante(est.uid) { ok, err ->
                            if (isFinishing || isDestroyed) return@eliminarPerfilEstudiante
                            if (ok) {
                                Toast.makeText(this, "Perfil eliminado.", Toast.LENGTH_SHORT).show()
                                viewModel.cargar()
                            } else {
                                pbCargaDashboard.visibility = View.GONE
                                Toast.makeText(this, err ?: "No se pudo eliminar perfil.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }

            llListaEstudiantesAdmin.addView(card)
        }
    }

    private fun formatoTitulo(s: String): String {
        val conectores = setOf("de", "del", "la", "las", "los", "y")
        return s.lowercase(Locale("es"))
            .split(" ")
            .mapIndexed { index, palabra ->
                when {
                    palabra.isEmpty() -> palabra
                    index > 0 && palabra in conectores -> palabra
                    else -> palabra.replaceFirstChar { caracter ->
                        if (caracter.isLowerCase()) caracter.titlecase(Locale("es")) else caracter.toString()
                    }
                }
            }
            .joinToString(" ")
    }

    private fun mostrarDialogoEditarEstudiante(est: UsuarioPerfil) {
        val vista = LayoutInflater.from(this).inflate(R.layout.dialog_editar_estudiante, null)
        val tilNombre = vista.findViewById<TextInputLayout>(R.id.tilEditEstNombre)
        val etNombre = vista.findViewById<TextInputEditText>(R.id.etEditEstNombre)
        val etCodigo = vista.findViewById<TextInputEditText>(R.id.etEditEstCodigo)
        val spCarrera = vista.findViewById<Spinner>(R.id.spEditEstCarrera)

        val opcionesCarreras = listOf("Sin especificar") + CatalogoUnamad.CARRERAS_UNAMAD
        spCarrera.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            opcionesCarreras
        )

        etNombre.setText(est.nombre)
        etCodigo.setText(est.codigoUniversitario)
        val idxCarrera = opcionesCarreras.indexOfFirst {
            it.equals(est.carrera, ignoreCase = true)
        }
        spCarrera.setSelection(if (idxCarrera >= 0) idxCarrera else 0)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Editar Perfil Estudiantil")
            .setView(vista)
            .setPositiveButton("Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            val btnGuardar = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            btnGuardar.setOnClickListener {
                val nombre = etNombre.text?.toString()?.trim().orEmpty()
                val codigo = etCodigo.text?.toString()?.trim()?.uppercase().orEmpty()
                val carreraSel = spCarrera.selectedItem?.toString().orEmpty()
                val carreraFinal = if (carreraSel == "Sin especificar") "" else carreraSel

                if (nombre.length < 2) {
                    tilNombre.error = "Ingresa el nombre completo"
                    return@setOnClickListener
                }
                tilNombre.error = null
                btnGuardar.isEnabled = false
                btnGuardar.text = "Guardando..."

                AdminRepository.actualizarPerfilEstudiante(
                    uid = est.uid,
                    nombre = nombre,
                    codigo = codigo,
                    carrera = carreraFinal
                ) { ok, err ->
                    if (isFinishing || isDestroyed) return@actualizarPerfilEstudiante
                    if (ok) {
                        dialog.dismiss()
                        Toast.makeText(this, "Perfil actualizado.", Toast.LENGTH_SHORT).show()
                        viewModel.cargar()
                    } else {
                        btnGuardar.isEnabled = true
                        btnGuardar.text = "Guardar"
                        Toast.makeText(this, err ?: "Error al actualizar perfil.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------------
    // Reportes de suplantación
    // ------------------------------------------------------------------

    private fun mostrarListaReportes() {
        val reportes = ultimoEstado.reportesPendientes
        if (reportes.isEmpty()) return
        if (reportes.size == 1) {
            mostrarDetalleReporte(reportes.first())
            return
        }
        val items = reportes.map {
            getString(R.string.admin_reporte_item, it.codigo, it.nombre.ifBlank { it.email })
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.admin_reportes_titulo)
            .setItems(items) { _, which -> mostrarDetalleReporte(reportes[which]) }
            .setNegativeButton(R.string.admin_reporte_btn_cerrar, null)
            .show()
    }

    private fun mostrarDetalleReporte(reporte: ReporteSuplantacion) {
        pbCargaDashboard.visibility = View.VISIBLE
        AdminRepository.obtenerTitularCodigo(reporte.codigo) { titular, _ ->
            if (isFinishing || isDestroyed) return@obtenerTitularCodigo
            pbCargaDashboard.visibility = View.GONE
            val sinDato = getString(R.string.admin_reporte_sin_dato)
            val mensaje = getString(
                R.string.admin_reporte_detalle,
                reporte.codigo,
                reporte.nombre.ifBlank { sinDato },
                reporte.email.ifBlank { sinDato },
                reporte.carrera.ifBlank { sinDato },
                titular?.let { it.nombre.ifBlank { it.uid } } ?: getString(R.string.admin_reporte_sin_titular),
                titular?.email?.ifBlank { sinDato } ?: ""
            )
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.admin_reportes_titulo)
                .setMessage(mensaje)
                .setPositiveButton(R.string.admin_reporte_btn_transferir) { _, _ -> transferirCodigo(reporte) }
                .setNegativeButton(R.string.admin_reporte_btn_descartar) { _, _ -> descartarReporte(reporte) }
                .setNeutralButton(R.string.admin_reporte_btn_cerrar, null)
                .show()
        }
    }

    private fun transferirCodigo(reporte: ReporteSuplantacion) {
        pbCargaDashboard.visibility = View.VISIBLE
        AdminRepository.transferirCodigo(reporte) { ok, err ->
            if (isFinishing || isDestroyed) return@transferirCodigo
            pbCargaDashboard.visibility = View.GONE
            val texto = if (ok) {
                getString(R.string.admin_reporte_transferido, reporte.codigo, reporte.nombre.ifBlank { reporte.email })
            } else {
                getString(R.string.admin_reporte_error, err ?: "")
            }
            Toast.makeText(this, texto, Toast.LENGTH_LONG).show()
            if (ok) viewModel.cargar()
        }
    }

    private fun descartarReporte(reporte: ReporteSuplantacion) {
        AdminRepository.descartarReporte(reporte) { ok, err ->
            if (isFinishing || isDestroyed) return@descartarReporte
            val texto = if (ok) getString(R.string.admin_reporte_descartado) else getString(R.string.admin_reporte_error, err ?: "")
            Toast.makeText(this, texto, Toast.LENGTH_SHORT).show()
            if (ok) viewModel.cargar()
        }
    }

    private fun renderizarAuditoriaGlobal() {
        // 1. Resumen de estudiantes por carrera UNAMAD
        llResumenCarrerasAuditoria.removeAllViews()
        val conteoPorCarrera = linkedMapOf<String, Int>()
        for (carrera in CatalogoUnamad.CARRERAS_UNAMAD) {
            conteoPorCarrera[carrera] = 0
        }
        var sinCarrera = 0
        for (est in ultimoEstado.estudiantes) {
            val norm = CatalogoUnamad.normalizarCarrera(est.carrera)
            if (conteoPorCarrera.containsKey(norm)) {
                conteoPorCarrera[norm] = (conteoPorCarrera[norm] ?: 0) + 1
            } else {
                sinCarrera++
            }
        }

        for ((carrera, count) in conteoPorCarrera.entries.sortedByDescending { it.value }) {
            if (count == 0 && ultimoEstado.estudiantes.isNotEmpty()) continue
            agregarFilaResumenCarrera(carrera, count)
        }
        if (sinCarrera > 0 || ultimoEstado.estudiantes.isEmpty()) {
            agregarFilaResumenCarrera("Sin carrera asignada", sinCarrera)
        }

        // 2. Acceso directo de auditoría por encuesta
        val query = ultimoEstado.query
        val filtradas = ultimoEstado.encuestas.filter { enc ->
            query.isEmpty() ||
                enc.titulo.lowercase().contains(query) ||
                enc.categoria.lowercase().contains(query) ||
                enc.carreraRestringida.lowercase().contains(query)
        }

        llListaAuditoriaGlobal.removeAllViews()
        if (filtradas.isEmpty()) {
            tvEmptyAuditoria.visibility = View.VISIBLE
            return
        }
        tvEmptyAuditoria.visibility = View.GONE

        val padH = (14 * resources.displayMetrics.density).toInt()
        val padV = (12 * resources.displayMetrics.density).toInt()
        val marginB = (10 * resources.displayMetrics.density).toInt()

        for (enc in filtradas) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(padH, padV, padH, padV)
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = marginB
                }
                isClickable = true
                isFocusable = true

                val atributoRipple = TypedValue()
                this@AdminDashboardActivity.theme.resolveAttribute(
                    android.R.attr.selectableItemBackground,
                    atributoRipple,
                    true
                )
                foreground = ContextCompat.getDrawable(
                    this@AdminDashboardActivity,
                    atributoRipple.resourceId
                )
            }

            val textos = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginEnd = (10 * resources.displayMetrics.density).toInt()
                }
            }

            val fuenteSerif = ResourcesCompat.getFont(this@AdminDashboardActivity, R.font.votaapp_serif)
            val tvTit = TextView(this).apply {
                text = enc.titulo
                setTypeface(fuenteSerif, Typeface.BOLD)
                setTextSize(
                    TypedValue.COMPLEX_UNIT_PX,
                    resources.getDimension(R.dimen.texto_title_small)
                )
                setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_primary))
            }
            val estadoStr = if (enc.activa) "Activa" else "Cerrada"
            val tvSub = TextView(this).apply {
                text = "$estadoStr • ${enc.etiquetaRestriccion()} • ${enc.totalVotos} votos"
                setTextSize(
                    TypedValue.COMPLEX_UNIT_PX,
                    resources.getDimension(R.dimen.texto_label)
                )
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_secondary))
            }
            textos.addView(tvTit)
            textos.addView(tvSub)

            val iconoIr = ImageView(this).apply {
                setImageResource(R.drawable.ic_back)
                rotation = 180f
                imageTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_muted)
                )
                contentDescription = null
                layoutParams = LinearLayout.LayoutParams(
                    (20 * resources.displayMetrics.density).toInt(),
                    (20 * resources.displayMetrics.density).toInt()
                )
            }

            row.setOnClickListener { abrirAuditoria(enc.id) }
            row.addView(textos)
            row.addView(iconoIr)
            llListaAuditoriaGlobal.addView(row)
        }
    }

    private fun agregarFilaResumenCarrera(carrera: String, count: Int) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        val tvNombre = TextView(this).apply {
            text = carrera
            setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                resources.getDimension(R.dimen.texto_body_small)
            )
            setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvCount = TextView(this).apply {
            text = if (count == 1) "1 estudiante" else "$count estudiantes"
            setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                resources.getDimension(R.dimen.texto_body_small)
            )
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.admin_gold))
        }
        row.addView(tvNombre)
        row.addView(tvCount)
        llResumenCarrerasAuditoria.addView(row)
    }

    private fun abrirAuditoria(encuestaId: String) {
        startActivity(
            Intent(this, AdminAuditoriaActivity::class.java).apply {
                putExtra(EXTRA_ENCUESTA_ID, encuestaId)
            }
        )
    }

    private fun copiarTexto(etiqueta: String, valor: String, mensajeOk: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(etiqueta, valor))
        Toast.makeText(this, mensajeOk, Toast.LENGTH_SHORT).show()
    }

    private fun volverALogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    companion object {
        const val EXTRA_ENCUESTA_ID = "extra_encuesta_id"
        private const val KEY_TAB_ACTUAL = "key_tab_actual"
        private const val MENU_ENCUESTA_CAMBIAR_ESTADO = 1
        private const val MENU_ENCUESTA_REINICIAR_VOTOS = 2
        private const val MENU_ENCUESTA_ELIMINAR = 3
    }
}
