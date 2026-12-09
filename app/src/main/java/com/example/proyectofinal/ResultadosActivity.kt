package com.example.proyectofinal

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.util.Locale
import kotlin.math.roundToInt

/**
 * ============================================================================
 * PANTALLA 5: ResultadosActivity (Conteo y Estadísticas en la Nube - Firestore)
 * ============================================================================
 */
class ResultadosActivity : AppCompatActivity() {

    private lateinit var swipeRefreshResultados: SwipeRefreshLayout
    private lateinit var btnBackResultados: ImageButton
    private lateinit var btnShareTop: ImageButton
    private lateinit var pbCargaResultados: LinearProgressIndicator
    private lateinit var tvResultadosTitulo: TextView
    private lateinit var tvResultadosCategoria: TextView
    private lateinit var tvResultadosEstado: TextView
    private lateinit var tvTotalParticipantes: TextView
    private lateinit var tvTotalPreguntasRes: TextView
    private lateinit var tvFechaCreacion: TextView
    private lateinit var llResultadosPreguntas: LinearLayout
    private lateinit var cardParticipantes: MaterialCardView
    private lateinit var tvSinParticipantes: TextView
    private lateinit var llListaParticipantes: LinearLayout
    private lateinit var btnCompartirResultados: Button
    private lateinit var btnIrAVotar: Button
    private lateinit var btnReiniciarConteo: Button
    private lateinit var btnVolver: Button

    private var idEncuesta: String = ""
    private var encuestaActual: Encuesta? = null
    private var estadisticasActuales: List<PreguntaEstadistica> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_resultados)
        configurarBannerConectividad()

        configurarEdgeToEdgeConHeader(findViewById(R.id.scrollResultados), findViewById(R.id.topBar))

        idEncuesta = intent.getStringExtra(MainActivity.EXTRA_ID_ENCUESTA) ?: ""
        if (idEncuesta.isBlank()) {
            Toast.makeText(this, "Error: No se encontró la encuesta especificada.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        vincularVistas()
        configurarEventos()
    }

    override fun onResume() {
        super.onResume()
        cargarResultados()
    }

    private fun vincularVistas() {
        swipeRefreshResultados = findViewById(R.id.swipeRefreshResultados)
        btnBackResultados = findViewById(R.id.btnBackResultados)
        btnShareTop = findViewById(R.id.btnShareTop)
        pbCargaResultados = findViewById(R.id.pbCargaResultados)
        tvResultadosTitulo = findViewById(R.id.tvResultadosTitulo)
        tvResultadosCategoria = findViewById(R.id.tvResultadosCategoria)
        tvResultadosEstado = findViewById(R.id.tvResultadosEstado)
        tvTotalParticipantes = findViewById(R.id.tvTotalParticipantes)
        tvTotalPreguntasRes = findViewById(R.id.tvTotalPreguntasRes)
        tvFechaCreacion = findViewById(R.id.tvFechaCreacion)
        llResultadosPreguntas = findViewById(R.id.llResultadosPreguntas)
        cardParticipantes = findViewById(R.id.cardParticipantes)
        tvSinParticipantes = findViewById(R.id.tvSinParticipantes)
        llListaParticipantes = findViewById(R.id.llListaParticipantes)
        btnCompartirResultados = findViewById(R.id.btnCompartirResultados)
        btnIrAVotar = findViewById(R.id.btnIrAVotar)
        btnReiniciarConteo = findViewById(R.id.btnReiniciarConteo)
        btnVolver = findViewById(R.id.btnVolver)

        swipeRefreshResultados.setColorSchemeResources(R.color.accent, R.color.primary)
    }

    private fun configurarEventos() {
        swipeRefreshResultados.setOnRefreshListener { cargarResultados() }
        btnBackResultados.setOnClickListener { finish() }
        btnShareTop.setOnClickListener { compartirActaResultados() }

        btnIrAVotar.setOnClickListener {
            val enc = encuestaActual ?: return@setOnClickListener
            if (!enc.activa) {
                Toast.makeText(this, "Esta encuesta se encuentra cerrada.", Toast.LENGTH_SHORT).show()
            } else if (enc.totalPreguntas == 0) {
                Toast.makeText(this, "Esta encuesta no tiene preguntas registradas.", Toast.LENGTH_SHORT).show()
            } else {
                val intent = Intent(this, RegistrarVotoActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_ID_ENCUESTA, idEncuesta)
                }
                startActivity(intent)
            }
        }

        btnCompartirResultados.setOnClickListener { compartirActaResultados() }
        btnReiniciarConteo.setOnClickListener { mostrarDialogoReiniciarConteo() }
        btnVolver.setOnClickListener { finish() }
    }

    private fun compartirActaResultados() {
        val enc = encuestaActual ?: return
        val opciones = arrayOf(
            getString(R.string.vot_exportar_pdf),
            getString(R.string.vot_exportar_csv),
            getString(R.string.vot_exportar_texto)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vot_exportar_titulo)
            .setItems(opciones) { _, which ->
                when (which) {
                    0 -> exportarYCompartirArchivo(enc, esPdf = true)
                    1 -> exportarYCompartirArchivo(enc, esPdf = false)
                    else -> compartirResumenTexto(enc)
                }
            }
            .setNegativeButton(R.string.vot_exportar_cancelar, null)
            .show()
    }

    private fun exportarYCompartirArchivo(enc: Encuesta, esPdf: Boolean) {
        try {
            val uri = if (esPdf) {
                ActaExportHelper.exportarPdf(this, enc, estadisticasActuales)
            } else {
                ActaExportHelper.exportarCsv(this, enc, estadisticasActuales)
            }
            val mime = if (esPdf) "application/pdf" else "text/csv"
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.vot_exportar_asunto, enc.titulo))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(
                Intent.createChooser(
                    sendIntent,
                    getString(if (esPdf) R.string.vot_exportar_chooser_pdf else R.string.vot_exportar_chooser_csv)
                )
            )
        } catch (e: Exception) {
            Toast.makeText(
                this,
                getString(R.string.vot_exportar_error, e.localizedMessage ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun compartirResumenTexto(enc: Encuesta) {
        val acta = StringBuilder().apply {
            append("ACTA DE ESCRUTINIO - VOTAAPP UNAMAD\n")
            append("===================================\n")
            append("Encuesta: ${enc.titulo}\n")
            append("Categoría: ${enc.categoria} | Estado: ${if (enc.activa) "Activa" else "Cerrada"}\n")
            append("Organizador: ${enc.creadorNombre}\n")
            append("Total de participantes: ${enc.totalVotos}\n\n")
            for ((idx, pe) in estadisticasActuales.withIndex()) {
                append("${idx + 1}. ${pe.pregunta.texto} (${pe.totalVotosPregunta} votos)\n")
                for (alt in pe.alternativas) {
                    val pref = if (alt.esGanadora) "[GANADORA] " else "• "
                    append("   $pref${alt.texto}: ${alt.votos} voto(s) (${String.format(Locale.US, "%.1f", alt.porcentaje)}%)\n")
                }
                append("\n")
            }
            append("Generado desde VotaApp UNAMAD (Firebase Cloud)")
        }.toString()

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Resultados: ${enc.titulo}")
            putExtra(Intent.EXTRA_TEXT, acta)
        }
        startActivity(Intent.createChooser(sendIntent, "Compartir Acta de Resultados"))
    }

    private fun cargarResultados() {
        if (!swipeRefreshResultados.isRefreshing) {
            pbCargaResultados.visibility = View.VISIBLE
        }
        FirebaseRepository.obtenerResultados(idEncuesta) { encuesta, estadisticas, participantes, err ->
            if (isFinishing || isDestroyed) return@obtenerResultados
            pbCargaResultados.visibility = View.GONE
            swipeRefreshResultados.isRefreshing = false

            if (err != null) {
                Toast.makeText(this, "Error al cargar resultados: $err", Toast.LENGTH_SHORT).show()
            }
            if (encuesta == null) return@obtenerResultados
            encuestaActual = encuesta
            estadisticasActuales = estadisticas

            tvResultadosTitulo.text = encuesta.titulo
            tvResultadosCategoria.text = encuesta.categoria
            tvFechaCreacion.text = "Registrada el ${encuesta.fechaCreacion}  •  Por ${encuesta.creadorNombre}"

            if (encuesta.activa) {
                tvResultadosEstado.text = "Activa"
                tvResultadosEstado.setBackgroundResource(R.drawable.bg_badge_active)
                tvResultadosEstado.setTextColor(ContextCompat.getColor(this, R.color.success))
                btnIrAVotar.visibility = if (encuesta.totalPreguntas > 0) View.VISIBLE else View.GONE
            } else {
                tvResultadosEstado.text = "Cerrada"
                tvResultadosEstado.setBackgroundResource(R.drawable.bg_badge_closed)
                tvResultadosEstado.setTextColor(ContextCompat.getColor(this, R.color.danger))
                btnIrAVotar.visibility = View.GONE
            }

            val totalParticipantes = encuesta.totalVotos
            tvTotalParticipantes.text = totalParticipantes.toString()
            tvTotalPreguntasRes.text = estadisticas.size.toString()

            val esCreador = FirebaseRepository.currentUid() == encuesta.creadorUid
            btnReiniciarConteo.visibility = if (esCreador) View.VISIBLE else View.GONE
            btnReiniciarConteo.isEnabled = totalParticipantes > 0
            btnReiniciarConteo.alpha = if (totalParticipantes > 0) 1.0f else 0.5f

            renderizarGraficasPreguntas(estadisticas)
            renderizarListaVotantes(participantes, totalParticipantes)
        }
    }

    private fun renderizarGraficasPreguntas(estadisticas: List<PreguntaEstadistica>) {
        llResultadosPreguntas.removeAllViews()
        val densidad = resources.displayMetrics.density

        if (estadisticas.isEmpty()) {
            val tvSinPreguntas = TextView(this).apply {
                text = "No hay preguntas asociadas a esta encuesta."
                setBackgroundResource(R.drawable.bg_card)
                val pad = (16 * densidad).toInt()
                setPadding(pad, pad, pad, pad)
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            }
            llResultadosPreguntas.addView(tvSinPreguntas)
            return
        }

        val paddingTarjeta = (16 * densidad).toInt()
        val margenInferior = (14 * densidad).toInt()
        val padAltH = (10 * densidad).toInt()
        val padAltV = (8 * densidad).toInt()

        for ((index, pe) in estadisticas.withIndex()) {
            val pregunta = pe.pregunta
            val cardPregunta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(paddingTarjeta, paddingTarjeta, paddingTarjeta, paddingTarjeta)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = margenInferior }
            }

            val tvTituloP = TextView(this).apply {
                text = "${index + 1}. ${pregunta.texto}"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_title_small))
                typeface = android.graphics.Typeface.create(
                    ResourcesCompat.getFont(context, R.font.votaapp_serif),
                    android.graphics.Typeface.BOLD
                )
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            }
            cardPregunta.addView(tvTituloP)

            val tipoTexto = if (pregunta.tipo == "MULTIPLE") "Opción Múltiple" else "Selección Única"
            val tvResumenP = TextView(this).apply {
                text = "Total votos: ${pe.totalVotosPregunta}  •  $tipoTexto"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_label))
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(0, (3 * densidad).toInt(), 0, (10 * densidad).toInt())
            }
            cardPregunta.addView(tvResumenP)

            if (pe.totalVotosPregunta == 0) {
                val tvVacio = TextView(this).apply {
                    text = "Aún no se registran votos para esta pregunta."
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body_small))
                    setTextColor(ContextCompat.getColor(context, R.color.text_muted))
                    setBackgroundResource(R.drawable.bg_surface_tonal)
                    val p = (12 * densidad).toInt()
                    setPadding(p, p, p, p)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (8 * densidad).toInt() }
                }
                cardPregunta.addView(tvVacio)
            } else {
                // Gráfico Circular Animado con altura adaptable según alternativas
                val donut = DonutChartView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (10 * densidad).toInt() }
                    setData(pe.alternativas, pe.totalVotosPregunta)
                }
                cardPregunta.addView(donut)
            }

            for (alt in pe.alternativas) {
                val contenedorAlternativa = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (4 * densidad).toInt()
                        bottomMargin = (6 * densidad).toInt()
                    }
                    setPadding(padAltH, padAltV, padAltH, padAltV)
                    if (alt.esGanadora) setBackgroundResource(R.drawable.bg_winner)
                }

                val filaTexto = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }

                val tvNombreAlt = TextView(this).apply {
                    text = alt.texto
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body))
                    setTypeface(null, if (alt.esGanadora) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = (8 * densidad).toInt()
                    }
                }
                filaTexto.addView(tvNombreAlt)

                if (alt.esGanadora) {
                    val tvBadgeGanadora = TextView(this).apply {
                        text = "Líder"
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_caption))
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.warning))
                        setPadding((7 * densidad).toInt(), (2 * densidad).toInt(), (7 * densidad).toInt(), (2 * densidad).toInt())
                        setBackgroundResource(R.drawable.bg_winner)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginEnd = (8 * densidad).toInt() }
                    }
                    filaTexto.addView(tvBadgeGanadora)
                }

                val porcentajeFormateado = String.format(Locale.US, "%.1f", alt.porcentaje)
                val tvVotosAlt = TextView(this).apply {
                    text = "${alt.votos} ($porcentajeFormateado%)"
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body_small))
                    fontFeatureSettings = "tnum"
                    setTypeface(null, if (alt.esGanadora) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    setTextColor(ContextCompat.getColor(context, if (alt.esGanadora) R.color.warning else R.color.accent))
                }

                filaTexto.addView(tvVotosAlt)
                contenedorAlternativa.addView(filaTexto)

                val progresoObjetivo = (alt.porcentaje * 10f).roundToInt()
                val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progress = 0
                    progressDrawable = ContextCompat.getDrawable(
                        this@ResultadosActivity,
                        if (alt.esGanadora) R.drawable.bg_progress_bar_winner else R.drawable.bg_progress_bar
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (7 * densidad).toInt()
                    ).apply { topMargin = (6 * densidad).toInt() }
                }
                ObjectAnimator.ofInt(pb, "progress", 0, progresoObjetivo).apply {
                    duration = 500L
                    interpolator = DecelerateInterpolator()
                    start()
                }
                contenedorAlternativa.addView(pb)
                cardPregunta.addView(contenedorAlternativa)
            }

            llResultadosPreguntas.addView(cardPregunta)
        }
    }

    private fun renderizarListaVotantes(
        listaParticipantes: List<ParticipanteRegistro>,
        totalVotos: Int
    ) {
        llListaParticipantes.removeAllViews()
        if (listaParticipantes.isEmpty()) {
            if (totalVotos > 0) {
                // El usuario no tiene permiso para ver quién votó: ocultamos toda la sección.
                cardParticipantes.visibility = View.GONE
                return
            }
            cardParticipantes.visibility = View.VISIBLE
            tvSinParticipantes.visibility = View.VISIBLE
            return
        }
        cardParticipantes.visibility = View.VISIBLE
        tvSinParticipantes.visibility = View.GONE

        val densidad = resources.displayMetrics.density
        val paddingV = (8 * densidad).toInt()

        for ((index, item) in listaParticipantes.withIndex()) {
            val sufijoFecha = if (item.fechaVoto.isBlank()) "" else "  •  ${item.fechaVoto}"
            val tvFila = TextView(this).apply {
                text = "${index + 1}. ${item.nombre}$sufijoFecha"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body_small))
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setPadding(0, paddingV, 0, paddingV)
            }
            llListaParticipantes.addView(tvFila)

            if (index < listaParticipantes.size - 1) {
                val lineaDivisora = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (1 * densidad).toInt().coerceAtLeast(1)
                    )
                    setBackgroundColor(ContextCompat.getColor(context, R.color.border_light))
                }
                llListaParticipantes.addView(lineaDivisora)
            }
        }
    }

    private fun mostrarDialogoReiniciarConteo() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirmar Reinicio de Conteo")
            .setMessage("¿Está seguro de reiniciar los votos a 0 para esta encuesta?\n\nEsta acción eliminará todas las respuestas registradas en la nube.")
            .setIcon(android.R.drawable.ic_dialog_alert)
            .setPositiveButton("Sí, Reiniciar a 0") { dialog, _ ->
                pbCargaResultados.visibility = View.VISIBLE
                FirebaseRepository.reiniciarVotosEncuesta(idEncuesta) { exito, err ->
                    if (isFinishing || isDestroyed) return@reiniciarVotosEncuesta
                    pbCargaResultados.visibility = View.GONE
                    if (exito) {
                        Toast.makeText(this, "Conteo de votos reiniciado exitosamente.", Toast.LENGTH_SHORT).show()
                        cargarResultados()
                    } else {
                        Toast.makeText(this, "Error al reiniciar: $err", Toast.LENGTH_SHORT).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
