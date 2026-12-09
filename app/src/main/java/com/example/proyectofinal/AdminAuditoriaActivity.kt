package com.example.proyectofinal

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.util.Locale
import kotlin.math.roundToInt

class AdminAuditoriaActivity : AppCompatActivity() {

    private lateinit var swipeRefreshAuditoria: SwipeRefreshLayout
    private lateinit var btnBackAuditoria: ImageButton
    private lateinit var btnShareActaTop: ImageButton
    private lateinit var pbCargaAuditoria: LinearProgressIndicator
    private lateinit var tvAuditoriaCategoria: TextView
    private lateinit var tvAuditoriaEstado: TextView
    private lateinit var tvAuditoriaTitulo: TextView
    private lateinit var tvAuditoriaTotalVotos: TextView
    private lateinit var tvAuditoriaTotalPreguntas: TextView
    private lateinit var tvAuditoriaMeta: TextView
    private lateinit var llAuditoriaPreguntas: LinearLayout
    private lateinit var tvBadgeCantidadVotantes: TextView
    private lateinit var tvSinVotantes: TextView
    private lateinit var llListaVotantes: LinearLayout
    private lateinit var btnCompartirActa: MaterialButton
    private lateinit var btnReiniciarTodosVotos: MaterialButton

    private var encuestaId: String = ""
    private var auditoriaActual: AuditoriaEncuestaData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        aplicarTemaGuardado()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_admin_auditoria)

        configurarEdgeToEdgeConHeader(
            findViewById(R.id.scrollAdminAuditoria),
            findViewById(R.id.topBar)
        )

        encuestaId = intent.getStringExtra(AdminDashboardActivity.EXTRA_ENCUESTA_ID).orEmpty()
        if (encuestaId.isBlank()) {
            Toast.makeText(this, "No se especificó la encuesta a auditar.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        vincularVistas()
        configurarEventos()
    }

    override fun onResume() {
        super.onResume()
        cargarAuditoria()
    }

    private fun vincularVistas() {
        swipeRefreshAuditoria = findViewById(R.id.swipeRefreshAuditoria)
        btnBackAuditoria = findViewById(R.id.btnBackAuditoria)
        btnShareActaTop = findViewById(R.id.btnShareActaTop)
        pbCargaAuditoria = findViewById(R.id.pbCargaAuditoria)
        tvAuditoriaCategoria = findViewById(R.id.tvAuditoriaCategoria)
        tvAuditoriaEstado = findViewById(R.id.tvAuditoriaEstado)
        tvAuditoriaTitulo = findViewById(R.id.tvAuditoriaTitulo)
        tvAuditoriaTotalVotos = findViewById(R.id.tvAuditoriaTotalVotos)
        tvAuditoriaTotalPreguntas = findViewById(R.id.tvAuditoriaTotalPreguntas)
        tvAuditoriaMeta = findViewById(R.id.tvAuditoriaMeta)
        llAuditoriaPreguntas = findViewById(R.id.llAuditoriaPreguntas)
        tvBadgeCantidadVotantes = findViewById(R.id.tvBadgeCantidadVotantes)
        tvSinVotantes = findViewById(R.id.tvSinVotantes)
        llListaVotantes = findViewById(R.id.llListaVotantes)
        btnCompartirActa = findViewById(R.id.btnCompartirActa)
        btnReiniciarTodosVotos = findViewById(R.id.btnReiniciarTodosVotos)

        swipeRefreshAuditoria.setColorSchemeResources(R.color.accent, R.color.admin_gold)
    }

    private fun configurarEventos() {
        swipeRefreshAuditoria.setOnRefreshListener { cargarAuditoria() }
        btnBackAuditoria.setOnClickListener { finish() }
        btnShareActaTop.setOnClickListener { compartirActaOficial() }
        btnCompartirActa.setOnClickListener { compartirActaOficial() }
        btnReiniciarTodosVotos.setOnClickListener { confirmarReinicioGlobal() }
    }

    private fun cargarAuditoria() {
        if (!swipeRefreshAuditoria.isRefreshing) {
            pbCargaAuditoria.visibility = View.VISIBLE
        }
        AdminRepository.obtenerAuditoriaEncuesta(encuestaId) { data, error ->
            if (isFinishing || isDestroyed) return@obtenerAuditoriaEncuesta
            pbCargaAuditoria.visibility = View.GONE
            swipeRefreshAuditoria.isRefreshing = false

            if (error != null || data == null) {
                Toast.makeText(
                    this,
                    error ?: "No se pudo cargar la auditoría.",
                    Toast.LENGTH_LONG
                ).show()
                return@obtenerAuditoriaEncuesta
            }

            auditoriaActual = data
            renderizarAuditoria(data)
        }
    }

    private fun renderizarAuditoria(data: AuditoriaEncuestaData) {
        val enc = data.encuesta
        tvAuditoriaTitulo.text = enc.titulo
        tvAuditoriaCategoria.text = enc.categoria.ifBlank { "General" }
        if (enc.activa) {
            tvAuditoriaEstado.text = "Activa"
            tvAuditoriaEstado.setBackgroundResource(R.drawable.bg_badge_active)
            tvAuditoriaEstado.setTextColor(ContextCompat.getColor(this, R.color.success))
        } else {
            tvAuditoriaEstado.text = "Cerrada"
            tvAuditoriaEstado.setBackgroundResource(R.drawable.bg_badge_closed)
            tvAuditoriaEstado.setTextColor(ContextCompat.getColor(this, R.color.danger))
        }

        tvAuditoriaTotalVotos.text = data.votos.size.toString()
        tvAuditoriaTotalPreguntas.text = enc.preguntas.size.toString()
        val creador = enc.creadorNombre.ifBlank { "Administrador" }
        val fecha = enc.fechaCreacion.ifBlank { "Sin fecha" }
        tvAuditoriaMeta.text = "${enc.etiquetaRestriccion()} • $creador • $fecha"

        renderizarResultadosPorPregunta(data.estadisticas)
        renderizarListaVotantes(enc, data.votos)
    }

    private fun renderizarResultadosPorPregunta(estadisticas: List<PreguntaEstadistica>) {
        llAuditoriaPreguntas.removeAllViews()
        val d = resources.displayMetrics.density

        if (estadisticas.isEmpty()) {
            val tvVacio = TextView(this).apply {
                text = "Esta encuesta aún no tiene preguntas configuradas."
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body))
                setTextColor(ContextCompat.getColor(this@AdminAuditoriaActivity, R.color.text_muted))
                setBackgroundResource(R.drawable.bg_surface_tonal)
                setPadding((16 * d).toInt(), (18 * d).toInt(), (16 * d).toInt(), (18 * d).toInt())
            }
            llAuditoriaPreguntas.addView(tvVacio)
            return
        }

        estadisticas.forEachIndexed { idx, stat ->
            val card = MaterialCardView(this).apply {
                radius = 16f * d
                cardElevation = 0f
                strokeWidth = (1 * d).toInt()
                strokeColor = ContextCompat.getColor(this@AdminAuditoriaActivity, R.color.border_light)
                setCardBackgroundColor(ContextCompat.getColor(this@AdminAuditoriaActivity, R.color.card_background))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (14 * d).toInt()
                }
            }

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
            }

            val tvPreg = TextView(this).apply {
                text = "${idx + 1}. ${stat.pregunta.texto}"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_title_small))
                typeface = Typeface.create(
                    ResourcesCompat.getFont(context, R.font.votaapp_serif),
                    Typeface.BOLD
                )
                setTextColor(ContextCompat.getColor(this@AdminAuditoriaActivity, R.color.text_primary))
            }
            val tipoTxt = if (stat.pregunta.tipo == "MULTIPLE") "Selección múltiple" else "Selección única"
            val tvSub = TextView(this).apply {
                text = "$tipoTxt • ${stat.totalVotosPregunta} votos contabilizados"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_label))
                fontFeatureSettings = "tnum"
                setTextColor(ContextCompat.getColor(this@AdminAuditoriaActivity, R.color.text_muted))
                setPadding(0, (4 * d).toInt(), 0, (12 * d).toInt())
            }
            box.addView(tvPreg)
            box.addView(tvSub)

            if (stat.totalVotosPregunta > 0) {
                val donut = DonutChartView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (10 * d).toInt() }
                    setData(stat.alternativas, stat.totalVotosPregunta)
                }
                box.addView(donut)
            }

            for (alt in stat.alternativas) {
                val altLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    if (alt.esGanadora) {
                        setBackgroundResource(R.drawable.bg_winner)
                        setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
                    } else {
                        setPadding(0, (4 * d).toInt(), 0, (8 * d).toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = (6 * d).toInt()
                    }
                }

                val fila = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                val tvAltTexto = TextView(this).apply {
                    text = if (alt.esGanadora) "★ ${alt.texto}" else alt.texto
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body))
                    setTypeface(null, if (alt.esGanadora) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(
                        ContextCompat.getColor(
                            this@AdminAuditoriaActivity,
                            if (alt.esGanadora) R.color.admin_gold else R.color.text_primary
                        )
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val pctStr = String.format(Locale.US, "%.1f%%", alt.porcentaje)
                val tvAltVotos = TextView(this).apply {
                    text = "${alt.votos} ($pctStr)"
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_body_small))
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@AdminAuditoriaActivity, R.color.text_secondary))
                }
                fila.addView(tvAltTexto)
                fila.addView(tvAltVotos)

                val progress = ProgressBar(
                    this,
                    null,
                    android.R.attr.progressBarStyleHorizontal
                ).apply {
                    max = 100
                    this.progress = alt.porcentaje.roundToInt().coerceIn(0, 100)
                    progressDrawable = ContextCompat.getDrawable(
                        this@AdminAuditoriaActivity,
                        if (alt.esGanadora) R.drawable.bg_progress_bar_winner else R.drawable.bg_progress_bar
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (8 * d).toInt()
                    ).apply {
                        topMargin = (6 * d).toInt()
                    }
                }

                altLayout.addView(fila)
                altLayout.addView(progress)
                box.addView(altLayout)
            }

            card.addView(box)
            llAuditoriaPreguntas.addView(card)
        }
    }

    private fun renderizarListaVotantes(encuesta: Encuesta, votos: List<VotoAuditoria>) {
        tvBadgeCantidadVotantes.text = votos.size.toString()
        llListaVotantes.removeAllViews()

        if (votos.isEmpty()) {
            tvSinVotantes.visibility = View.VISIBLE
            return
        }
        tvSinVotantes.visibility = View.GONE

        // Mapa rápido para traducir IDs de pregunta/alternativa a texto legible
        val mapaPreguntas = encuesta.preguntas.associateBy { it.id }
        val inflater = LayoutInflater.from(this)

        for (voto in votos) {
            val row = inflater.inflate(R.layout.item_admin_votante, llListaVotantes, false)
            val tvNombre = row.findViewById<TextView>(R.id.tvVotanteNombre)
            val tvFecha = row.findViewById<TextView>(R.id.tvVotanteFecha)
            val tvUid = row.findViewById<TextView>(R.id.tvVotanteUid)
            val tvDetalle = row.findViewById<TextView>(R.id.tvVotanteDetalleRespuestas)
            val btnEliminar = row.findViewById<MaterialButton>(R.id.btnEliminarVoto)

            tvNombre.text = voto.participante.ifBlank { "Participante sin nombre" }
            tvFecha.text = "Fecha de voto: ${voto.fechaVoto.ifBlank { "No registrada" }}"
            tvUid.text = "UID: ${voto.uid}"

            if (voto.respuestas.isNotEmpty()) {
                val resumen = voto.respuestas.entries.mapIndexed { i, entry ->
                    val preg = mapaPreguntas[entry.key]
                    val textosAlts = entry.value.map { altId ->
                        preg?.alternativas?.firstOrNull { it.id == altId }?.texto ?: altId
                    }
                    "P${i + 1}: ${textosAlts.joinToString(", ")}"
                }.joinToString(" • ")
                tvDetalle.text = resumen
                tvDetalle.visibility = View.VISIBLE
            } else {
                tvDetalle.visibility = View.GONE
            }

            btnEliminar.setOnClickListener {
                confirmarEliminarVoto(voto)
            }

            llListaVotantes.addView(row)
        }
    }

    private fun confirmarEliminarVoto(voto: VotoAuditoria) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Eliminar Voto Individual")
            .setMessage("¿Anular el voto emitido por ${voto.participante.ifBlank { voto.uid }}?\nSe descontará automáticamente de los resultados.")
            .setPositiveButton("Anular Voto") { _, _ ->
                pbCargaAuditoria.visibility = View.VISIBLE
                AdminRepository.eliminarVotoIndividual(encuestaId, voto.uid) { ok, err ->
                    if (isFinishing || isDestroyed) return@eliminarVotoIndividual
                    if (ok) {
                        Toast.makeText(this, "Voto eliminado correctamente.", Toast.LENGTH_SHORT).show()
                        cargarAuditoria()
                    } else {
                        pbCargaAuditoria.visibility = View.GONE
                        Toast.makeText(this, err ?: "No se pudo eliminar el voto.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmarReinicioGlobal() {
        val total = auditoriaActual?.votos?.size ?: 0
        MaterialAlertDialogBuilder(this)
            .setTitle("Reiniciar Todos los Votos")
            .setMessage("¿Confirmas borrar los $total votos registrados en esta encuesta y reiniciar los conteos a 0?")
            .setPositiveButton("Reiniciar") { _, _ ->
                pbCargaAuditoria.visibility = View.VISIBLE
                AdminRepository.reiniciarVotosEncuesta(encuestaId) { ok, err ->
                    if (isFinishing || isDestroyed) return@reiniciarVotosEncuesta
                    if (ok) {
                        Toast.makeText(this, "Conteo y padrón de votos reiniciados.", Toast.LENGTH_SHORT).show()
                        cargarAuditoria()
                    } else {
                        pbCargaAuditoria.visibility = View.GONE
                        Toast.makeText(this, err ?: "Error al reiniciar votos.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun compartirActaOficial() {
        val data = auditoriaActual ?: return
        val enc = data.encuesta
        val acta = StringBuilder().apply {
            appendLine("=== ACTA OFICIAL DE AUDITORÍA - VOTAAPP ADMIN UNAMAD ===")
            appendLine("Encuesta: ${enc.titulo}")
            appendLine("Categoría: ${enc.categoria} | Estado: ${if (enc.activa) "ACTIVA" else "CERRADA"}")
            appendLine("Restricción: ${enc.etiquetaRestriccion()}")
            appendLine("Total de Votos Reales: ${data.votos.size}")
            appendLine("Fecha de Creación: ${enc.fechaCreacion}")
            appendLine()
            appendLine("--- RESULTADOS POR PREGUNTA ---")
            data.estadisticas.forEachIndexed { i, stat ->
                appendLine("${i + 1}. ${stat.pregunta.texto} (${stat.totalVotosPregunta} votos)")
                for (alt in stat.alternativas) {
                    val pct = String.format(Locale.US, "%.1f%%", alt.porcentaje)
                    val estrella = if (alt.esGanadora) " [GANADORA]" else ""
                    appendLine("   • ${alt.texto}: ${alt.votos} ($pct)$estrella")
                }
                appendLine()
            }
            appendLine("--- REGISTRO NOMINAL DE VOTANTES (${data.votos.size}) ---")
            data.votos.forEachIndexed { i, v ->
                appendLine("${i + 1}. ${v.participante} | ${v.fechaVoto} | UID: ${v.uid}")
            }
        }.toString()

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Acta Oficial: ${enc.titulo}")
            putExtra(Intent.EXTRA_TEXT, acta)
        }
        startActivity(Intent.createChooser(sendIntent, "Compartir Acta Oficial"))
    }
}
