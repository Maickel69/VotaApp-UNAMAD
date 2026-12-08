package com.example.proyectofinal

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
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
    private const val COL_ENCUESTAS = "encuestas"
    private const val SUB_VOTOS = "votos"
    private const val MAX_BATCH_OPS = 450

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
            val carreraFinal = carrera?.trim()?.ifBlank { null } ?: snapActual.getString("carrera") ?: ""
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
                        onComplete(false, "El código universitario $codigoFinal ya está registrado por otro estudiante.")
                    }
                }
                .addOnFailureListener { e ->
                    val ocupado = e is FirebaseFirestoreException &&
                        e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    onComplete(
                        false,
                        if (ocupado) {
                            "El código universitario $codigoFinal ya está registrado por otro estudiante."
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
                // Compatibilidad durante la migración: aún puede haber códigos solo en users/.
                db.collection(COL_USERS)
                    .whereEqualTo("codigoUniversitario", codNormalizado)
                    .get()
                    .addOnSuccessListener { querySnap ->
                        val ocupadoPorOtro = querySnap.documents.any { it.id != uid }
                        if (ocupadoPorOtro) {
                            onComplete(false, "El código universitario $codNormalizado ya está registrado por otro estudiante.")
                        } else {
                            reservarCodigoYGuardar(snap, codNormalizado)
                        }
                    }
                    .addOnFailureListener { e ->
                        onComplete(false, "No se pudo verificar disponibilidad del código: ${e.localizedMessage}")
                    }
            } else {
                procederGuardado(snap, "")
            }
        }.addOnFailureListener { e ->
            onComplete(false, e.localizedMessage)
        }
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

                // Contar votos con AggregateQuery: el servidor cuenta sin descargar los documentos.
                // Nota: count() respeta las reglas; si votos pasa a ser privado, habrá que leer
                // el agregado resumen/conteo en su lugar.
                var pendientes = todas.size
                var totalVotosGlobal = 0

                for (enc in todas) {
                    db.collection(COL_ENCUESTAS).document(enc.id)
                        .collection(SUB_VOTOS).count().get(AggregateSource.SERVER)
                        .addOnSuccessListener { agg ->
                            val conteo = agg.count.toInt()
                            enc.totalVotos = conteo
                            totalVotosGlobal += conteo
                            pendientes--
                            if (pendientes == 0) {
                                entregarListaFiltrada(todas, filtro, totalVotosGlobal, onResult)
                            }
                        }
                        .addOnFailureListener {
                            pendientes--
                            if (pendientes == 0) {
                                entregarListaFiltrada(todas, filtro, totalVotosGlobal, onResult)
                            }
                        }
                }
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
                    val enc = parsearEncuesta(doc.id, data)
                    db.collection(COL_ENCUESTAS).document(encuestaId)
                        .collection(SUB_VOTOS).count().get(AggregateSource.SERVER)
                        .addOnSuccessListener { agg ->
                            enc.totalVotos = agg.count.toInt()
                            onResult(enc)
                        }
                        .addOnFailureListener { onResult(enc) }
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
        val data = hashMapOf(
            "titulo" to titulo.trim(),
            "descripcion" to descripcion.trim(),
            "categoria" to categoria,
            "activa" to activa,
            "fechaCreacion" to fecha,
            "creadorUid" to uid,
            "creadorNombre" to currentDisplayName(),
            "carreraRestringida" to carreraRestringida.ifBlank { "TODAS" },
            "codigosPermitidos" to codigosPermitidos.trim(),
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
            "codigosPermitidos" to codigosPermitidos.trim()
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
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .update("preguntas", listaSerializada)
            .addOnSuccessListener { onComplete(true, null) }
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
        val fechaVoto = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val votoRef = db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_VOTOS).document(uid)

        val data = hashMapOf(
            "uid" to uid,
            "participante" to participante.trim(),
            "fechaVoto" to fechaVoto,
            "respuestas" to respuestasPorPregunta
        )
        votoRef.set(data)
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    fun reiniciarVotosEncuesta(encuestaId: String, onComplete: (Boolean, String?) -> Unit) {
        val votosRef = db.collection(COL_ENCUESTAS).document(encuestaId).collection(SUB_VOTOS)
        votosRef.get()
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

                db.collection(COL_ENCUESTAS).document(encuestaId)
                    .collection(SUB_VOTOS).get()
                    .addOnSuccessListener { vSnap ->
                        val conteo = HashMap<String, Int>()
                        val participantes = ArrayList<ParticipanteRegistro>()

                        for (vDoc in vSnap.documents) {
                            val nombre = vDoc.getString("participante") ?: "Usuario"
                            val fecha = vDoc.getString("fechaVoto") ?: ""
                            participantes.add(ParticipanteRegistro(vDoc.id, nombre, fecha))

                            val respMap = vDoc.get("respuestas") as? Map<*, *> ?: continue
                            for (listaRaw in respMap.values) {
                                val listaIds = listaRaw as? List<*> ?: continue
                                for (altIdAny in listaIds) {
                                    val altId = altIdAny as? String ?: continue
                                    conteo[altId] = (conteo[altId] ?: 0) + 1
                                }
                            }
                        }

                        encuesta.totalVotos = participantes.size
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

                        onResult(encuesta, stats, participantes.sortedByDescending { it.fechaVoto }, null)
                    }
                    .addOnFailureListener { e ->
                        onResult(encuesta, emptyList(), emptyList(), e.localizedMessage)
                    }
            }
            .addOnFailureListener { e ->
                onResult(null, emptyList(), emptyList(), e.localizedMessage)
            }
    }
}
