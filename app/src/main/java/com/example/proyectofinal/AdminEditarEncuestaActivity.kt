package com.example.proyectofinal

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.app.TimePickerDialog
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class AdminEditarEncuestaActivity : AppCompatActivity() {

    private lateinit var btnBackEditar: ImageButton
    private lateinit var tvTituloEditor: TextView
    private lateinit var pbCargaEditor: LinearProgressIndicator

    private lateinit var tilEditTitulo: TextInputLayout
    private lateinit var etEditTitulo: TextInputEditText
    private lateinit var tilEditDescripcion: TextInputLayout
    private lateinit var etEditDescripcion: TextInputEditText
    private lateinit var cgEditCategoria: ChipGroup
    private lateinit var spEditCarrera: Spinner
    private lateinit var tvEditContadorCodigos: TextView
    private lateinit var etEditCodigos: TextInputEditText
    private lateinit var btnPegarCodigos: MaterialButton
    private lateinit var btnLimpiarCodigos: MaterialButton
    private lateinit var swEditActiva: MaterialSwitch
    private lateinit var btnEditFechaInicio: MaterialButton
    private lateinit var btnEditFechaCierre: MaterialButton
    private lateinit var tvEditVentanaResumen: TextView
    private lateinit var btnEditLimpiarVentana: MaterialButton

    private lateinit var tvTituloFormPreguntaAdmin: TextView
    private lateinit var tvAvisoPreguntasBloqueadas: TextView
    private lateinit var tilPreguntaTextoAdmin: TextInputLayout
    private lateinit var etPreguntaTextoAdmin: TextInputEditText
    private lateinit var rgPreguntaTipoAdmin: RadioGroup
    private lateinit var rbPreguntaUnica: RadioButton
    private lateinit var rbPreguntaMultiple: RadioButton
    private lateinit var llContenedorAlternativasAdmin: LinearLayout
    private lateinit var btnAgregarAlternativaAdmin: MaterialButton
    private lateinit var btnCancelarEdicionPregunta: MaterialButton
    private lateinit var btnGuardarPreguntaEnLista: MaterialButton

    private lateinit var tvResumenPreguntasAdmin: TextView
    private lateinit var tvSinPreguntasAdmin: TextView
    private lateinit var llListaPreguntasAdmin: LinearLayout
    private lateinit var btnGuardarEncuestaCompleta: MaterialButton

    private var encuestaId: String? = null
    private var fechaInicioMs: Long? = null
    private var fechaCierreMs: Long? = null
    private val preguntasEnEdicion = mutableListOf<Pregunta>()
    private var indicePreguntaEditando: Int = -1
    private var preguntaIdEditando: String? = null
    private var alternativasExistentesEditando: List<Alternativa> = emptyList()
    private var preguntasBloqueadas: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        aplicarTemaGuardado()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_admin_editar_encuesta)

        configurarEdgeToEdgeConHeader(
            findViewById(R.id.scrollAdminEditarEncuesta),
            findViewById(R.id.topBar)
        )

        encuestaId = intent.getStringExtra(AdminDashboardActivity.EXTRA_ENCUESTA_ID)
            ?.takeIf { it.isNotBlank() }

        vincularVistas()
        configurarEventos()
        inicializarAlternativasVacias()
        actualizarResumenVentana()

        val id = encuestaId
        if (id != null) {
            tvTituloEditor.text = "Editar Encuesta"
            cargarEncuestaExistente(id)
        } else {
            tvTituloEditor.text = "Nueva Encuesta"
            renderizarPreguntas()
        }
    }

    private fun vincularVistas() {
        btnBackEditar = findViewById(R.id.btnBackEditar)
        tvTituloEditor = findViewById(R.id.tvTituloEditor)
        pbCargaEditor = findViewById(R.id.pbCargaEditor)

        tilEditTitulo = findViewById(R.id.tilEditTitulo)
        etEditTitulo = findViewById(R.id.etEditTitulo)
        tilEditDescripcion = findViewById(R.id.tilEditDescripcion)
        etEditDescripcion = findViewById(R.id.etEditDescripcion)
        cgEditCategoria = findViewById(R.id.cgEditCategoria)
        spEditCarrera = findViewById(R.id.spEditCarrera)
        tvEditContadorCodigos = findViewById(R.id.tvEditContadorCodigos)
        etEditCodigos = findViewById(R.id.etEditCodigos)
        btnPegarCodigos = findViewById(R.id.btnPegarCodigos)
        btnLimpiarCodigos = findViewById(R.id.btnLimpiarCodigos)
        swEditActiva = findViewById(R.id.swEditActiva)
        btnEditFechaInicio = findViewById(R.id.btnEditFechaInicio)
        btnEditFechaCierre = findViewById(R.id.btnEditFechaCierre)
        tvEditVentanaResumen = findViewById(R.id.tvEditVentanaResumen)
        btnEditLimpiarVentana = findViewById(R.id.btnEditLimpiarVentana)

        tvTituloFormPreguntaAdmin = findViewById(R.id.tvTituloFormPreguntaAdmin)
        tvAvisoPreguntasBloqueadas = findViewById(R.id.tvAvisoPreguntasBloqueadas)
        tilPreguntaTextoAdmin = findViewById(R.id.tilPreguntaTextoAdmin)
        etPreguntaTextoAdmin = findViewById(R.id.etPreguntaTextoAdmin)
        rgPreguntaTipoAdmin = findViewById(R.id.rgPreguntaTipoAdmin)
        rbPreguntaUnica = findViewById(R.id.rbPreguntaUnica)
        rbPreguntaMultiple = findViewById(R.id.rbPreguntaMultiple)
        llContenedorAlternativasAdmin = findViewById(R.id.llContenedorAlternativasAdmin)
        btnAgregarAlternativaAdmin = findViewById(R.id.btnAgregarAlternativaAdmin)
        btnCancelarEdicionPregunta = findViewById(R.id.btnCancelarEdicionPregunta)
        btnGuardarPreguntaEnLista = findViewById(R.id.btnGuardarPreguntaEnLista)

        tvResumenPreguntasAdmin = findViewById(R.id.tvResumenPreguntasAdmin)
        tvSinPreguntasAdmin = findViewById(R.id.tvSinPreguntasAdmin)
        llListaPreguntasAdmin = findViewById(R.id.llListaPreguntasAdmin)
        btnGuardarEncuestaCompleta = findViewById(R.id.btnGuardarEncuestaCompleta)

        spEditCarrera.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            CatalogoUnamad.OPCIONES_FILTRO_CARRERA
        )
    }

    private fun configurarEventos() {
        btnBackEditar.setOnClickListener { finish() }

        etEditCodigos.doAfterTextChanged { texto ->
            val codigos = CatalogoUnamad.extraerCodigosDesdeTexto(texto?.toString().orEmpty())
            tvEditContadorCodigos.text = if (codigos.isEmpty()) {
                "Abierta a todos"
            } else {
                "${codigos.size} códigos detectados"
            }
        }

        btnPegarCodigos.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (clipText.isBlank()) {
                Toast.makeText(this, "El portapapeles está vacío.", Toast.LENGTH_SHORT).show()
            } else {
                val actual = etEditCodigos.text?.toString().orEmpty()
                val combinado = if (actual.isBlank()) clipText else "$actual\n$clipText"
                etEditCodigos.setText(combinado)
            }
        }

        btnLimpiarCodigos.setOnClickListener {
            etEditCodigos.setText("")
        }

        btnAgregarAlternativaAdmin.setOnClickListener {
            agregarFilaAlternativa("")
        }

        btnCancelarEdicionPregunta.setOnClickListener {
            limpiarFormularioPregunta()
        }

        btnGuardarPreguntaEnLista.setOnClickListener {
            confirmarPreguntaEnLista()
        }

        btnGuardarEncuestaCompleta.setOnClickListener {
            guardarEncuestaCompleta()
        }

        btnEditFechaInicio.setOnClickListener {
            elegirFechaHora(fechaInicioMs) { fechaInicioMs = it; actualizarResumenVentana() }
        }
        btnEditFechaCierre.setOnClickListener {
            elegirFechaHora(fechaCierreMs) { fechaCierreMs = it; actualizarResumenVentana() }
        }
        btnEditLimpiarVentana.setOnClickListener {
            fechaInicioMs = null
            fechaCierreMs = null
            actualizarResumenVentana()
        }
    }

    private fun cargarEncuestaExistente(id: String) {
        pbCargaEditor.visibility = View.VISIBLE
        AdminRepository.obtenerEncuestaPorId(id) { enc, error ->
            if (isFinishing || isDestroyed) return@obtenerEncuestaPorId
            pbCargaEditor.visibility = View.GONE

            if (error != null || enc == null) {
                Toast.makeText(this, error ?: "No se encontró la encuesta.", Toast.LENGTH_LONG).show()
                finish()
                return@obtenerEncuestaPorId
            }

            etEditTitulo.setText(enc.titulo)
            etEditDescripcion.setText(enc.descripcion)
            swEditActiva.isChecked = enc.activa
            etEditCodigos.setText(enc.codigosPermitidos)
            fechaInicioMs = enc.fechaInicio
            fechaCierreMs = enc.fechaCierre
            actualizarResumenVentana()

            val chipId = when (enc.categoria) {
                "Académica" -> R.id.chipEditAcademica
                "Satisfacción" -> R.id.chipEditSatisfaccion
                "Votación" -> R.id.chipEditVotacion
                else -> R.id.chipEditGeneral
            }
            cgEditCategoria.check(chipId)

            val idxCarrera = if (enc.carreraRestringida == "TODAS" || enc.carreraRestringida.isBlank()) {
                0
            } else {
                CatalogoUnamad.OPCIONES_FILTRO_CARRERA.indexOfFirst {
                    it.equals(enc.carreraRestringida, ignoreCase = true)
                }.takeIf { it >= 0 } ?: 0
            }
            spEditCarrera.setSelection(idxCarrera)

            preguntasEnEdicion.clear()
            preguntasEnEdicion.addAll(enc.preguntas)
            aplicarBloqueoPreguntas(enc.totalVotos > 0)
        }
    }

    /**
     * Con votos registrados, las reglas de Firestore bloquean las preguntas:
     * se deshabilitan sus campos y botones y se muestra un aviso al administrador.
     */
    private fun aplicarBloqueoPreguntas(bloqueado: Boolean) {
        preguntasBloqueadas = bloqueado
        tvAvisoPreguntasBloqueadas.visibility = if (bloqueado) View.VISIBLE else View.GONE

        etPreguntaTextoAdmin.isEnabled = !bloqueado
        rbPreguntaUnica.isEnabled = !bloqueado
        rbPreguntaMultiple.isEnabled = !bloqueado
        btnAgregarAlternativaAdmin.isEnabled = !bloqueado
        btnGuardarPreguntaEnLista.isEnabled = !bloqueado
        if (bloqueado) {
            btnCancelarEdicionPregunta.visibility = View.GONE
        }
        for (i in 0 until llContenedorAlternativasAdmin.childCount) {
            val fila = llContenedorAlternativasAdmin.getChildAt(i)
            fila.findViewById<TextInputEditText>(R.id.etAdminAltItem)?.isEnabled = !bloqueado
        }
        actualizarVisibilidadBotonesEliminarAlt()
        renderizarPreguntas()
    }

    private fun inicializarAlternativasVacias() {
        llContenedorAlternativasAdmin.removeAllViews()
        agregarFilaAlternativa("")
        agregarFilaAlternativa("")
    }

    private fun agregarFilaAlternativa(textoInicial: String) {
        val fila = LayoutInflater.from(this)
            .inflate(R.layout.item_admin_alternativa_input, llContenedorAlternativasAdmin, false)
        val etAlt = fila.findViewById<TextInputEditText>(R.id.etAdminAltItem)
        val btnQuitar = fila.findViewById<ImageButton>(R.id.btnAdminAltEliminar)

        etAlt.setText(textoInicial)
        etAlt.isEnabled = !preguntasBloqueadas
        btnQuitar.setOnClickListener {
            llContenedorAlternativasAdmin.removeView(fila)
            actualizarVisibilidadBotonesEliminarAlt()
        }

        llContenedorAlternativasAdmin.addView(fila)
        actualizarVisibilidadBotonesEliminarAlt()
    }

    private fun actualizarVisibilidadBotonesEliminarAlt() {
        val total = llContenedorAlternativasAdmin.childCount
        for (i in 0 until total) {
            val child = llContenedorAlternativasAdmin.getChildAt(i)
            val til = child.findViewById<TextInputLayout>(R.id.tilAdminAltItem)
            val btnQuitar = child.findViewById<ImageButton>(R.id.btnAdminAltEliminar)
            til.hint = "Alternativa ${i + 1}"
            btnQuitar.visibility = if (!preguntasBloqueadas && total > 2) View.VISIBLE else View.GONE
        }
    }

    private fun confirmarPreguntaEnLista() {
        tilPreguntaTextoAdmin.error = null
        val enunciado = etPreguntaTextoAdmin.text?.toString()?.trim().orEmpty()
        if (enunciado.isEmpty()) {
            tilPreguntaTextoAdmin.error = "Escribe el enunciado de la pregunta"
            etPreguntaTextoAdmin.requestFocus()
            return
        }

        val textosAlt = mutableListOf<String>()
        for (i in 0 until llContenedorAlternativasAdmin.childCount) {
            val fila = llContenedorAlternativasAdmin.getChildAt(i)
            val texto = fila.findViewById<TextInputEditText>(R.id.etAdminAltItem)
                .text?.toString()?.trim().orEmpty()
            if (texto.isNotEmpty()) {
                textosAlt.add(texto)
            }
        }

        if (textosAlt.size < 2) {
            Toast.makeText(this, "Ingresa al menos 2 alternativas válidas.", Toast.LENGTH_SHORT).show()
            return
        }

        val tipo = if (rbPreguntaMultiple.isChecked) "MULTIPLE" else "UNICA"
        val preguntaId = preguntaIdEditando ?: UUID.randomUUID().toString()

        val nuevasAlts = textosAlt.mapIndexed { idx, txt ->
            val previa = alternativasExistentesEditando.getOrNull(idx)
            Alternativa(
                id = previa?.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                texto = txt,
                votos = previa?.votos ?: 0
            )
        }

        val pregunta = Pregunta(
            id = preguntaId,
            texto = enunciado,
            tipo = tipo,
            alternativas = nuevasAlts
        )

        if (indicePreguntaEditando in preguntasEnEdicion.indices) {
            preguntasEnEdicion[indicePreguntaEditando] = pregunta
            Toast.makeText(this, "Pregunta actualizada en la lista.", Toast.LENGTH_SHORT).show()
        } else {
            preguntasEnEdicion.add(pregunta)
            Toast.makeText(this, "Pregunta agregada.", Toast.LENGTH_SHORT).show()
        }

        limpiarFormularioPregunta()
        renderizarPreguntas()
    }

    private fun cargarPreguntaEnFormulario(index: Int) {
        val preg = preguntasEnEdicion.getOrNull(index) ?: return
        indicePreguntaEditando = index
        preguntaIdEditando = preg.id
        alternativasExistentesEditando = preg.alternativas

        tvTituloFormPreguntaAdmin.text = "Editando Pregunta #${index + 1}"
        etPreguntaTextoAdmin.setText(preg.texto)
        if (preg.tipo == "MULTIPLE") {
            rbPreguntaMultiple.isChecked = true
        } else {
            rbPreguntaUnica.isChecked = true
        }

        llContenedorAlternativasAdmin.removeAllViews()
        if (preg.alternativas.isEmpty()) {
            inicializarAlternativasVacias()
        } else {
            for (alt in preg.alternativas) {
                agregarFilaAlternativa(alt.texto)
            }
        }

        btnCancelarEdicionPregunta.visibility = View.VISIBLE
        btnGuardarPreguntaEnLista.text = "Actualizar Pregunta"
        etPreguntaTextoAdmin.requestFocus()
    }

    private fun limpiarFormularioPregunta() {
        indicePreguntaEditando = -1
        preguntaIdEditando = null
        alternativasExistentesEditando = emptyList()
        tvTituloFormPreguntaAdmin.text = "2. Agregar Pregunta y Alternativas"
        etPreguntaTextoAdmin.setText("")
        tilPreguntaTextoAdmin.error = null
        rbPreguntaUnica.isChecked = true
        inicializarAlternativasVacias()
        btnCancelarEdicionPregunta.visibility = View.GONE
        btnGuardarPreguntaEnLista.text = "Agregar Pregunta a Encuesta"
    }

    private fun renderizarPreguntas() {
        tvResumenPreguntasAdmin.text = "Preguntas Configuradas (${preguntasEnEdicion.size})"
        llListaPreguntasAdmin.removeAllViews()

        if (preguntasEnEdicion.isEmpty()) {
            tvSinPreguntasAdmin.visibility = View.VISIBLE
            return
        }
        tvSinPreguntasAdmin.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        preguntasEnEdicion.forEachIndexed { idx, preg ->
            val card = inflater.inflate(R.layout.item_admin_pregunta, llListaPreguntasAdmin, false)
            val tvTexto = card.findViewById<TextView>(R.id.tvAdminPregTexto)
            val tvTipo = card.findViewById<TextView>(R.id.tvAdminPregTipo)
            val tvAlts = card.findViewById<TextView>(R.id.tvAdminPregAlternativas)
            val btnEditar = card.findViewById<MaterialButton>(R.id.btnAdminPregEditar)
            val btnEliminar = card.findViewById<MaterialButton>(R.id.btnAdminPregEliminar)

            tvTexto.text = "${idx + 1}. ${preg.texto}"
            tvTipo.text = if (preg.tipo == "MULTIPLE") "Múltiple" else "Única"
            tvAlts.text = preg.alternativas.joinToString("\n") { "• ${it.texto}" }

            btnEditar.setOnClickListener {
                cargarPreguntaEnFormulario(idx)
            }
            btnEliminar.setOnClickListener {
                if (indicePreguntaEditando == idx) {
                    limpiarFormularioPregunta()
                }
                preguntasEnEdicion.removeAt(idx)
                renderizarPreguntas()
            }
            btnEditar.isEnabled = !preguntasBloqueadas
            btnEliminar.isEnabled = !preguntasBloqueadas

            llListaPreguntasAdmin.addView(card)
        }
    }

    private fun elegirFechaHora(actual: Long?, onPicked: (Long) -> Unit) {
        val calendario = Calendar.getInstance().apply {
            if (actual != null) timeInMillis = actual
        }
        val datePicker = MaterialDatePicker.Builder.datePicker()
            .setTitleText("Selecciona la fecha")
            .setSelection(calendario.timeInMillis)
            .build()
        datePicker.addOnPositiveButtonClickListener { utcMillis ->
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = utcMillis
            }
            TimePickerDialog(
                this,
                { _, hora, minuto ->
                    val local = Calendar.getInstance().apply {
                        set(
                            utc.get(Calendar.YEAR),
                            utc.get(Calendar.MONTH),
                            utc.get(Calendar.DAY_OF_MONTH),
                            hora,
                            minuto,
                            0
                        )
                        set(Calendar.MILLISECOND, 0)
                    }
                    onPicked(local.timeInMillis)
                },
                calendario.get(Calendar.HOUR_OF_DAY),
                calendario.get(Calendar.MINUTE),
                true
            ).show()
        }
        datePicker.show(supportFragmentManager, "date_picker_ventana")
    }

    private fun actualizarResumenVentana() {
        val formato = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        val inicio = fechaInicioMs?.let { formato.format(Date(it)) }
        val cierre = fechaCierreMs?.let { formato.format(Date(it)) }
        tvEditVentanaResumen.text = if (inicio == null && cierre == null) {
            "Sin ventana: votación siempre abierta mientras esté activa."
        } else {
            "Apertura: ${inicio ?: "inmediata"}  •  Cierre: ${cierre ?: "sin límite"}"
        }
        btnEditLimpiarVentana.visibility =
            if (inicio == null && cierre == null) View.GONE else View.VISIBLE
    }

    private fun guardarEncuestaCompleta() {
        tilEditTitulo.error = null
        tilEditDescripcion.error = null

        val titulo = etEditTitulo.text?.toString()?.trim().orEmpty()
        val descripcion = etEditDescripcion.text?.toString()?.trim().orEmpty()

        if (titulo.isEmpty()) {
            tilEditTitulo.error = "El título es obligatorio"
            etEditTitulo.requestFocus()
            return
        }
        if (descripcion.isEmpty()) {
            tilEditDescripcion.error = "La descripción es obligatoria"
            etEditDescripcion.requestFocus()
            return
        }
        if (!preguntasBloqueadas && preguntasEnEdicion.isEmpty()) {
            Toast.makeText(
                this,
                "Agrega al menos una pregunta con sus alternativas antes de guardar.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        if (fechaInicioMs != null && fechaCierreMs != null && fechaCierreMs!! <= fechaInicioMs!!) {
            Toast.makeText(
                this,
                "La fecha de cierre debe ser posterior a la de apertura.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val categoria = when (cgEditCategoria.checkedChipId) {
            R.id.chipEditAcademica -> "Académica"
            R.id.chipEditSatisfaccion -> "Satisfacción"
            R.id.chipEditVotacion -> "Votación"
            else -> "General"
        }

        val idxCarrera = spEditCarrera.selectedItemPosition
        val carreraRestringida = if (idxCarrera <= 0) {
            "TODAS"
        } else {
            CatalogoUnamad.OPCIONES_FILTRO_CARRERA[idxCarrera]
        }

        val codigosRaw = etEditCodigos.text?.toString()?.trim().orEmpty()
        val activa = swEditActiva.isChecked

        pbCargaEditor.visibility = View.VISIBLE
        btnGuardarEncuestaCompleta.isEnabled = false
        btnGuardarEncuestaCompleta.text = "Guardando encuesta..."

        AdminRepository.crearOActualizarEncuesta(
            encuestaId = encuestaId,
            titulo = titulo,
            descripcion = descripcion,
            categoria = categoria,
            activa = activa,
            carreraRestringida = carreraRestringida,
            codigosPermitidos = codigosRaw,
            fechaInicio = fechaInicioMs,
            fechaCierre = fechaCierreMs,
            // Con votos registrados no se reenvían las preguntas: las reglas lo prohíben.
            preguntas = if (preguntasBloqueadas) null else preguntasEnEdicion.toList()
        ) { idGuardado, error ->
            if (isFinishing || isDestroyed) return@crearOActualizarEncuesta
            pbCargaEditor.visibility = View.GONE
            btnGuardarEncuestaCompleta.isEnabled = true
            btnGuardarEncuestaCompleta.text = "Guardar Encuesta Completa"

            if (error != null || idGuardado == null) {
                Toast.makeText(
                    this,
                    error ?: "No se pudo guardar la encuesta.",
                    Toast.LENGTH_LONG
                ).show()
                return@crearOActualizarEncuesta
            }

            Toast.makeText(
                this,
                if (encuestaId == null) "Encuesta creada exitosamente." else "Encuesta actualizada.",
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }
    }
}
