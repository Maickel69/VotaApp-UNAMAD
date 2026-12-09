package com.example.proyectofinal

import android.os.Bundle
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.UUID

/**
 * ============================================================================
 * PANTALLA 3: GestionarPreguntasActivity (CRUD Preguntas con Alternativas Dinámicas)
 * ============================================================================
 */
class GestionarPreguntasActivity : AppCompatActivity() {

    private lateinit var btnBackPreguntas: ImageButton
    private lateinit var pbCargaPreguntas: LinearProgressIndicator
    private lateinit var tvEncuestaTitulo: TextView
    private lateinit var tvTituloFormPregunta: TextView
    private lateinit var tilTextoPregunta: TextInputLayout
    private lateinit var etTextoPregunta: EditText
    private lateinit var rgTipoPregunta: RadioGroup
    private lateinit var rbTipoUnica: RadioButton
    private lateinit var rbTipoMultiple: RadioButton
    private lateinit var tvContadorAlternativas: TextView
    private lateinit var llContenedorAlternativas: LinearLayout
    private lateinit var btnAgregarAlternativa: Button
    private lateinit var btnGuardarPregunta: Button
    private lateinit var btnCancelarEdicion: Button
    private lateinit var tvTituloListaPreguntas: TextView
    private lateinit var tvSinPreguntas: TextView
    private lateinit var llListaPreguntas: LinearLayout
    private lateinit var btnFinalizar: Button
    private lateinit var scrollView: ScrollView

    private var idEncuesta: String = ""
    private var idPreguntaEnEdicion: String? = null
    private var totalVotosEncuesta: Int = 0
    private val preguntasActuales = ArrayList<Pregunta>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_gestionar_preguntas)

        scrollView = findViewById(R.id.scrollGestionarPreguntas)
        configurarEdgeToEdgeConHeader(scrollView, findViewById(R.id.topBar))

        idEncuesta = intent.getStringExtra(MainActivity.EXTRA_ID_ENCUESTA) ?: ""
        if (idEncuesta.isBlank()) {
            Toast.makeText(this, "Error: No se recibió una encuesta válida.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        vincularVistas()
        inicializarAlternativasPorDefecto()
        configurarEventos()

        idPreguntaEnEdicion = savedInstanceState?.getString(KEY_ID_PREGUNTA_EDICION)
        if (!idPreguntaEnEdicion.isNullOrBlank()) {
            tvTituloFormPregunta.text = "Modificar Pregunta"
            btnGuardarPregunta.text = "Actualizar Pregunta"
            btnCancelarEdicion.visibility = View.VISIBLE
        }

        cargarEncuestaYPreguntas()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (idPreguntaEnEdicion != null) {
            outState.putString(KEY_ID_PREGUNTA_EDICION, idPreguntaEnEdicion)
        }
    }

    private fun vincularVistas() {
        btnBackPreguntas = findViewById(R.id.btnBackPreguntas)
        pbCargaPreguntas = findViewById(R.id.pbCargaPreguntas)
        tvEncuestaTitulo = findViewById(R.id.tvEncuestaTitulo)
        tvTituloFormPregunta = findViewById(R.id.tvTituloFormPregunta)
        tilTextoPregunta = findViewById(R.id.tilTextoPregunta)
        etTextoPregunta = findViewById(R.id.etTextoPregunta)
        rgTipoPregunta = findViewById(R.id.rgTipoPregunta)
        rbTipoUnica = findViewById(R.id.rbTipoUnica)
        rbTipoMultiple = findViewById(R.id.rbTipoMultiple)
        tvContadorAlternativas = findViewById(R.id.tvContadorAlternativas)
        llContenedorAlternativas = findViewById(R.id.llContenedorAlternativas)
        btnAgregarAlternativa = findViewById(R.id.btnAgregarAlternativa)
        btnGuardarPregunta = findViewById(R.id.btnGuardarPregunta)
        btnCancelarEdicion = findViewById(R.id.btnCancelarEdicion)
        tvTituloListaPreguntas = findViewById(R.id.tvTituloListaPreguntas)
        tvSinPreguntas = findViewById(R.id.tvSinPreguntas)
        llListaPreguntas = findViewById(R.id.llListaPreguntas)
        btnFinalizar = findViewById(R.id.btnFinalizar)
    }

    private fun mostrarCargando(cargando: Boolean) {
        pbCargaPreguntas.visibility = if (cargando) View.VISIBLE else View.GONE
        btnGuardarPregunta.isEnabled = !cargando
    }

    private fun inicializarAlternativasPorDefecto() {
        llContenedorAlternativas.removeAllViews()
        agregarFilaAlternativa()
        agregarFilaAlternativa()
        agregarFilaAlternativa()
        actualizarEtiquetasAlternativas()
    }

    private fun agregarFilaAlternativa(
        textoInicial: String = "",
        idExistente: String? = null,
        enfocar: Boolean = false
    ) {
        if (llContenedorAlternativas.childCount >= MAX_ALTERNATIVAS) {
            Toast.makeText(this, "Máximo $MAX_ALTERNATIVAS alternativas por pregunta.", Toast.LENGTH_SHORT).show()
            return
        }
        val fila = LayoutInflater.from(this)
            .inflate(R.layout.item_alternativa_input, llContenedorAlternativas, false)
        // Conservamos el ID original de la alternativa al editar para no perder votos emitidos
        fila.tag = idExistente
        val etAlt = fila.findViewById<TextInputEditText>(R.id.etAlternativaItem)
        val btnEliminar = fila.findViewById<ImageButton>(R.id.btnEliminarAlternativa)

        etAlt.setText(textoInicial)
        btnEliminar.setOnClickListener {
            if (llContenedorAlternativas.childCount > MIN_ALTERNATIVAS) {
                TransitionManager.beginDelayedTransition(llContenedorAlternativas)
                llContenedorAlternativas.removeView(fila)
                actualizarEtiquetasAlternativas()
            }
        }

        llContenedorAlternativas.addView(fila)
        actualizarEtiquetasAlternativas()
        if (enfocar) {
            etAlt.requestFocus()
        }
    }

    private fun actualizarEtiquetasAlternativas() {
        val total = llContenedorAlternativas.childCount
        val puedeEliminar = total > MIN_ALTERNATIVAS
        for (i in 0 until total) {
            val fila = llContenedorAlternativas.getChildAt(i)
            val til = fila.findViewById<TextInputLayout>(R.id.tilAlternativaItem)
            val et = fila.findViewById<TextInputEditText>(R.id.etAlternativaItem)
            val btnEliminar = fila.findViewById<ImageButton>(R.id.btnEliminarAlternativa)
            val sufijo = if (i < MIN_ALTERNATIVAS) "(* obligatoria)" else "(opcional)"
            til.hint = "Alternativa ${i + 1} $sufijo"
            et.imeOptions = if (i == total - 1) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT
            btnEliminar.visibility = if (puedeEliminar) View.VISIBLE else View.GONE
        }
        tvContadorAlternativas.text = "$total / $MAX_ALTERNATIVAS opciones"
        btnAgregarAlternativa.visibility = if (total < MAX_ALTERNATIVAS) View.VISIBLE else View.GONE
    }

    private fun cargarEncuestaYPreguntas() {
        mostrarCargando(true)
        FirebaseRepository.obtenerEncuestaPorId(idEncuesta) { encuesta ->
            if (isFinishing || isDestroyed) return@obtenerEncuestaPorId
            mostrarCargando(false)
            if (encuesta == null) {
                Toast.makeText(this, "No se encontró la encuesta.", Toast.LENGTH_SHORT).show()
                finish()
                return@obtenerEncuestaPorId
            }
            tvEncuestaTitulo.text = encuesta.titulo
            totalVotosEncuesta = encuesta.totalVotos
            preguntasActuales.clear()
            preguntasActuales.addAll(encuesta.preguntas)
            renderizarListaPreguntas()
        }
    }

    private fun configurarEventos() {
        btnBackPreguntas.setOnClickListener { intentarSalir() }
        btnAgregarAlternativa.setOnClickListener {
            TransitionManager.beginDelayedTransition(llContenedorAlternativas)
            agregarFilaAlternativa(enfocar = true)
        }
        btnGuardarPregunta.setOnClickListener { guardarPregunta() }
        btnCancelarEdicion.setOnClickListener { limpiarFormulario() }
        btnFinalizar.setOnClickListener { intentarSalir() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                intentarSalir()
            }
        })
    }

    private fun intentarSalir() {
        if (preguntasActuales.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Encuesta sin preguntas")
                .setMessage("Esta encuesta aún no tiene preguntas registradas. Los estudiantes no podrán votar hasta que agregues al menos una.")
                .setPositiveButton("Seguir editando", null)
                .setNeutralButton("Salir igualmente") { _, _ -> finish() }
                .show()
        } else {
            Toast.makeText(this, "Configuración de preguntas guardada.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun bloqueadaPorVotos(): Boolean {
        if (totalVotosEncuesta > 0) {
            Toast.makeText(
                this,
                "No se pueden modificar las preguntas: la encuesta ya tiene votos. Reinicia los votos primero.",
                Toast.LENGTH_LONG
            ).show()
            return true
        }
        return false
    }

    private fun guardarPregunta() {
        if (bloqueadaPorVotos()) return
        tilTextoPregunta.error = null
        val textoPregunta = etTextoPregunta.text.toString().trim()
        if (textoPregunta.isEmpty()) {
            tilTextoPregunta.error = "El enunciado de la pregunta es obligatorio"
            etTextoPregunta.requestFocus()
            return
        }

        val tipo = if (rbTipoMultiple.isChecked) "MULTIPLE" else "UNICA"

        val nuevasAlternativas = ArrayList<Alternativa>()
        for (i in 0 until llContenedorAlternativas.childCount) {
            val fila = llContenedorAlternativas.getChildAt(i)
            val et = fila.findViewById<TextInputEditText>(R.id.etAlternativaItem)
            val textoAlt = et.text?.toString()?.trim().orEmpty()
            if (textoAlt.isNotEmpty()) {
                val idPreservado = (fila.tag as? String)?.takeIf { it.isNotBlank() }
                    ?: UUID.randomUUID().toString()
                nuevasAlternativas.add(Alternativa(id = idPreservado, texto = textoAlt))
            }
        }

        if (nuevasAlternativas.size < MIN_ALTERNATIVAS) {
            Toast.makeText(this, "Debe ingresar al menos $MIN_ALTERNATIVAS alternativas de respuesta.", Toast.LENGTH_LONG).show()
            llContenedorAlternativas.getChildAt(0)
                ?.findViewById<TextInputEditText>(R.id.etAlternativaItem)
                ?.requestFocus()
            return
        }

        val nuevaLista = ArrayList(preguntasActuales)
        val editId = idPreguntaEnEdicion
        if (!editId.isNullOrBlank()) {
            val idx = nuevaLista.indexOfFirst { it.id == editId }
            if (idx >= 0) {
                nuevaLista[idx] = Pregunta(
                    id = editId,
                    texto = textoPregunta,
                    tipo = tipo,
                    alternativas = nuevasAlternativas
                )
            }
        } else {
            nuevaLista.add(
                Pregunta(
                    id = UUID.randomUUID().toString(),
                    texto = textoPregunta,
                    tipo = tipo,
                    alternativas = nuevasAlternativas
                )
            )
        }

        mostrarCargando(true)
        FirebaseRepository.guardarPreguntasEncuesta(idEncuesta, nuevaLista) { ok, err ->
            if (isFinishing || isDestroyed) return@guardarPreguntasEncuesta
            mostrarCargando(false)
            if (ok) {
                preguntasActuales.clear()
                preguntasActuales.addAll(nuevaLista)
                Toast.makeText(
                    this,
                    if (!editId.isNullOrBlank()) "Pregunta actualizada con éxito." else "Pregunta guardada con éxito.",
                    Toast.LENGTH_SHORT
                ).show()
                limpiarFormulario()
                renderizarListaPreguntas()
            } else {
                Toast.makeText(this, "Error al guardar: $err", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun limpiarFormulario() {
        idPreguntaEnEdicion = null
        tvTituloFormPregunta.text = "Agregar Nueva Pregunta"
        btnGuardarPregunta.text = "Guardar Pregunta"
        btnCancelarEdicion.visibility = View.GONE

        etTextoPregunta.setText("")
        tilTextoPregunta.error = null
        rbTipoUnica.isChecked = true
        inicializarAlternativasPorDefecto()
    }

    private fun renderizarListaPreguntas() {
        llListaPreguntas.removeAllViews()
        tvTituloListaPreguntas.text = "Preguntas Registradas (${preguntasActuales.size})"

        if (preguntasActuales.isEmpty()) {
            tvSinPreguntas.visibility = View.VISIBLE
            return
        }
        tvSinPreguntas.visibility = View.GONE

        val inflater = LayoutInflater.from(this)
        for ((index, pregunta) in preguntasActuales.withIndex()) {
            val itemVista = inflater.inflate(R.layout.item_pregunta_gestion, llListaPreguntas, false)

            val tvTexto = itemVista.findViewById<TextView>(R.id.tvItemPreguntaTexto)
            val tvTipo = itemVista.findViewById<TextView>(R.id.tvItemPreguntaTipo)
            val tvAlternativas = itemVista.findViewById<TextView>(R.id.tvItemPreguntaAlternativas)
            val btnEditar = itemVista.findViewById<Button>(R.id.btnItemPreguntaEditar)
            val btnEliminar = itemVista.findViewById<Button>(R.id.btnItemPreguntaEliminar)

            tvTexto.text = "${index + 1}. ${pregunta.texto}"
            tvTipo.text = if (pregunta.tipo == "MULTIPLE") "Opción Múltiple" else "Selección Única"
            tvAlternativas.text = pregunta.alternativas.joinToString("\n") { "• ${it.texto}" }

            btnEditar.setOnClickListener { cargarPreguntaParaEditar(pregunta) }
            btnEliminar.setOnClickListener { mostrarDialogoEliminarPregunta(pregunta) }

            llListaPreguntas.addView(itemVista)
        }
    }

    private fun cargarPreguntaParaEditar(pregunta: Pregunta) {
        idPreguntaEnEdicion = pregunta.id
        tvTituloFormPregunta.text = "Modificar Pregunta"
        btnGuardarPregunta.text = "Actualizar Pregunta"
        btnCancelarEdicion.visibility = View.VISIBLE

        etTextoPregunta.setText(pregunta.texto)
        tilTextoPregunta.error = null
        if (pregunta.tipo == "MULTIPLE") rbTipoMultiple.isChecked = true else rbTipoUnica.isChecked = true

        llContenedorAlternativas.removeAllViews()
        for (alt in pregunta.alternativas) {
            agregarFilaAlternativa(textoInicial = alt.texto, idExistente = alt.id)
        }
        while (llContenedorAlternativas.childCount < MIN_ALTERNATIVAS) {
            agregarFilaAlternativa()
        }
        actualizarEtiquetasAlternativas()

        scrollView.smoothScrollTo(0, 0)
        etTextoPregunta.requestFocus()
        Toast.makeText(this, "Editando pregunta seleccionada.", Toast.LENGTH_SHORT).show()
    }

    private fun mostrarDialogoEliminarPregunta(pregunta: Pregunta) {
        if (bloqueadaPorVotos()) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirmar Eliminación")
            .setMessage("¿Desea eliminar la pregunta:\n\"${pregunta.texto}\"?")
            .setPositiveButton("Eliminar") { dialog, _ ->
                val nuevaLista = preguntasActuales.filter { it.id != pregunta.id }
                mostrarCargando(true)
                FirebaseRepository.guardarPreguntasEncuesta(idEncuesta, nuevaLista) { ok, err ->
                    if (isFinishing || isDestroyed) return@guardarPreguntasEncuesta
                    mostrarCargando(false)
                    if (ok) {
                        preguntasActuales.clear()
                        preguntasActuales.addAll(nuevaLista)
                        Toast.makeText(this, "Pregunta eliminada.", Toast.LENGTH_SHORT).show()
                        if (idPreguntaEnEdicion == pregunta.id) limpiarFormulario()
                        renderizarListaPreguntas()
                    } else {
                        Toast.makeText(this, "Error al eliminar: $err", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    companion object {
        private const val KEY_ID_PREGUNTA_EDICION = "key_id_pregunta_edicion"
        private const val MIN_ALTERNATIVAS = 2
        private const val MAX_ALTERNATIVAS = 8
    }
}
