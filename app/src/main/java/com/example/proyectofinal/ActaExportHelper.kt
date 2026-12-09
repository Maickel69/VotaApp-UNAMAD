package com.example.proyectofinal

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generador de Actas de Escrutinio en formato PDF (PdfDocument) y CSV (UTF-8 con BOM)
 * compartibles de forma segura mediante FileProvider.
 */
object ActaExportHelper {

    private const val DIR_ACTAS = "actas"
    private const val PAGE_WIDTH = 595   // A4 en puntos (72 dpi)
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 44f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

    fun sanitizarNombreArchivo(titulo: String): String {
        val norm = Normalizer.normalize(titulo, Normalizer.Form.NFD)
        val sinAcentos = Regex("\\p{InCombiningDiacriticalMarks}+").replace(norm, "")
        return sinAcentos
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "encuesta" }
    }

    fun escaparCsv(valor: String): String {
        val necesitaComillas = valor.contains(',') || valor.contains('"') ||
            valor.contains('\n') || valor.contains('\r')
        val limpio = valor.replace("\"", "\"\"")
        return if (necesitaComillas) "\"$limpio\"" else limpio
    }

    fun generarCsvContenido(
        encuesta: Encuesta,
        estadisticas: List<PreguntaEstadistica>,
        fechaGeneracion: String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
    ): String {
        val sb = StringBuilder()
        sb.append('\uFEFF') // BOM UTF-8 para compatibilidad directa con Excel
        sb.appendLine("ACTA DE ESCRUTINIO - VOTAAPP UNAMAD")
        sb.appendLine("Encuesta,${escaparCsv(encuesta.titulo)}")
        sb.appendLine("Categoria,${escaparCsv(encuesta.categoria)}")
        sb.appendLine("Estado,${if (encuesta.activa) "Activa" else "Cerrada"}")
        sb.appendLine("Organizador,${escaparCsv(encuesta.creadorNombre)}")
        sb.appendLine("Total Participantes,${encuesta.totalVotos}")
        sb.appendLine("Generado,${escaparCsv(fechaGeneracion)}")
        sb.appendLine()
        sb.appendLine("Nro Pregunta,Pregunta,Tipo,Alternativa,Votos,Porcentaje (%),Ganadora")

        for ((idx, pe) in estadisticas.withIndex()) {
            for (alt in pe.alternativas) {
                val pct = String.format(Locale.US, "%.1f", alt.porcentaje)
                val ganadora = if (alt.esGanadora) "SI" else "NO"
                sb.appendLine(
                    listOf(
                        (idx + 1).toString(),
                        escaparCsv(pe.pregunta.texto),
                        escaparCsv(pe.pregunta.tipo),
                        escaparCsv(alt.texto),
                        alt.votos.toString(),
                        pct,
                        ganadora
                    ).joinToString(",")
                )
            }
        }
        return sb.toString()
    }

    fun exportarCsv(
        context: Context,
        encuesta: Encuesta,
        estadisticas: List<PreguntaEstadistica>
    ): Uri {
        val dir = File(context.cacheDir, DIR_ACTAS).apply { mkdirs() }
        val nombre = "Acta_${sanitizarNombreArchivo(encuesta.titulo)}.csv"
        val archivo = File(dir, nombre)
        archivo.writeText(generarCsvContenido(encuesta, estadisticas), Charsets.UTF_8)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", archivo)
    }

    fun exportarPdf(
        context: Context,
        encuesta: Encuesta,
        estadisticas: List<PreguntaEstadistica>
    ): Uri {
        val dir = File(context.cacheDir, DIR_ACTAS).apply { mkdirs() }
        val nombre = "Acta_${sanitizarNombreArchivo(encuesta.titulo)}.pdf"
        val archivo = File(dir, nombre)

        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas
        var y = 48f

        val paintHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8B1E3F")
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val paintTitulo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 18f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val paintMeta = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4B5563")
            textSize = 10.5f
        }
        val paintPregunta = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 12f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val paintAlt = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1F2937")
            textSize = 10.5f
        }
        val paintAltGanadora = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8B1E3F")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val paintLine = Paint().apply {
            color = Color.parseColor("#E5E7EB")
            strokeWidth = 1f
        }
        val paintBarBg = Paint().apply {
            color = Color.parseColor("#F3F4F6")
        }
        val paintBarFill = Paint().apply {
            color = Color.parseColor("#8B1E3F")
        }

        fun dibujarPie() {
            canvas.drawLine(MARGIN_X, PAGE_HEIGHT - 44f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 44f, paintLine)
            canvas.drawText(
                "VotaApp UNAMAD · Voto secreto · Página $pageNum",
                MARGIN_X,
                PAGE_HEIGHT - 28f,
                paintMeta
            )
        }

        fun nuevaPaginaSiHaceFalta(alturaNecesaria: Float) {
            if (y + alturaNecesaria > PAGE_HEIGHT - 56f) {
                dibujarPie()
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = 48f
            }
        }

        fun crearLayout(texto: String, paint: TextPaint, width: Float): StaticLayout =
            StaticLayout.Builder
                .obtain(texto, 0, texto.length, paint, width.toInt().coerceAtLeast(50))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.1f)
                .build()

        fun dibujarTextoMultilinea(texto: String, paint: TextPaint, x: Float, width: Float): Float {
            val layout = crearLayout(texto, paint, width)
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
            return layout.height.toFloat()
        }

        val fechaGen = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())

        // Encabezado oficial
        canvas.drawText("VOTAAPP UNAMAD • ACTA DE ESCRUTINIO", MARGIN_X, y, paintHeader)
        y += 18f
        y += dibujarTextoMultilinea(encuesta.titulo, paintTitulo, MARGIN_X, CONTENT_WIDTH) + 8f

        val estadoStr = if (encuesta.activa) "Activa" else "Cerrada"
        val meta = buildString {
            append("Categoría: ${encuesta.categoria}  |  Estado: $estadoStr\n")
            append("Organizador: ${encuesta.creadorNombre}  |  Participantes: ${encuesta.totalVotos}\n")
            append("Registrada: ${encuesta.fechaCreacion}  |  Emitida: $fechaGen")
        }
        y += dibujarTextoMultilinea(meta, paintMeta, MARGIN_X, CONTENT_WIDTH) + 12f
        canvas.drawLine(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y, paintLine)
        y += 18f

        if (estadisticas.isEmpty()) {
            y += dibujarTextoMultilinea("No hay preguntas registradas en esta encuesta.", paintMeta, MARGIN_X, CONTENT_WIDTH)
        } else {
            for ((idx, pe) in estadisticas.withIndex()) {
                val tituloP = "${idx + 1}. ${pe.pregunta.texto} (${pe.totalVotosPregunta} votos)"
                val altoTitulo = crearLayout(tituloP, paintPregunta, CONTENT_WIDTH).height
                nuevaPaginaSiHaceFalta(altoTitulo + 8f + 34f)
                y += dibujarTextoMultilinea(tituloP, paintPregunta, MARGIN_X, CONTENT_WIDTH) + 8f

                for (alt in pe.alternativas) {
                    val etiqueta = if (alt.esGanadora) "[GANADORA] ${alt.texto}" else alt.texto
                    val conteo = "${alt.votos} (${String.format(Locale.US, "%.1f", alt.porcentaje)}%)"
                    val pTexto = if (alt.esGanadora) paintAltGanadora else paintAlt
                    val altoAlt = crearLayout("$etiqueta — $conteo", pTexto, CONTENT_WIDTH - 8f).height
                    nuevaPaginaSiHaceFalta(altoAlt + 4f + 5f + 10f)

                    val altoTexto = dibujarTextoMultilinea(
                        "$etiqueta — $conteo",
                        pTexto,
                        MARGIN_X + 8f,
                        CONTENT_WIDTH - 8f
                    )
                    y += altoTexto + 4f

                    // Barra proporcional sutil
                    val barLeft = MARGIN_X + 8f
                    val barWidth = CONTENT_WIDTH - 8f
                    val barHeight = 5f
                    canvas.drawRect(barLeft, y, barLeft + barWidth, y + barHeight, paintBarBg)
                    val fillW = (barWidth * (alt.porcentaje.coerceIn(0f, 100f) / 100f))
                    if (fillW > 0f) {
                        canvas.drawRect(barLeft, y, barLeft + fillW, y + barHeight, paintBarFill)
                    }
                    y += barHeight + 10f
                }
                y += 8f
            }
        }

        dibujarPie()
        doc.finishPage(page)
        FileOutputStream(archivo).use { out -> doc.writeTo(out) }
        doc.close()

        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", archivo)
    }
}
