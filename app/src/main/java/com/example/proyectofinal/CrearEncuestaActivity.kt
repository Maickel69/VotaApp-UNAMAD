package com.example.proyectofinal

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputLayout

/**
 * ============================================================================
 * PANTALLA 2: CrearEncuestaActivity (Crear y Editar Encuestas en Firestore)
 * ============================================================================
 */
class CrearEncuestaActivity : AppCompatActivity() {

    private lateinit var btnBackCrear: ImageButton
    private lateinit var pbCargaCrear: LinearProgressIndicator
    private lateinit var tvTituloPantalla: TextView
    private lateinit var tilTituloEncuesta: TextInputLayout
    private lateinit var etTituloEncuesta: EditText
    private lateinit var tilDescripcionEncuesta: TextInputLayout
    private lateinit var etDescripcionEncuesta: EditText
    private lateinit var cgCategoriaCrear: ChipGroup
    private lateinit var spCarreraRestringida: Spinner
    private lateinit var tvContadorCodigos: TextView
    private lateinit var btnImportarArchivoCodigos: Button
    private lateinit var btnPegarCodigos: Button
    private lateinit var etCodigosPermitidos: EditText
    private lateinit var swActiva: MaterialSwitch
    private lateinit var btnGuardarYPreguntas: Button
    private lateinit var btnGuardarYVolver: Button
    private lateinit var btnCancelar: Button

    private var idEncuestaEdicion: String? = null

    private val selectorArchivoCodigos = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            importarCodigosDesdeUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_crear_encuesta)

        configurarEdgeToEdgeConHeader(findViewById(R.id.scrollCrearEncuesta), findViewById(R.id.topBar))

        vincularVistas()

        idEncuestaEdicion = intent.getStringExtra(MainActivity.EXTRA_ID_ENCUESTA)
        if (!idEncuestaEdicion.isNullOrBlank()) {
            cargarDatosParaEdicion(idEncuestaEdicion!!)
        }

        configurarEventos()
    }

    private fun vincularVistas() {
        btnBackCrear = findViewById(R.id.btnBackCrear)
        pbCargaCrear = findViewById(R.id.pbCargaCrear)
        tvTituloPantalla = findViewById(R.id.tvTituloPantalla)
        tilTituloEncuesta = findViewById(R.id.tilTituloEncuesta)
        etTituloEncuesta = findViewById(R.id.etTituloEncuesta)
        tilDescripcionEncuesta = findViewById(R.id.tilDescripcionEncuesta)
        etDescripcionEncuesta = findViewById(R.id.etDescripcionEncuesta)
        cgCategoriaCrear = findViewById(R.id.cgCategoriaCrear)
        spCarreraRestringida = findViewById(R.id.spCarreraRestringida)
        tvContadorCodigos = findViewById(R.id.tvContadorCodigos)
        btnImportarArchivoCodigos = findViewById(R.id.btnImportarArchivoCodigos)
        btnPegarCodigos = findViewById(R.id.btnPegarCodigos)
        etCodigosPermitidos = findViewById(R.id.etCodigosPermitidos)
        swActiva = findViewById(R.id.swActiva)
        btnGuardarYPreguntas = findViewById(R.id.btnGuardarYPreguntas)
        btnGuardarYVolver = findViewById(R.id.btnGuardarYVolver)
        btnCancelar = findViewById(R.id.btnCancelar)

        val adapterCarreras = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            CatalogoUnamad.OPCIONES_FILTRO_CARRERA
        )
        spCarreraRestringida.adapter = adapterCarreras
    }

    private fun mostrarCargando(cargando: Boolean) {
        pbCargaCrear.visibility = if (cargando) View.VISIBLE else View.GONE
        btnGuardarYPreguntas.isEnabled = !cargando
        btnGuardarYVolver.isEnabled = !cargando
    }

    private fun importarCodigosDesdeUri(uri: Uri) {
        try {
            val contenido = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val extraidos = CatalogoUnamad.extraerCodigosDesdeTexto(contenido)
            if (extraidos.isEmpty()) {
                Toast.makeText(this, "No se detectaron códigos estudiantiles en el archivo.", Toast.LENGTH_LONG).show()
                return
            }
            val existentes = CatalogoUnamad.extraerCodigosDesdeTexto(etCodigosPermitidos.text.toString())
            val combinados = (existentes + extraidos).distinct()
            etCodigosPermitidos.setText(combinados.joinToString(", "))
            Toast.makeText(this, "Se importaron ${extraidos.size} códigos (${combinados.size} en total).", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Error al leer archivo: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun pegarCodigosDesdePortapapeles() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        val textoPegado = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        if (textoPegado.isBlank()) {
            Toast.makeText(this, "El portapapeles está vacío. Copia primero los códigos desde Excel o Bloc de Notas.", Toast.LENGTH_SHORT).show()
            return
        }
        val extraidos = CatalogoUnamad.extraerCodigosDesdeTexto(textoPegado)
        if (extraidos.isEmpty()) {
            Toast.makeText(this, "No se encontraron códigos válidos en el texto copiado.", Toast.LENGTH_SHORT).show()
            return
        }
        val existentes = CatalogoUnamad.extraerCodigosDesdeTexto(etCodigosPermitidos.text.toString())
        val combinados = (existentes + extraidos).distinct()
        etCodigosPermitidos.setText(combinados.joinToString(", "))
        Toast.makeText(this, "${extraidos.size} códigos extraídos del portapapeles.", Toast.LENGTH_SHORT).show()
    }

    private fun actualizarContadorCodigos() {
        val lista = CatalogoUnamad.extraerCodigosDesdeTexto(etCodigosPermitidos.text.toString())
        tvContadorCodigos.text = if (lista.isEmpty()) {
            "Abierta a todos"
        } else {
            "${lista.size} códigos cargados"
        }
    }

    private fun cargarDatosParaEdicion(idEncuesta: String) {
        tvTituloPantalla.text = "Modificar Encuesta"
        mostrarCargando(true)
        FirebaseRepository.obtenerEncuestaPorId(idEncuesta) { encuesta ->
            if (isFinishing || isDestroyed) return@obtenerEncuestaPorId
            mostrarCargando(false)
            if (encuesta != null) {
                etTituloEncuesta.setText(encuesta.titulo)
                etDescripcionEncuesta.setText(encuesta.descripcion)
                etCodigosPermitidos.setText(encuesta.codigosPermitidos)
                actualizarContadorCodigos()
                val idxCarrera = CatalogoUnamad.OPCIONES_FILTRO_CARRERA.indexOfFirst {
                    it.equals(encuesta.carreraRestringida, ignoreCase = true)
                }
                spCarreraRestringida.setSelection(if (idxCarrera >= 0) idxCarrera else 0)
                swActiva.isChecked = encuesta.activa
                when (encuesta.categoria) {
                    "Satisfacción" -> cgCategoriaCrear.check(R.id.chipCrearSatisfaccion)
                    "Votación", "Votación Estudiantil" -> cgCategoriaCrear.check(R.id.chipCrearVotacion)
                    "General" -> cgCategoriaCrear.check(R.id.chipCrearGeneral)
                    else -> cgCategoriaCrear.check(R.id.chipCrearAcademica)
                }
            } else {
                Toast.makeText(this, "No se encontró la encuesta.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun configurarEventos() {
        btnBackCrear.setOnClickListener { finish() }

        btnImportarArchivoCodigos.setOnClickListener {
            selectorArchivoCodigos.launch("text/*")
        }

        btnPegarCodigos.setOnClickListener {
            pegarCodigosDesdePortapapeles()
        }

        etCodigosPermitidos.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                actualizarContadorCodigos()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnGuardarYPreguntas.setOnClickListener {
            guardarEncuesta { idGuardado ->
                val intent = Intent(this, GestionarPreguntasActivity::class.java).apply {
                    putExtra(MainActivity.EXTRA_ID_ENCUESTA, idGuardado)
                }
                startActivity(intent)
                finish()
            }
        }

        btnGuardarYVolver.setOnClickListener {
            guardarEncuesta {
                Toast.makeText(this, "Encuesta guardada en la nube con éxito.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }

        btnCancelar.setOnClickListener { finish() }
    }

    private fun guardarEncuesta(onExito: (String) -> Unit) {
        tilTituloEncuesta.error = null
        tilDescripcionEncuesta.error = null

        val titulo = etTituloEncuesta.text.toString().trim()
        val descripcion = etDescripcionEncuesta.text.toString().trim()
        val activa = swActiva.isChecked

        if (titulo.isEmpty()) {
            tilTituloEncuesta.error = "El título es obligatorio"
            etTituloEncuesta.requestFocus()
            return
        }

        if (titulo.length < 5) {
            tilTituloEncuesta.error = "El título debe contener al menos 5 caracteres"
            etTituloEncuesta.requestFocus()
            return
        }

        if (descripcion.isEmpty()) {
            tilDescripcionEncuesta.error = "La descripción u objetivo es obligatorio"
            etDescripcionEncuesta.requestFocus()
            return
        }

        val categoria = when (cgCategoriaCrear.checkedChipId) {
            R.id.chipCrearSatisfaccion -> "Satisfacción"
            R.id.chipCrearVotacion -> "Votación"
            R.id.chipCrearGeneral -> "General"
            else -> "Académica"
        }

        val carreraSel = if (spCarreraRestringida.selectedItemPosition <= 0) {
            "TODAS"
        } else {
            spCarreraRestringida.selectedItem?.toString() ?: "TODAS"
        }
        val codigosLimpios = CatalogoUnamad.extraerCodigosDesdeTexto(
            etCodigosPermitidos.text.toString()
        ).joinToString(", ")

        mostrarCargando(true)

        val idEdit = idEncuestaEdicion
        if (!idEdit.isNullOrBlank()) {
            FirebaseRepository.actualizarEncuesta(
                idEdit, titulo, descripcion, categoria, activa,
                { ok, err ->
                    if (isFinishing || isDestroyed) return@actualizarEncuesta
                    mostrarCargando(false)
                    if (ok) {
                        onExito(idEdit)
                    } else {
                        Toast.makeText(this, "Error al actualizar: $err", Toast.LENGTH_SHORT).show()
                    }
                },
                carreraRestringida = carreraSel,
                codigosPermitidos = codigosLimpios
            )
        } else {
            FirebaseRepository.crearEncuesta(
                titulo, descripcion, categoria, activa,
                { nuevoId, err ->
                    if (isFinishing || isDestroyed) return@crearEncuesta
                    mostrarCargando(false)
                    if (nuevoId != null) {
                        onExito(nuevoId)
                    } else {
                        Toast.makeText(this, "Error al guardar: $err", Toast.LENGTH_SHORT).show()
                    }
                },
                carreraRestringida = carreraSel,
                codigosPermitidos = codigosLimpios
            )
        }
    }
}
