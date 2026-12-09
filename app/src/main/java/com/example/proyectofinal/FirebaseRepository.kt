package com.example.proyectofinal

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.firestore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * ============================================================================
 * REPOSITORIO EN LA NUBE: FirebaseRepository (Cloud Firestore + Auth)
 * ============================================================================
 * Gestiona usuarios, encuestas, preguntas, votación única por UID y conteo
 * de resultados compartidos en tiempo real entre todos los dispositivos.
 */
object FirebaseRepository {

    private val db get() = Firebase.firestore
    private val auth get() = Firebase.auth

    private const val COL_USERS = "users"
    private const val COL_CODIGOS = "codigos_registrados"
    private const val COL_REPORTES = "reportes_suplantacion"
    private const val SUFIJO_CODIGO_OCUPADO = " ya está registrado por otro estudiante."
    private const val COL_CONFIG = "config"
    private const val DOC_APP_CONFIG = "app"
    private const val COL_ENCUESTAS = "encuestas"
    private const val SUB_VOTOS = "votos"
    private const val SUB_PAPELETAS = "papeletas"
    private const val MAX_BATCH_OPS = 450

    /** Se lanza dentro de la transacción de voto para abortarla con un mensaje claro. */
    private class VotoRechazadoException(mensaje: String) : Exception(mensaje)

    fun currentUid(): String? = auth.currentUser?.uid

    fun currentDisplayName(): String {
        val user = auth.currentUser ?: return "Usuario UNAMAD"
        return user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")
            ?: "Usuario UNAMAD"
    }

    // ========================================================================
    // PERFIL DE USUARIO (users/{uid})
    // ========================================================================

    fun guardarPerfilUsuario(
        uid: String,
        nombre: String,
        codigoUniversitario: String,
        email: String,
        carrera: String? = null,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val ref = db.collection(COL_USERS).document(uid)
        val codNormalizado = codigoUniversitario.trim().uppercase()

        fun construirData(snapActual: DocumentSnapshot, codigoFinal: String): HashMap<String, Any> {
            val fechaReg = snapActual.getLong("fechaRegistro") ?: System.currentTimeMillis()
            // La carrera solo puede fijarse una vez; después únicamente un admin puede corregirla.
            val carreraActual = snapActual.getString("carrera") ?: ""
            val carreraRecibida = carrera?.trim()?.ifBlank { null }
            val carreraFinal = if (carreraActual.isNotBlank()) carreraActual else carreraRecibida ?: ""
            return hashMapOf(
                "uid" to uid,
                "nombre" to nombre.trim().ifEmpty { "Usuario UNAMAD" },
                "codigoUniversitario" to codigoFinal,
                "carrera" to carreraFinal,
                "email" to email.trim(),
                "fechaRegistro" to fechaReg
            )
        }

        val procederGuardado = { snapActual: DocumentSnapshot, codigoFinal: String ->
            ref.set(construirData(snapActual, codigoFinal))
                .addOnSuccessListener { onComplete(true, null) }
                .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
        }

        // Reserva atómica: users/{uid} y codigos_registrados/{codigo} se escriben juntos.
        val reservarCodigoYGuardar = { snapActual: DocumentSnapshot, codigoFinal: String ->
            val data = construirData(snapActual, codigoFinal)
            val codigoRef = db.collection(COL_CODIGOS).document(codigoFinal)
            db.runTransaction { tx ->
                val codSnap = tx.get(codigoRef)
                val dueno = codSnap.getString("uid")
                if (codSnap.exists() && dueno != null && dueno != uid) {
                    "OCUPADO"
                } else {
                    tx.set(ref, data)
                    tx.set(
                        codigoRef,
                        hashMapOf(
                            "uid" to uid,
                            "fechaRegistro" to (data["fechaRegistro"] ?: System.currentTimeMillis())
                        )
                    )
                    "OK"
                }
            }
                .addOnSuccessListener { resultado ->
                    if (resultado == "OK") {
                        onComplete(true, null)
                    } else {
                        onComplete(false, mensajeCodigoOcupado(codigoFinal))
                    }
                }
                .addOnFailureListener { e ->
                    val ocupado = e is FirebaseFirestoreException &&
                        e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    onComplete(
                        false,
                        if (ocupado) {
                            mensajeCodigoOcupado(codigoFinal)
                        } else {
                            e.localizedMessage
                        }
                    )
                }
        }

        ref.get().addOnSuccessListener { snap ->
            val codigoExistente = snap.getString("codigoUniversitario")?.trim()?.uppercase() ?: ""

            // Regla de inmutabilidad: si ya tiene un código registrado, no se puede modificar jamás
            if (codigoExistente.isNotBlank()) {
                if (codNormalizado.isNotBlank() && codNormalizado != codigoExistente) {
                    onComplete(false, "Tu código universitario ($codigoExistente) ya fue registrado y no puede modificarse.")
                    return@addOnSuccessListener
                }
                procederGuardado(snap, codigoExistente)
                return@addOnSuccessListener
            }

            // Si aún no tiene código y está registrando uno nuevo por primera y única vez
            if (codNormalizado.isNotBlank()) {
                if (!Regex("^[0-9A-Z-]{4,20}$").matches(codNormalizado)) {
                    onComplete(false, "Ingresa un código universitario válido (4 a 20 caracteres alfanuméricos, sin espacios).")
                    return@addOnSuccessListener
                }
                // La unicidad del código la garantiza la reserva atómica en codigos_registrados.
                reservarCodigoYGuardar(snap, codNormalizado)
            } else {
                procederGuardado(snap, "")
            }
        }.addOnFailureListener { e ->
            onComplete(false, e.localizedMessage)
        }
    }

    private fun mensajeCodigoOcupado(codigo: String) =
        "El código universitario $codigo$SUFIJO_CODIGO_OCUPADO"

    /** El error de [guardarPerfilUsuario] dice que otra cuenta ya tiene ese código. */
    fun esErrorCodigoOcupado(error: String?): Boolean =
        error?.endsWith(SUFIJO_CODIGO_OCUPADO) == true

    /**
     * El estudiante verificó su código con la Intranet, pero otra cuenta ya lo tiene:
     * deja un reporte para que un admin lo revise. Uno por código y por cuenta.
     */
    fun reportarSuplantacion(
        codigo: String,
        nombre: String,
        carrera: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val user = auth.currentUser
        if (user == null) {
            onComplete(false, "Inicia sesión para enviar el reporte.")
            return
        }
        val codigoNormalizado = codigo.trim().uppercase()
        val datos = hashMapOf<String, Any>(
            "codigo" to codigoNormalizado,
            "uidReclamante" to user.uid,
            "nombre" to nombre.trim().ifBlank { user.displayName ?: "Usuario UNAMAD" }.take(120),
            "email" to (user.email ?: ""),
            "fecha" to FieldValue.serverTimestamp(),
            "estado" to "pendiente"
        )
        if (carrera.isNotBlank()) datos["carrera"] = carrera.trim().take(120)

        val ref = db.collection(COL_REPORTES).document("${codigoNormalizado}_${user.uid}")
        ref.get()
            .addOnSuccessListener { previo ->
                if (previo.exists()) {
                    onComplete(false, "Ya reportaste este código. Un administrador lo está revisando.")
                    return@addOnSuccessListener
                }
                ref.set(datos)
                    .addOnSuccessListener { onComplete(true, null) }
                    .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    fun obtenerPerfilUsuario(uid: String, onResult: (UsuarioPerfil?) -> Unit) {
        db.collection(COL_USERS).document(uid).get()
            .addOnSuccessListener { doc ->
                if (doc.exists()) {
                    onResult(
                        UsuarioPerfil(
                            uid = doc.getString("uid") ?: uid,
                            nombre = doc.getString("nombre") ?: "",
                            codigoUniversitario = doc.getString("codigoUniversitario") ?: "",
                            carrera = doc.getString("carrera") ?: "",
                            email = doc.getString("email") ?: "",
                            fechaRegistro = doc.getLong("fechaRegistro") ?: 0L
                        )
                    )
                } else {
                    onResult(null)
                }
            }
            .addOnFailureListener { onResult(null) }
    }

    // ========================================================================
    // ENCUESTAS (encuestas/{encuestaId})
    // ========================================================================


    fun listarEncuestas(
        filtro: String,
        onResult: (List<Encuesta>, Triple<Int, Int, Int>, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).get()
            .addOnSuccessListener { snapshot ->
                val todas = snapshot.documents.mapNotNull { doc ->
                    doc.data?.let { parsearEncuesta(doc.id, it) }
                }.sortedByDescending { it.fechaCreacion }

                if (todas.isEmpty()) {
                    onResult(emptyList(), Triple(0, 0, 0), null)
                    return@addOnSuccessListener
                }

                // totalVotos vive en el documento de la encuesta: no hace falta contar votos.
                val totalVotosGlobal = todas.sumOf { it.totalVotos }
                entregarListaFiltrada(todas, filtro, totalVotosGlobal, onResult)
            }
            .addOnFailureListener { e ->
                onResult(emptyList(), Triple(0, 0, 0), e.localizedMessage)
            }
    }

    private fun entregarListaFiltrada(
        todas: List<Encuesta>,
        filtro: String,
        totalVotosGlobal: Int,
        onResult: (List<Encuesta>, Triple<Int, Int, Int>, String?) -> Unit
    ) {
        val total = todas.size
        val activas = todas.count { it.activa }
        val filtradas = when (filtro) {
            "ACTIVAS" -> todas.filter { it.activa }
            "CERRADAS" -> todas.filter { !it.activa }
            else -> todas
        }
        onResult(filtradas, Triple(total, activas, totalVotosGlobal), null)
    }

    fun obtenerEncuestaPorId(encuestaId: String, onResult: (Encuesta?) -> Unit) {
        db.collection(COL_ENCUESTAS).document(encuestaId).get()
            .addOnSuccessListener { doc ->
                val data = doc.data
                if (doc.exists() && data != null) {
                    onResult(parsearEncuesta(doc.id, data))
                } else {
                    onResult(null)
                }
            }
            .addOnFailureListener { onResult(null) }
    }

    fun crearEncuesta(
        titulo: String,
        descripcion: String,
        categoria: String,
        activa: Boolean,
        onComplete: (String?, String?) -> Unit,
        carreraRestringida: String = "TODAS",
        codigosPermitidos: String = ""
    ) {
        val uid = currentUid()
        if (uid == null) {
            onComplete(null, "Sesión no iniciada.")
            return
        }
        val fecha = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val docRef = db.collection(COL_ENCUESTAS).document()
        val data: HashMap<String, Any> = hashMapOf(
            "titulo" to titulo.trim(),
            "descripcion" to descripcion.trim(),
            "categoria" to categoria,
            "activa" to activa,
            "fechaCreacion" to fecha,
            "creadorUid" to uid,
            "creadorNombre" to currentDisplayName(),
            "carreraRestringida" to carreraRestringida.ifBlank { "TODAS" },
            "codigosPermitidos" to codigosPermitidos.trim(),
            "codigosPermitidosLista" to CatalogoUnamad.extraerCodigosDesdeTexto(codigosPermitidos),
            "totalVotos" to 0L,
            "preguntas" to emptyList<Map<String, Any>>()
        )
        docRef.set(data)
            .addOnSuccessListener { onComplete(docRef.id, null) }
            .addOnFailureListener { e -> onComplete(null, e.localizedMessage) }
    }

    fun actualizarEncuesta(
        encuestaId: String,
        titulo: String,
        descripcion: String,
        categoria: String,
        activa: Boolean,
        onComplete: (Boolean, String?) -> Unit,
        carreraRestringida: String = "TODAS",
        codigosPermitidos: String = ""
    ) {
        val updates = hashMapOf<String, Any>(
            "titulo" to titulo.trim(),
            "descripcion" to descripcion.trim(),
            "categoria" to categoria,
            "activa" to activa,
            "carreraRestringida" to carreraRestringida.ifBlank { "TODAS" },
            "codigosPermitidos" to codigosPermitidos.trim(),
            "codigosPermitidosLista" to CatalogoUnamad.extraerCodigosDesdeTexto(codigosPermitidos)
        )
        db.collection(COL_ENCUESTAS).document(encuestaId).update(updates)
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    fun guardarPreguntasEncuesta(
        encuestaId: String,
        preguntas: List<Pregunta>,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val listaSerializada = preguntas.map { p ->
            hashMapOf(
                "id" to p.id,
                "texto" to p.texto,
                "tipo" to p.tipo,
                "alternativas" to p.alternativas.map { a ->
                    hashMapOf(
                        "id" to a.id,
                        "texto" to a.texto
                    )
                }
            )
        }
        db.collection(COL_ENCUESTAS).document(encuestaId).get()
            .addOnSuccessListener { doc ->
                val totalVotos = doc.getLong("totalVotos") ?: 0L
                if (doc.exists() && totalVotos > 0L) {
                    onComplete(
                        false,
                        "No se pueden modificar las preguntas: la encuesta ya tiene votos. Reinicia los votos primero."
                    )
                    return@addOnSuccessListener
                }
                db.collection(COL_ENCUESTAS).document(encuestaId)
                    .update("preguntas", listaSerializada)
                    .addOnSuccessListener { onComplete(true, null) }
                    .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    fun eliminarEncuesta(encuestaId: String, onComplete: (Boolean, String?) -> Unit) {
        reiniciarVotosEncuesta(encuestaId) { _, _ ->
            db.collection(COL_ENCUESTAS).document(encuestaId).delete()
                .addOnSuccessListener { onComplete(true, null) }
                .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
        }
    }

    /**
     * Carga 2 encuestas institucionales de demostración en Cloud Firestore
     * asignadas al usuario actual como creador.
     */
    fun sembrarEncuestasDemo(onComplete: (Boolean, String?) -> Unit) {
        val uid = currentUid()
        if (uid == null) {
            onComplete(false, "Sesión no iniciada.")
            return
        }
        val autor = currentDisplayName()
        val fecha = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

        val enc1Ref = db.collection(COL_ENCUESTAS).document()
        val p1_1 = UUID.randomUUID().toString()
        val a1_1_1 = UUID.randomUUID().toString()
        val a1_1_2 = UUID.randomUUID().toString()
        val a1_1_3 = UUID.randomUUID().toString()

        val p1_2 = UUID.randomUUID().toString()
        val a1_2_1 = UUID.randomUUID().toString()
        val a1_2_2 = UUID.randomUUID().toString()
        val a1_2_3 = UUID.randomUUID().toString()

        val enc1Data = hashMapOf(
            "titulo" to "Elección de Delegado Estudiantil EPISI 2026-II",
            "descripcion" to "Proceso democrático de elección del representante estudiantil para el semestre académico actual.",
            "categoria" to "Votación",
            "activa" to true,
            "fechaCreacion" to fecha,
            "creadorUid" to uid,
            "creadorNombre" to autor,
            "preguntas" to listOf(
                hashMapOf(
                    "id" to p1_1,
                    "texto" to "Seleccione a su candidato preferido para Delegado General EPISI:",
                    "tipo" to "UNICA",
                    "alternativas" to listOf(
                        hashMapOf("id" to a1_1_1, "texto" to "Lista 1: Innovación y Liderazgo"),
                        hashMapOf("id" to a1_1_2, "texto" to "Lista 2: Unidad y Transparencia"),
                        hashMapOf("id" to a1_1_3, "texto" to "Voto en Blanco")
                    )
                ),
                hashMapOf(
                    "id" to p1_2,
                    "texto" to "¿Qué propuesta considera más urgente para el semestre?",
                    "tipo" to "UNICA",
                    "alternativas" to listOf(
                        hashMapOf("id" to a1_2_1, "texto" to "Talleres prácticos de desarrollo móvil y cloud"),
                        hashMapOf("id" to a1_2_2, "texto" to "Renovación de laboratorios de cómputo"),
                        hashMapOf("id" to a1_2_3, "texto" to "Feria tecnológica y hackathon amazónica")
                    )
                )
            )
        )

        val enc2Ref = db.collection(COL_ENCUESTAS).document()
        val p2_1 = UUID.randomUUID().toString()
        val enc2Data = hashMapOf(
            "titulo" to "Encuesta de Satisfacción de Servicios Académicos UNAMAD",
            "descripcion" to "Evaluación general sobre la calidad académica, laboratorios y conectividad en el campus universitario.",
            "categoria" to "Satisfacción",
            "activa" to true,
            "fechaCreacion" to fecha,
            "creadorUid" to uid,
            "creadorNombre" to autor,
            "preguntas" to listOf(
                hashMapOf(
                    "id" to p2_1,
                    "texto" to "¿Cómo califica la calidad de los laboratorios y servicios recibidos?",
                    "tipo" to "UNICA",
                    "alternativas" to listOf(
                        hashMapOf("id" to UUID.randomUUID().toString(), "texto" to "Excelente"),
                        hashMapOf("id" to UUID.randomUUID().toString(), "texto" to "Bueno"),
                        hashMapOf("id" to UUID.randomUUID().toString(), "texto" to "Regular"),
                        hashMapOf("id" to UUID.randomUUID().toString(), "texto" to "Por mejorar")
                    )
                )
            )
        )

        val batch = db.batch()
        batch.set(enc1Ref, enc1Data)
        batch.set(enc2Ref, enc2Data)
        batch.commit()
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // VOTACIÓN ÚNICA POR UID Y RESULTADOS EN TIEMPO REAL
    // ========================================================================

    fun yaVotoUsuario(encuestaId: String, uid: String, onResult: (Boolean) -> Unit) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_VOTOS).document(uid).get()
            .addOnSuccessListener { doc -> onResult(doc.exists()) }
            .addOnFailureListener { onResult(false) }
    }

    fun registrarVoto(
        encuestaId: String,
        participante: String,
        respuestasPorPregunta: Map<String, List<String>>,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val uid = currentUid()
        if (uid == null) {
            onComplete(false, "Sesión no iniciada.")
            return
        }
        val encuestaRef = db.collection(COL_ENCUESTAS).document(encuestaId)
        val votoRef = encuestaRef.collection(SUB_VOTOS).document(uid)
        val nombreParticipante = participante.trim()

        // Un voto son tres escrituras atómicas: quién votó, qué se votó y el contador totalVotos.
        db.runTransaction { tx ->
            val encuestaSnap = tx.get(encuestaRef)
            if (!encuestaSnap.exists()) {
                throw VotoRechazadoException("Encuesta no encontrada.")
            }
            if (tx.get(votoRef).exists()) {
                throw VotoRechazadoException("Ya registraste tu voto en esta encuesta.")
            }

            val n = (encuestaSnap.getLong("totalVotos") ?: 0L) + 1L
            tx.set(votoRef, hashMapOf("uid" to uid, "participante" to nombreParticipante))
            tx.set(
                encuestaRef.collection(SUB_PAPELETAS).document(n.toString()),
                hashMapOf("respuestas" to respuestasPorPregunta)
            )
            tx.update(encuestaRef, "totalVotos", n)
            Unit
        }
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e ->
                val causa = generateSequence<Throwable>(e) { it.cause }
                    .filterIsInstance<VotoRechazadoException>()
                    .firstOrNull()
                onComplete(false, causa?.message ?: e.localizedMessage)
            }
    }

    fun reiniciarVotosEncuesta(encuestaId: String, onComplete: (Boolean, String?) -> Unit) {
        val encuestaRef = db.collection(COL_ENCUESTAS).document(encuestaId)
        // Primero hay que leer el estado actual: al terminar se restaura `activa`.
        encuestaRef.get()
            .addOnSuccessListener { encuestaSnap ->
                if (!encuestaSnap.exists()) {
                    onComplete(false, "Encuesta no encontrada.")
                    return@addOnSuccessListener
                }
                val activaPrevia = encuestaSnap.getBoolean("activa") ?: false

                // Las reglas prohíben borrar votos o papeletas con totalVotos > 0.
                val resetContador = hashMapOf<String, Any>(
                    "totalVotos" to 0L,
                    "activa" to false
                )
                encuestaRef.update(resetContador)
                    .addOnSuccessListener {
                        borrarColeccionEnLotes(encuestaRef.collection(SUB_VOTOS)) { okVotos, errVotos ->
                            if (!okVotos) {
                                onComplete(false, errVotos)
                            } else {
                                borrarColeccionEnLotes(encuestaRef.collection(SUB_PAPELETAS)) { okPapeletas, errPapeletas ->
                                    if (!okPapeletas) {
                                        onComplete(false, errPapeletas)
                                    } else {
                                        encuestaRef.update("activa", activaPrevia)
                                            .addOnSuccessListener { onComplete(true, null) }
                                            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
                                    }
                                }
                            }
                        }
                    }
                    .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    private fun borrarColeccionEnLotes(
        coleccion: CollectionReference,
        onComplete: (Boolean, String?) -> Unit
    ) {
        coleccion.get()
            .addOnSuccessListener { snap ->
                if (snap.isEmpty) {
                    onComplete(true, null)
                    return@addOnSuccessListener
                }
                // Firestore limita el WriteBatch a 500 operaciones: borramos en lotes de 450.
                val lotes = snap.documents.map { it.reference }.chunked(MAX_BATCH_OPS)
                ejecutarLotesBorradoSecuencial(lotes, 0, onComplete)
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    private fun ejecutarLotesBorradoSecuencial(
        lotes: List<List<DocumentReference>>,
        indice: Int,
        onComplete: (Boolean, String?) -> Unit
    ) {
        if (indice >= lotes.size) {
            onComplete(true, null)
            return
        }
        val batch = db.batch()
        for (ref in lotes[indice]) {
            batch.delete(ref)
        }
        batch.commit()
            .addOnSuccessListener {
                ejecutarLotesBorradoSecuencial(lotes, indice + 1, onComplete)
            }
            .addOnFailureListener { e ->
                onComplete(false, e.localizedMessage ?: "Error al ejecutar lote de borrado.")
            }
    }

    fun obtenerResultados(
        encuestaId: String,
        onResult: (Encuesta?, List<PreguntaEstadistica>, List<ParticipanteRegistro>, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId).get()
            .addOnSuccessListener { doc ->
                val data = doc.data
                if (!doc.exists() || data == null) {
                    onResult(null, emptyList(), emptyList(), "Encuesta no encontrada.")
                    return@addOnSuccessListener
                }
                val encuesta = parsearEncuesta(doc.id, data)

                // Solo se leen papeletas (qué se votó): los conteos no dependen de quién votó.
                db.collection(COL_ENCUESTAS).document(encuestaId)
                    .collection(SUB_PAPELETAS).get()
                    .addOnSuccessListener { pSnap ->
                        val conteo = HashMap<String, Int>()

                        for (pDoc in pSnap.documents) {
                            val respMap = pDoc.get("respuestas") as? Map<*, *> ?: continue
                            for (listaRaw in respMap.values) {
                                val listaIds = listaRaw as? List<*> ?: continue
                                for (altIdAny in listaIds) {
                                    val altId = altIdAny as? String ?: continue
                                    conteo[altId] = (conteo[altId] ?: 0) + 1
                                }
                            }
                        }

                        encuesta.totalVotos = pSnap.size()
                        val stats = encuesta.preguntas.map { pregunta ->
                            val altsConVotos = pregunta.alternativas.map { alt ->
                                alt.copy(votos = conteo[alt.id] ?: 0)
                            }
                            val totalVotosP = altsConVotos.sumOf { it.votos }
                            val maxVotos = if (totalVotosP > 0) altsConVotos.maxOf { it.votos } else 0
                            val altsEst = altsConVotos.map { alt ->
                                val pct = if (totalVotosP > 0) (alt.votos.toFloat() / totalVotosP) * 100f else 0f
                                val ganadora = totalVotosP > 0 && alt.votos == maxVotos && alt.votos > 0
                                AlternativaEstadistica(alt.id, alt.texto, alt.votos, pct, ganadora)
                            }
                            PreguntaEstadistica(pregunta, totalVotosP, altsEst)
                        }

                        // La lista de quién votó solo la pueden leer el creador y los admins.
                        db.collection(COL_ENCUESTAS).document(encuestaId)
                            .collection(SUB_VOTOS).get()
                            .addOnSuccessListener { vSnap ->
                                val participantes = vSnap.documents.map { vDoc ->
                                    ParticipanteRegistro(
                                        uid = vDoc.getString("uid") ?: vDoc.id,
                                        nombre = vDoc.getString("participante") ?: "Usuario",
                                        fechaVoto = ""
                                    )
                                }.sortedBy { it.nombre.lowercase(Locale.getDefault()) }
                                onResult(encuesta, stats, participantes, null)
                            }
                            .addOnFailureListener {
                                // Estudiante sin permiso para ver el padrón: lista vacía, sin error.
                                onResult(encuesta, stats, emptyList(), null)
                            }
                    }
                    .addOnFailureListener { e ->
                        onResult(encuesta, emptyList(), emptyList(), e.localizedMessage)
                    }
            }
            .addOnFailureListener { e ->
                onResult(null, emptyList(), emptyList(), e.localizedMessage)
            }
    }

    /**
     * Lee la configuración global `config/app` para saber si solo los administradores
     * pueden crear encuestas nuevas. Si el documento no existe, retorna `false`.
     */
    fun obtenerSoloAdminsCreanEncuestas(onResult: (Boolean) -> Unit) {
        db.collection(COL_CONFIG).document(DOC_APP_CONFIG).get()
            .addOnSuccessListener { doc ->
                onResult(doc.getBoolean("soloAdminsCreanEncuestas") == true)
            }
            .addOnFailureListener {
                onResult(false)
            }
    }
}
