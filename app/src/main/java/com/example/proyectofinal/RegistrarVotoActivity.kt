package com.example.proyectofinal

import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator

/**
 * ============================================================================
 * PANTALLA 4: RegistrarVotoActivity (Votación Única por Cuenta Firebase)
 * ============================================================================
 */
class RegistrarVotoActivity : AppCompatActivity() {

    private lateinit var scrollRegistrarVoto: ScrollView
    private lateinit var btnBackVoto: ImageButton
    private lateinit var pbCargaVoto: LinearProgressIndicator
    private lateinit var tvVotoTituloEncuesta: TextView
    private lateinit var tvVotoCategoria: TextView
    private lateinit var tvVotoEstado: TextView
    private lateinit var tvVotoDescripcion: TextView
    private lateinit var tvParticipanteNombre: TextView
    private lateinit var tvParticipanteDetalle: TextView
    private lateinit var llBannerEstadoVoto: LinearLayout
    private lateinit var ivBannerEstadoVoto: ImageView
    private lateinit var tvBannerEstadoVoto: TextView
    private lateinit var tvProgresoVoto: TextView
    private lateinit var pbProgresoVoto: LinearProgressIndicator
    private lateinit var llContenedorPreguntasVoto: LinearLayout
    private lateinit var btnEnviarVoto: Button
    private lateinit var btnCancelarVoto: Button

    private var idEncuesta: String = ""
    private var encuestaActiva: Boolean = true
    private var ventanaAbierta: Boolean = true
    private var yaVoto: Boolean = false
    private var participanteIdentificado: String = ""
    private val listaPreguntas = ArrayList<Pregunta>()
    private val mapaRadioGroups = HashMap<String, RadioGroup>()
    private val mapaCheckBoxes = HashMap<String, List<CheckBox>>()
    private val mapaTarjetasPregunta = HashMap<String, View>()
    private var seleccionesRestauradas: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_registrar_voto)
        configurarBannerConectividad()

        scrollRegistrarVoto = findViewById(R.id.scrollRegistrarVoto)
        configurarEdgeToEdgeConHeader(scrollRegistrarVoto, findViewById(R.id.topBar))

        idEncuesta = intent.getStringExtra(MainActivity.EXTRA_ID_ENCUESTA) ?: ""
        if (idEncuesta.isBlank()) {
            Toast.makeText(this, "Error: Encuesta no encontrada.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        seleccionesRestauradas = savedInstanceState?.getStringArray(KEY_SELECCIONES)?.toSet() ?: emptySet()

        vincularVistas()
        configurarEventos()
        cargarEncuestaYPerfilDesdeNube()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val seleccionadas = ArrayList<String>()
        for (rg in mapaRadioGroups.values) {
            if (rg.checkedRadioButtonId != -1) {
                val idAlt = rg.findViewById<RadioButton>(rg.checkedRadioButtonId)?.tag as? String
                if (idAlt != null) seleccionadas.add(idAlt)
            }
        }
        for (lista in mapaCheckBoxes.values) {
            for (cb in lista) {
                if (cb.isChecked) {
                    val idAlt = cb.tag as? String
                    if (idAlt != null) seleccionadas.add(idAlt)
                }
            }
        }
        outState.putStringArray(KEY_SELECCIONES, seleccionadas.toTypedArray())
    }

    private fun vincularVistas() {
        btnBackVoto = findViewById(R.id.btnBackVoto)
        pbCargaVoto = findViewById(R.id.pbCargaVoto)
        tvVotoTituloEncuesta = findViewById(R.id.tvVotoTituloEncuesta)
        tvVotoCategoria = findViewById(R.id.tvVotoCategoria)
        tvVotoEstado = findViewById(R.id.tvVotoEstado)
        tvVotoDescripcion = findViewById(R.id.tvVotoDescripcion)
        tvParticipanteNombre = findViewById(R.id.tvParticipanteNombre)
        tvParticipanteDetalle = findViewById(R.id.tvParticipanteDetalle)
        llBannerEstadoVoto = findViewById(R.id.llBannerEstadoVoto)
        ivBannerEstadoVoto = findViewById(R.id.ivBannerEstadoVoto)
        tvBannerEstadoVoto = findViewById(R.id.tvBannerEstadoVoto)
        tvProgresoVoto = findViewById(R.id.tvProgresoVoto)
        pbProgresoVoto = findViewById(R.id.pbProgresoVoto)
        llContenedorPreguntasVoto = findViewById(R.id.llContenedorPreguntasVoto)
        btnEnviarVoto = findViewById(R.id.btnEnviarVoto)
        btnCancelarVoto = findViewById(R.id.btnCancelarVoto)
    }

    private fun cargarEncuestaYPerfilDesdeNube() {
        val uid = FirebaseRepository.currentUid()
        if (uid == null) {
            finish()
            return
        }

        pbCargaVoto.visibility = View.VISIBLE
        btnEnviarVoto.isEnabled = false

        FirebaseRepository.obtenerEncuestaPorId(idEncuesta) { encuesta ->
            if (isFinishing || isDestroyed) return@obtenerEncuestaPorId
            if (encuesta == null) {
                pbCargaVoto.visibility = View.GONE
                Toast.makeText(this, "No se pudo cargar la encuesta.", Toast.LENGTH_SHORT).show()
                finish()
                return@obtenerEncuestaPorId
            }

            tvVotoTituloEncuesta.text = encuesta.titulo
            tvVotoCategoria.text = encuesta.categoria
            tvVotoDescripcion.text = encuesta.descripcion
            encuestaActiva = encuesta.activa
            ventanaAbierta = encuesta.estadoVentana() == EstadoVentana.ABIERTA

            if (encuesta.activa) {
                tvVotoEstado.text = "Activa"
                tvVotoEstado.setBackgroundResource(R.drawable.bg_badge_active)
                tvVotoEstado.setTextColor(ContextCompat.getColor(this, R.color.success))
            } else {
                tvVotoEstado.text = "Cerrada"
                tvVotoEstado.setBackgroundResource(R.drawable.bg_badge_closed)
                tvVotoEstado.setTextColor(ContextCompat.getColor(this, R.color.danger))
                mostrarBannerEstado(
                    esExito = false,
                    mensaje = "Esta encuesta se encuentra cerrada y ya no admite nuevos votos."
                )
                btnEnviarVoto.text = "Encuesta Cerrada para Votaciones"
            }

            if (!ventanaAbierta) {
                mostrarBannerEstado(
                    esExito = false,
                    mensaje = "La votación no está abierta. ${encuesta.etiquetaVentana() ?: ""}".trim()
                )
                btnEnviarVoto.text = "Votación fuera de fecha"
            }

            listaPreguntas.clear()
            listaPreguntas.addAll(encuesta.preguntas)

            // Una sola consulta de perfil para identificar al votante y validar acceso
            FirebaseRepository.obtenerPerfilUsuario(uid) { perfil ->
                if (isFinishing || isDestroyed) return@obtenerPerfilUsuario
                if (perfil == null || perfil.codigoUniversitario.isBlank()) {
                    pbCargaVoto.visibility = View.GONE
                    Toast.makeText(
                        this,
                        "Debes registrar tu código universitario antes de emitir un voto.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return@obtenerPerfilUsuario
                }

                val nombreBase = perfil.nombre.ifBlank { FirebaseRepository.currentDisplayName() }
                participanteIdentificado = "$nombreBase - ${perfil.codigoUniversitario}"
                tvParticipanteNombre.text = nombreBase
                val carreraTxt = if (perfil.carrera.isNotBlank()) " • ${perfil.carrera}" else ""
                tvParticipanteDetalle.text = "Código: ${perfil.codigoUniversitario}$carreraTxt"

                val (permitido, motivo) = encuesta.verificarAcceso(perfil, uid)
                if (!permitido) {
                    pbCargaVoto.visibility = View.GONE
                    Toast.makeText(this, motivo, Toast.LENGTH_LONG).show()
                    finish()
                    return@obtenerPerfilUsuario
                }

                FirebaseRepository.yaVotoUsuario(idEncuesta, uid) { votoPrevio ->
                    if (isFinishing || isDestroyed) return@yaVotoUsuario
                    pbCargaVoto.visibility = View.GONE
                    yaVoto = votoPrevio
                    if (votoPrevio) {
                        mostrarBannerEstado(
                            esExito = true,
                            mensaje = "Ya registraste tu voto en esta encuesta. Puedes consultar los resultados en tiempo real."
                        )
                        btnEnviarVoto.isEnabled = false
                        btnEnviarVoto.text = "Ya Emitiste Tu Voto"
                    } else if (encuestaActiva && ventanaAbierta && listaPreguntas.isNotEmpty()) {
                        btnEnviarVoto.isEnabled = true
                    }
                    construirCuestionarioDinamico(seleccionesRestauradas)
                }
            }
        }
    }

    private fun mostrarBannerEstado(esExito: Boolean, mensaje: String) {
        llBannerEstadoVoto.visibility = View.VISIBLE
        llBannerEstadoVoto.setBackgroundResource(
            if (esExito) R.drawable.bg_banner_success else R.drawable.bg_banner_danger
        )
        ivBannerEstadoVoto.setImageResource(
            if (esExito) R.drawable.ic_check_circle else R.drawable.ic_info
        )
        ivBannerEstadoVoto.setColorFilter(
            ContextCompat.getColor(this, if (esExito) R.color.success else R.color.danger)
        )
        tvBannerEstadoVoto.text = mensaje
    }

    private fun actualizarProgresoCuestionario() {
        val total = listaPreguntas.size
        if (total == 0) {
            tvProgresoVoto.text = "Sin preguntas"
            pbProgresoVoto.progress = 0
            return
        }
        var respondidas = 0
        for (pregunta in listaPreguntas) {
            val contestada = if (pregunta.tipo == "UNICA") {
                (mapaRadioGroups[pregunta.id]?.checkedRadioButtonId ?: -1) != -1
            } else {
                mapaCheckBoxes[pregunta.id]?.any { it.isChecked } == true
            }
            if (contestada) respondidas++
        }
        tvProgresoVoto.text = "$respondidas / $total respondidas"
        pbProgresoVoto.setProgressCompat((respondidas * 100) / total, true)
    }

    private fun construirCuestionarioDinamico(seleccionesPrevias: Set<String>) {
        llContenedorPreguntasVoto.removeAllViews()
        mapaRadioGroups.clear()
        mapaCheckBoxes.clear()
        mapaTarjetasPregunta.clear()

        val densidad = resources.displayMetrics.density
        if (listaPreguntas.isEmpty()) {
            val tvAviso = TextView(this).apply {
                text = "Esta encuesta no tiene preguntas registradas para votar."
                setBackgroundResource(R.drawable.bg_card)
                val pad = (16 * densidad).toInt()
                setPadding(pad, pad, pad, pad)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body))
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            }
            llContenedorPreguntasVoto.addView(tvAviso)
            btnEnviarVoto.isEnabled = false
            if (encuestaActiva && ventanaAbierta && !yaVoto) {
                btnEnviarVoto.text = "Encuesta Sin Preguntas"
            }
            actualizarProgresoCuestionario()
            return
        }

        val puedeVotar = encuestaActiva && ventanaAbierta && !yaVoto
        val paddingTarjeta = (16 * densidad).toInt()
        val margenInferior = (12 * densidad).toInt()
        val minTouchPx = (48 * densidad).toInt()

        for ((index, pregunta) in listaPreguntas.withIndex()) {
            val contenedorPregunta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(paddingTarjeta, paddingTarjeta, paddingTarjeta, paddingTarjeta)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = margenInferior }
            }

            val tvTexto = TextView(this).apply {
                text = "${index + 1}. ${pregunta.texto}"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_title_small))
                typeface = android.graphics.Typeface.create(
                    ResourcesCompat.getFont(context, R.font.votaapp_serif),
                    android.graphics.Typeface.BOLD
                )
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            }
            contenedorPregunta.addView(tvTexto)

            val tvInstruccion = TextView(this).apply {
                text = if (pregunta.tipo == "MULTIPLE") "Selecciona una o varias opciones" else "Selecciona una sola opción"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_label))
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(0, (3 * densidad).toInt(), 0, (10 * densidad).toInt())
            }
            contenedorPregunta.addView(tvInstruccion)

            if (pregunta.tipo == "UNICA") {
                val radioGroup = RadioGroup(this).apply {
                    orientation = RadioGroup.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                val botonesPregunta = ArrayList<RadioButton>()
                for (alt in pregunta.alternativas) {
                    val rb = RadioButton(this).apply {
                        text = alt.texto
                        tag = alt.id
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body))
                        minHeight = minTouchPx
                        isEnabled = puedeVotar
                        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                        setBackgroundResource(R.drawable.bg_option_card)
                        setPadding((12 * densidad).toInt(), (10 * densidad).toInt(), (12 * densidad).toInt(), (10 * densidad).toInt())
                        layoutParams = RadioGroup.LayoutParams(
                            RadioGroup.LayoutParams.MATCH_PARENT,
                            RadioGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = (8 * densidad).toInt() }
                    }
                    botonesPregunta.add(rb)
                    radioGroup.addView(rb)
                    if (alt.id in seleccionesPrevias) {
                        rb.isChecked = true
                        rb.setBackgroundResource(R.drawable.bg_option_card_selected)
                    }
                }
                radioGroup.setOnCheckedChangeListener { _, checkedId ->
                    for (btn in botonesPregunta) {
                        btn.setBackgroundResource(
                            if (btn.id == checkedId) R.drawable.bg_option_card_selected else R.drawable.bg_option_card
                        )
                    }
                    actualizarProgresoCuestionario()
                }
                mapaRadioGroups[pregunta.id] = radioGroup
                contenedorPregunta.addView(radioGroup)
            } else {
                val listaChecks = ArrayList<CheckBox>()
                for (alt in pregunta.alternativas) {
                    val marcadoInicial = alt.id in seleccionesPrevias
                    val cb = CheckBox(this).apply {
                        text = alt.texto
                        tag = alt.id
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body))
                        minHeight = minTouchPx
                        isEnabled = puedeVotar
                        isChecked = marcadoInicial
                        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                        setBackgroundResource(
                            if (marcadoInicial) R.drawable.bg_option_card_selected else R.drawable.bg_option_card
                        )
                        setPadding((12 * densidad).toInt(), (10 * densidad).toInt(), (12 * densidad).toInt(), (10 * densidad).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = (8 * densidad).toInt() }
                        setOnCheckedChangeListener { buttonView, isChecked ->
                            buttonView.setBackgroundResource(
                                if (isChecked) R.drawable.bg_option_card_selected else R.drawable.bg_option_card
                            )
                            actualizarProgresoCuestionario()
                        }
                    }
                    listaChecks.add(cb)
                    contenedorPregunta.addView(cb)
                }
                mapaCheckBoxes[pregunta.id] = listaChecks
            }

            mapaTarjetasPregunta[pregunta.id] = contenedorPregunta
            llContenedorPreguntasVoto.addView(contenedorPregunta)
        }

        actualizarProgresoCuestionario()
    }

    private fun enfocarPreguntaPendiente(preguntaId: String, mensaje: String) {
        val tarjeta = mapaTarjetasPregunta[preguntaId]
        if (tarjeta != null) {
            scrollRegistrarVoto.post {
                val y = (tarjeta.top + llContenedorPreguntasVoto.top - (24 * resources.displayMetrics.density).toInt()).coerceAtLeast(0)
                scrollRegistrarVoto.smoothScrollTo(0, y)
            }
        }
        Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show()
    }

    private fun configurarEventos() {
        btnBackVoto.setOnClickListener { finish() }
        btnEnviarVoto.setOnClickListener { procesarVoto() }
        btnCancelarVoto.setOnClickListener { finish() }
    }

    private fun procesarVoto() {
        if (!ventanaAbierta) {
            Toast.makeText(this, "La votación no está abierta en este momento.", Toast.LENGTH_LONG).show()
            return
        }
        val participante = participanteIdentificado.trim()
        if (participante.length < 3) {
            Toast.makeText(this, "Aún estamos verificando tu identidad de estudiante.", Toast.LENGTH_SHORT).show()
            return
        }

        val respuestasMap = HashMap<String, List<String>>()
        val resumenLineas = ArrayList<String>()

        for ((index, pregunta) in listaPreguntas.withIndex()) {
            val numPregunta = index + 1
            if (pregunta.tipo == "UNICA") {
                val rg = mapaRadioGroups[pregunta.id]
                val idRadioSeleccionado = rg?.checkedRadioButtonId ?: -1
                if (idRadioSeleccionado == -1) {
                    enfocarPreguntaPendiente(pregunta.id, "Por favor responde la pregunta #$numPregunta.")
                    return
                }
                val rbSeleccionado = rg?.findViewById<RadioButton>(idRadioSeleccionado)
                val idAlt = rbSeleccionado?.tag as? String ?: ""
                val textoAlt = rbSeleccionado?.text?.toString() ?: ""
                respuestasMap[pregunta.id] = listOf(idAlt)
                resumenLineas.add("• ${pregunta.texto}\n   Respuesta: $textoAlt")
            } else {
                val listaChecks = mapaCheckBoxes[pregunta.id] ?: emptyList()
                val seleccionados = listaChecks.filter { it.isChecked }
                if (seleccionados.isEmpty()) {
                    enfocarPreguntaPendiente(pregunta.id, "Selecciona al menos una opción en la pregunta #$numPregunta.")
                    return
                }
                respuestasMap[pregunta.id] = seleccionados.mapNotNull { it.tag as? String }
                resumenLineas.add("• ${pregunta.texto}\n   Respuestas: ${seleccionados.joinToString(", ") { it.text.toString() }}")
            }
        }

        pbCargaVoto.visibility = View.VISIBLE
        btnEnviarVoto.isEnabled = false
        btnEnviarVoto.text = "Registrando voto..."
        FirebaseRepository.registrarVoto(idEncuesta, participante, respuestasMap) { exito, err ->
            if (isFinishing || isDestroyed) return@registrarVoto
            pbCargaVoto.visibility = View.GONE
            if (exito) {
                val mensajeResumen = StringBuilder().apply {
                    append("Participante: $participante\n\n")
                    append("Respuestas emitidas:\n")
                    for (linea in resumenLineas) append("$linea\n\n")
                    append("¡Su voto ha sido registrado en la nube exitosamente!")
                }.toString()

                MaterialAlertDialogBuilder(this)
                    .setTitle("¡Voto Registrado con Éxito!")
                    .setMessage(mensajeResumen)
                    .setIcon(R.drawable.ic_check_circle)
                    .setCancelable(false)
                    .setPositiveButton("Ver Resultados") { dialog, _ ->
                        dialog.dismiss()
                        val intent = Intent(this, ResultadosActivity::class.java).apply {
                            putExtra(MainActivity.EXTRA_ID_ENCUESTA, idEncuesta)
                        }
                        startActivity(intent)
                        finish()
                    }
                    .setNeutralButton("Volver al Inicio") { dialog, _ ->
                        dialog.dismiss()
                        finish()
                    }
                    .show()
            } else {
                btnEnviarVoto.isEnabled = true
                btnEnviarVoto.text = "Confirmar y Emitir Mi Voto"
                Toast.makeText(this, "No se pudo registrar el voto: $err", Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        private const val KEY_SELECCIONES = "key_selecciones_voto"
    }
}
