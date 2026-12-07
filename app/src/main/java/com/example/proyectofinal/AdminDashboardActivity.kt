package com.example.proyectofinal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class AdminDashboardActivity : AppCompatActivity() {

    private lateinit var swipeRefreshAdmin: SwipeRefreshLayout
    private lateinit var tvAdminSesion: TextView
    private lateinit var btnTemaAdmin: MaterialButton
    private lateinit var btnCerrarSesionAdmin: MaterialButton
    private lateinit var tvKpiEncuestas: TextView
    private lateinit var tvKpiActivas: TextView
    private lateinit var tvKpiVotos: TextView
    private lateinit var tvKpiEstudiantes: TextView
    private lateinit var pbCargaDashboard: LinearProgressIndicator
    private lateinit var etBuscarAdmin: TextInputEditText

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

    private var encuestasCargadas: List<Encuesta> = emptyList()
    private var estudiantesCargados: List<UsuarioPerfil> = emptyList()
    private var filtroEstadoEncuesta: FiltroEstado = FiltroEstado.TODAS
    private var tabActual: Int = R.id.nav_encuestas

    private enum class FiltroEstado { TODAS, ACTIVAS, CERRADAS }

    override fun onCreate(savedInstanceState: Bundle?) {
        aplicarTemaGuardado()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_admin_dashboard)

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
        cargarDatosDashboard()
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
        pbCargaDashboard = findViewById(R.id.pbCargaDashboard)
        etBuscarAdmin = findViewById(R.id.etBuscarAdmin)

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

        swipeRefreshAdmin.setColorSchemeResources(R.color.accent, R.color.admin_gold)

        val nombre = AdminRepository.currentDisplayName()
        val email = AdminRepository.currentEmail()
        tvAdminSesion.text = if (email.isNotBlank()) "$nombre • $email" else nombre

        val oscuro = esModoOscuroActivo()
        btnTemaAdmin.icon = ContextCompat.getDrawable(
            this,
            if (oscuro) R.drawable.ic_theme_light else R.drawable.ic_theme_dark
        )
    }

    private fun configurarEventos() {
        swipeRefreshAdmin.setOnRefreshListener { cargarDatosDashboard() }

        btnTemaAdmin.setOnClickListener {
            alternarModoOscuro()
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
            renderizarContenidoSegunTab()
        }

        cgFiltroEncuestasAdmin.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: R.id.chipEncuestasTodas
            filtroEstadoEncuesta = when (checkedId) {
                R.id.chipEncuestasActivas -> FiltroEstado.ACTIVAS
                R.id.chipEncuestasCerradas -> FiltroEstado.CERRADAS
                else -> FiltroEstado.TODAS
            }
            renderizarEncuestas()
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
    }

    private fun actualizarTabVisible(itemId: Int) {
        llTabEncuestas.visibility = if (itemId == R.id.nav_encuestas) View.VISIBLE else View.GONE
        llTabEstudiantes.visibility = if (itemId == R.id.nav_estudiantes) View.VISIBLE else View.GONE
        llTabAuditoria.visibility = if (itemId == R.id.nav_auditoria) View.VISIBLE else View.GONE

        if (itemId == R.id.nav_encuestas) {
            fabNuevaEncuesta.show()
        } else {
            fabNuevaEncuesta.hide()
        }
    }

    private fun cargarDatosDashboard() {
        if (!swipeRefreshAdmin.isRefreshing) {
            pbCargaDashboard.visibility = View.VISIBLE
        }
        AdminRepository.cargarDashboardAdmin { data, error ->
            if (isFinishing || isDestroyed) return@cargarDashboardAdmin
            pbCargaDashboard.visibility = View.GONE
            swipeRefreshAdmin.isRefreshing = false

            if (error != null || data == null) {
                Toast.makeText(
                    this,
                    error ?: "No se pudieron cargar los datos del panel.",
                    Toast.LENGTH_LONG
                ).show()
                return@cargarDashboardAdmin
            }

            encuestasCargadas = data.encuestas
            estudiantesCargados = data.estudiantes

            tvKpiEncuestas.text = data.kpis.totalEncuestas.toString()
            tvKpiActivas.text = data.kpis.encuestasActivas.toString()
            tvKpiVotos.text = data.kpis.totalVotos.toString()
            tvKpiEstudiantes.text = data.kpis.totalEstudiantes.toString()

            renderizarContenidoSegunTab()
        }
    }

    private fun renderizarContenidoSegunTab() {
        when (tabActual) {
            R.id.nav_encuestas -> renderizarEncuestas()
            R.id.nav_estudiantes -> renderizarEstudiantes()
            R.id.nav_auditoria -> renderizarAuditoriaGlobal()
        }
    }

    private fun renderizarEncuestas() {
        val query = etBuscarAdmin.text?.toString()?.trim()?.lowercase().orEmpty()
        val filtradas = encuestasCargadas.filter { enc ->
            val pasaEstado = when (filtroEstadoEncuesta) {
                FiltroEstado.TODAS -> true
                FiltroEstado.ACTIVAS -> enc.activa
                FiltroEstado.CERRADAS -> !enc.activa
            }
            val pasaTexto = query.isEmpty() ||
                enc.titulo.lowercase().contains(query) ||
                enc.descripcion.lowercase().contains(query) ||
                enc.categoria.lowercase().contains(query) ||
                enc.creadorNombre.lowercase().contains(query) ||
                enc.carreraRestringida.lowercase().contains(query)
            pasaEstado && pasaTexto
        }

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

            val btnToggle = card.findViewById<MaterialButton>(R.id.btnEncuestaToggle)
            val btnEditar = card.findViewById<MaterialButton>(R.id.btnEncuestaEditar)
            val btnAuditoria = card.findViewById<MaterialButton>(R.id.btnEncuestaAuditoria)
            val btnReiniciar = card.findViewById<MaterialButton>(R.id.btnEncuestaReiniciar)
            val btnEliminar = card.findViewById<MaterialButton>(R.id.btnEncuestaEliminar)

            tvCategoria.text = enc.categoria.ifBlank { "General" }
            tvRestriccion.text = enc.etiquetaRestriccion()
            tvTitulo.text = enc.titulo
            tvDescripcion.text = enc.descripcion.ifBlank { "Sin descripción registrada." }
            val creador = enc.creadorNombre.ifBlank { "Administrador" }
            val fecha = enc.fechaCreacion.ifBlank { "Sin fecha" }
            tvCreador.text = "Creador: $creador • $fecha"
            tvMetrics.text = "${enc.totalPreguntas} Preguntas  •  ${enc.totalVotos} Votos reales"

            if (enc.activa) {
                tvEstado.text = "Activa"
                tvEstado.setBackgroundResource(R.drawable.bg_badge_active)
                tvEstado.setTextColor(ContextCompat.getColor(this, R.color.success))
                btnToggle.text = "Cerrar"
            } else {
                tvEstado.text = "Cerrada"
                tvEstado.setBackgroundResource(R.drawable.bg_badge_closed)
                tvEstado.setTextColor(ContextCompat.getColor(this, R.color.danger))
                btnToggle.text = "Activar"
            }

            btnToggle.setOnClickListener {
                val nuevoEstado = !enc.activa
                pbCargaDashboard.visibility = View.VISIBLE
                AdminRepository.cambiarEstadoEncuesta(enc.id, nuevoEstado) { ok, err ->
                    if (isFinishing || isDestroyed) return@cambiarEstadoEncuesta
                    if (ok) {
                        Toast.makeText(
                            this,
                            if (nuevoEstado) "Encuesta activada." else "Encuesta cerrada.",
                            Toast.LENGTH_SHORT
                        ).show()
                        cargarDatosDashboard()
                    } else {
                        pbCargaDashboard.visibility = View.GONE
                        Toast.makeText(this, err ?: "No se pudo cambiar estado.", Toast.LENGTH_LONG).show()
                    }
                }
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

            btnReiniciar.setOnClickListener {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Reiniciar Votos")
                    .setMessage("¿Seguro que deseas eliminar los ${enc.totalVotos} votos de «${enc.titulo}» y poner sus contadores en 0?")
                    .setPositiveButton("Reiniciar") { _, _ ->
                        pbCargaDashboard.visibility = View.VISIBLE
                        AdminRepository.reiniciarVotosEncuesta(enc.id) { ok, err ->
                            if (isFinishing || isDestroyed) return@reiniciarVotosEncuesta
                            if (ok) {
                                Toast.makeText(this, "Votos reiniciados en 0.", Toast.LENGTH_SHORT).show()
                                cargarDatosDashboard()
                            } else {
                                pbCargaDashboard.visibility = View.GONE
                                Toast.makeText(this, err ?: "Error al reiniciar votos.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }

            btnEliminar.setOnClickListener {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Eliminar Encuesta")
                    .setMessage("Esta acción eliminará permanentemente «${enc.titulo}» y toda su subcolección de votos. ¿Continuar?")
                    .setPositiveButton("Eliminar") { _, _ ->
                        pbCargaDashboard.visibility = View.VISIBLE
                        AdminRepository.eliminarEncuestaCompleta(enc.id) { ok, err ->
                            if (isFinishing || isDestroyed) return@eliminarEncuestaCompleta
                            if (ok) {
                                Toast.makeText(this, "Encuesta eliminada.", Toast.LENGTH_SHORT).show()
                                cargarDatosDashboard()
                            } else {
                                pbCargaDashboard.visibility = View.GONE
                                Toast.makeText(this, err ?: "Error al eliminar encuesta.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }

            llListaEncuestasAdmin.addView(card)
        }
    }

    private fun renderizarEstudiantes() {
        val query = etBuscarAdmin.text?.toString()?.trim()?.lowercase().orEmpty()
        val filtrados = estudiantesCargados.filter { est ->
            query.isEmpty() ||
                est.nombre.lowercase().contains(query) ||
                est.codigoUniversitario.lowercase().contains(query) ||
                est.carrera.lowercase().contains(query) ||
                est.email.lowercase().contains(query) ||
                est.uid.lowercase().contains(query)
        }

        tvResumenEstudiantes.text =
            "Mostrando ${filtrados.size} de ${estudiantesCargados.size} estudiantes en Firestore"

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

            tvNombre.text = est.nombre.ifBlank { "Sin nombre registrado" }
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
                                cargarDatosDashboard()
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
                        cargarDatosDashboard()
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

    private fun renderizarAuditoriaGlobal() {
        // 1. Resumen de estudiantes por carrera UNAMAD
        llResumenCarrerasAuditoria.removeAllViews()
        val conteoPorCarrera = linkedMapOf<String, Int>()
        for (carrera in CatalogoUnamad.CARRERAS_UNAMAD) {
            conteoPorCarrera[carrera] = 0
        }
        var sinCarrera = 0
        for (est in estudiantesCargados) {
            val norm = CatalogoUnamad.normalizarCarrera(est.carrera)
            if (conteoPorCarrera.containsKey(norm)) {
                conteoPorCarrera[norm] = (conteoPorCarrera[norm] ?: 0) + 1
            } else {
                sinCarrera++
            }
        }

        for ((carrera, count) in conteoPorCarrera.entries.sortedByDescending { it.value }) {
            if (count == 0 && estudiantesCargados.isNotEmpty()) continue
            agregarFilaResumenCarrera(carrera, count)
        }
        if (sinCarrera > 0 || estudiantesCargados.isEmpty()) {
            agregarFilaResumenCarrera("Sin carrera asignada", sinCarrera)
        }

        // 2. Acceso directo de auditoría por encuesta
        val query = etBuscarAdmin.text?.toString()?.trim()?.lowercase().orEmpty()
        val filtradas = encuestasCargadas.filter { enc ->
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

            val tvTit = TextView(this).apply {
                text = enc.titulo
                textSize = 15f
                typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_primary))
            }
            val estadoStr = if (enc.activa) "Activa" else "Cerrada"
            val tvSub = TextView(this).apply {
                text = "$estadoStr • ${enc.etiquetaRestriccion()} • ${enc.totalVotos} votos"
                textSize = 12f
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_secondary))
            }
            textos.addView(tvTit)
            textos.addView(tvSub)

            val btnIr = MaterialButton(this).apply {
                text = "Auditar"
                textSize = 12f
                minHeight = (48 * resources.displayMetrics.density).toInt()
                cornerRadius = (10 * resources.displayMetrics.density).toInt()
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this@AdminDashboardActivity, R.color.primary)
                )
                setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.on_primary))
                setOnClickListener { abrirAuditoria(enc.id) }
            }

            row.setOnClickListener { abrirAuditoria(enc.id) }
            row.addView(textos)
            row.addView(btnIr)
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
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@AdminDashboardActivity, R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvCount = TextView(this).apply {
            text = "$count est."
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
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
    }
}
