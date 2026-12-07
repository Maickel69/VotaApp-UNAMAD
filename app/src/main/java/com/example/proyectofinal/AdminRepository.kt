package com.example.proyectofinal

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * ============================================================================
 * REPOSITORIO ADMINISTRATIVO EN LA NUBE: AdminRepository
 * ============================================================================
 * Opera sobre las colecciones compartidas de Cloud Firestore:
 * - `admins/{uid}`: lista blanca de administradores autorizados
 * - `users/{uid}`: padrón de estudiantes registrados
 * - `encuestas/{encuestaId}` y subcolección `encuestas/{encuestaId}/votos/{uid}`
 */
object AdminRepository {

    private val db get() = Firebase.firestore
    private val auth get() = Firebase.auth

    private const val COL_ADMINS = "admins"
    private const val COL_USERS = "users"
    private const val COL_ENCUESTAS = "encuestas"
    private const val SUB_VOTOS = "votos"
    private const val MAX_BATCH_OPS = 450

    fun currentUid(): String? = auth.currentUser?.uid

    fun currentEmail(): String = auth.currentUser?.email.orEmpty()

    fun currentDisplayName(): String {
        val user = auth.currentUser ?: return "Administrador UNAMAD"
        return user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")
            ?: "Administrador UNAMAD"
    }

    fun signOut() {
        auth.signOut()
    }

    // ========================================================================
    // VERIFICACIÓN DE ACCESO ADMINISTRADOR (admins/{uid})
    // ========================================================================

    /**
     * Verifica si el usuario autenticado está registrado en `admins/{uid}`.
     * Solo retorna `true` si el documento existe en Cloud Firestore.
     */
    fun verificarAccesoAdmin(uid: String, onResult: (Boolean, String?) -> Unit) {
        val limpio = uid.trim()
        if (limpio.isEmpty()) {
            onResult(false, "UID inválido.")
            return
        }
        db.collection(COL_ADMINS).document(limpio).get()
            .addOnSuccessListener { doc ->
                onResult(doc.exists(), null)
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "No se pudo verificar permisos de administrador.")
            }
    }

    // ========================================================================
    // DASHBOARD GLOBAL (TODAS LAS ENCUESTAS + TODOS LOS USUARIOS)
    // ========================================================================

    /**
     * Carga TODAS las encuestas (`encuestas`) con su conteo de votos en `votos`
     * y TODOS los estudiantes (`users`) ordenados por `fechaRegistro` descendente.
     */
    fun cargarDashboardAdmin(onResult: (AdminDashboardData?, String?) -> Unit) {
        val encuestasTask = db.collection(COL_ENCUESTAS).get()
        val usuariosTask = db.collection(COL_USERS).get()

        Tasks.whenAllComplete(encuestasTask, usuariosTask)
            .addOnSuccessListener {
                if (!encuestasTask.isSuccessful) {
                    val err = encuestasTask.exception?.localizedMessage
                        ?: "Error al cargar las encuestas."
                    onResult(null, err)
                    return@addOnSuccessListener
                }
                if (!usuariosTask.isSuccessful) {
                    val err = usuariosTask.exception?.localizedMessage
                        ?: "Error al cargar los estudiantes."
                    onResult(null, err)
                    return@addOnSuccessListener
                }

                val encuestasSnap = encuestasTask.result
                val usuariosSnap = usuariosTask.result

                val estudiantes = usuariosSnap.documents
                    .map { parsearUsuario(it) }
                    .sortedByDescending { it.fechaRegistro }

                val encuestas = encuestasSnap.documents
                    .mapNotNull { doc -> doc.data?.let { parsearEncuesta(doc.id, it) } }
                    .sortedByDescending { it.fechaCreacion }

                if (encuestas.isEmpty()) {
                    val kpis = AdminKpis(
                        totalEncuestas = 0,
                        encuestasActivas = 0,
                        totalVotos = 0,
                        totalEstudiantes = estudiantes.size
                    )
                    onResult(AdminDashboardData(emptyList(), estudiantes, kpis), null)
                    return@addOnSuccessListener
                }

                val votosTasks: List<Pair<Encuesta, Task<QuerySnapshot>>> = encuestas.map { enc ->
                    enc to db.collection(COL_ENCUESTAS)
                        .document(enc.id)
                        .collection(SUB_VOTOS)
                        .get()
                }

                Tasks.whenAllComplete(votosTasks.map { it.second })
                    .addOnSuccessListener {
                        var totalVotosGlobal = 0
                        for ((enc, task) in votosTasks) {
                            val count = if (task.isSuccessful) task.result.size() else 0
                            enc.totalVotos = count
                            totalVotosGlobal += count
                        }
                        val kpis = AdminKpis(
                            totalEncuestas = encuestas.size,
                            encuestasActivas = encuestas.count { it.activa },
                            totalVotos = totalVotosGlobal,
                            totalEstudiantes = estudiantes.size
                        )
                        onResult(AdminDashboardData(encuestas, estudiantes, kpis), null)
                    }
                    .addOnFailureListener { e ->
                        onResult(null, e.localizedMessage ?: "Error al contar votos de encuestas.")
                    }
            }
            .addOnFailureListener { e ->
                onResult(null, e.localizedMessage ?: "Error al cargar el panel administrativo.")
            }
    }

    // ========================================================================
    // CRUD DE ENCUESTAS Y PREGUNTAS
    // ========================================================================

    fun obtenerEncuestaPorId(encuestaId: String, onResult: (Encuesta?, String?) -> Unit) {
        db.collection(COL_ENCUESTAS).document(encuestaId).get()
            .addOnSuccessListener { doc ->
                val data = doc.data
                if (!doc.exists() || data == null) {
                    onResult(null, "Encuesta no encontrada.")
                    return@addOnSuccessListener
                }
                val encuesta = parsearEncuesta(doc.id, data)
                db.collection(COL_ENCUESTAS).document(encuestaId)
                    .collection(SUB_VOTOS).get()
                    .addOnSuccessListener { vSnap ->
                        encuesta.totalVotos = vSnap.size()
                        onResult(encuesta, null)
                    }
                    .addOnFailureListener {
                        onResult(encuesta, null)
                    }
            }
            .addOnFailureListener { e ->
                onResult(null, e.localizedMessage ?: "Error al obtener encuesta.")
            }
    }

    /**
     * Crea una nueva encuesta si `encuestaId` es nulo/vacío, o actualiza la existente.
     * Si `preguntas` no es nulo, también persiste la lista de preguntas en el mismo documento.
     */
    fun crearOActualizarEncuesta(
        encuestaId: String?,
        titulo: String,
        descripcion: String,
        categoria: String,
        activa: Boolean,
        carreraRestringida: String = "TODAS",
        codigosPermitidos: String = "",
        preguntas: List<Pregunta>? = null,
        onComplete: (String?, String?) -> Unit
    ) {
        val tituloLimpio = titulo.trim()
        if (tituloLimpio.isEmpty()) {
            onComplete(null, "El título de la encuesta es obligatorio.")
            return
        }

        val carreraFinal = carreraRestringida.trim().ifBlank { "TODAS" }
        val categoriaFinal = categoria.trim().ifBlank { "General" }

        if (encuestaId.isNullOrBlank()) {
            val uid = currentUid()
            if (uid == null) {
                onComplete(null, "Sesión no iniciada.")
                return
            }
            val fecha = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
            val docRef = db.collection(COL_ENCUESTAS).document()
            val data = hashMapOf<String, Any>(
                "titulo" to tituloLimpio,
                "descripcion" to descripcion.trim(),
                "categoria" to categoriaFinal,
                "activa" to activa,
                "fechaCreacion" to fecha,
                "creadorUid" to uid,
                "creadorNombre" to currentDisplayName(),
                "carreraRestringida" to carreraFinal,
                "codigosPermitidos" to codigosPermitidos.trim(),
                "preguntas" to serializarPreguntas(preguntas ?: emptyList())
            )
            docRef.set(data)
                .addOnSuccessListener { onComplete(docRef.id, null) }
                .addOnFailureListener { e -> onComplete(null, e.localizedMessage) }
        } else {
            val updates = hashMapOf<String, Any>(
                "titulo" to tituloLimpio,
                "descripcion" to descripcion.trim(),
                "categoria" to categoriaFinal,
                "activa" to activa,
                "carreraRestringida" to carreraFinal,
                "codigosPermitidos" to codigosPermitidos.trim()
            )
            if (preguntas != null) {
                updates["preguntas"] = serializarPreguntas(preguntas)
            }
            db.collection(COL_ENCUESTAS).document(encuestaId).update(updates)
                .addOnSuccessListener { onComplete(encuestaId, null) }
                .addOnFailureListener { e -> onComplete(null, e.localizedMessage) }
        }
    }

    fun cambiarEstadoEncuesta(
        encuestaId: String,
        activa: Boolean,
        onComplete: (Boolean, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .update("activa", activa)
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    fun guardarPreguntas(
        encuestaId: String,
        preguntas: List<Pregunta>,
        onComplete: (Boolean, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .update("preguntas", serializarPreguntas(preguntas))
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // REINICIO DE VOTOS Y ELIMINACIÓN EN LOTES (MAX 450 OPS POR WRITEBATCH)
    // ========================================================================

    fun reiniciarVotosEncuesta(
        encuestaId: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_VOTOS).get()
            .addOnSuccessListener { snap ->
                val refs = snap.documents.map { it.reference }
                eliminarReferenciasEnLotes(refs, onComplete)
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    /**
     * Elimina primero todos los documentos de la subcolección `votos` en lotes de
     * máximo 450 operaciones y, al terminar, borra el documento padre de `encuestas`.
     */
    fun eliminarEncuestaCompleta(
        encuestaId: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val encuestaRef = db.collection(COL_ENCUESTAS).document(encuestaId)
        encuestaRef.collection(SUB_VOTOS).get()
            .addOnSuccessListener { snap ->
                val votoRefs = snap.documents.map { it.reference }
                eliminarReferenciasEnLotes(votoRefs) { ok, err ->
                    if (!ok) {
                        onComplete(false, err)
                        return@eliminarReferenciasEnLotes
                    }
                    val batchFinal = db.batch()
                    batchFinal.delete(encuestaRef)
                    batchFinal.commit()
                        .addOnSuccessListener { onComplete(true, null) }
                        .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
                }
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    private fun eliminarReferenciasEnLotes(
        refs: List<DocumentReference>,
        onComplete: (Boolean, String?) -> Unit
    ) {
        if (refs.isEmpty()) {
            onComplete(true, null)
            return
        }
        val lotes = refs.chunked(MAX_BATCH_OPS)
        ejecutarLotesBorradoSecuencial(lotes, 0, onComplete)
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

    // ========================================================================
    // AUDITORÍA DE VOTOS Y MODERACIÓN INDIVIDUAL
    // ========================================================================

    fun listarVotosEncuesta(
        encuestaId: String,
        onResult: (List<VotoAuditoria>, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_VOTOS).get()
            .addOnSuccessListener { vSnap ->
                val votos = vSnap.documents
                    .map { parsearVoto(it) }
                    .sortedByDescending { it.fechaVoto }
                onResult(votos, null)
            }
            .addOnFailureListener { e ->
                onResult(emptyList(), e.localizedMessage ?: "Error al listar votos.")
            }
    }

    fun obtenerAuditoriaEncuesta(
        encuestaId: String,
        onResult: (AuditoriaEncuestaData?, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId).get()
            .addOnSuccessListener { doc ->
                val data = doc.data
                if (!doc.exists() || data == null) {
                    onResult(null, "Encuesta no encontrada.")
                    return@addOnSuccessListener
                }
                val encuesta = parsearEncuesta(doc.id, data)
                listarVotosEncuesta(encuestaId) { votos, err ->
                    if (err != null) {
                        onResult(null, err)
                        return@listarVotosEncuesta
                    }
                    val conteo = HashMap<String, Int>()
                    for (voto in votos) {
                        for (listaIds in voto.respuestas.values) {
                            for (altId in listaIds) {
                                conteo[altId] = (conteo[altId] ?: 0) + 1
                            }
                        }
                    }

                    encuesta.totalVotos = votos.size
                    val estadisticas = encuesta.preguntas.map { pregunta ->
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

                    onResult(AuditoriaEncuestaData(encuesta, estadisticas, votos), null)
                }
            }
            .addOnFailureListener { e ->
                onResult(null, e.localizedMessage ?: "Error al cargar auditoría.")
            }
    }

    fun eliminarVotoIndividual(
        encuestaId: String,
        voterUid: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_VOTOS).document(voterUid)
            .delete()
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // GESTIÓN DE ESTUDIANTES (users/{uid})
    // ========================================================================

    fun actualizarPerfilEstudiante(
        uid: String,
        nombre: String,
        codigo: String,
        carrera: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val uidLimpio = uid.trim()
        if (uidLimpio.isEmpty()) {
            onComplete(false, "UID de estudiante inválido.")
            return
        }
        val nombreLimpio = nombre.trim().ifEmpty { "Usuario UNAMAD" }
        val codigoNormalizado = codigo.trim().uppercase()
        val carreraNormalizada = CatalogoUnamad.normalizarCarrera(carrera)

        val ejecutarGuardado = {
            val updates = hashMapOf<String, Any>(
                "uid" to uidLimpio,
                "nombre" to nombreLimpio,
                "codigoUniversitario" to codigoNormalizado,
                "carrera" to carreraNormalizada
            )
            db.collection(COL_USERS).document(uidLimpio)
                .set(updates, SetOptions.merge())
                .addOnSuccessListener { onComplete(true, null) }
                .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
        }

        if (codigoNormalizado.isNotBlank()) {
            if (!Regex("^[0-9A-Z-]{4,20}$").matches(codigoNormalizado)) {
                onComplete(false, "El código universitario debe tener entre 4 y 20 caracteres alfanuméricos sin espacios.")
                return
            }
            db.collection(COL_USERS)
                .whereEqualTo("codigoUniversitario", codigoNormalizado)
                .get()
                .addOnSuccessListener { querySnap ->
                    val ocupadoPorOtro = querySnap.documents.any { it.id != uidLimpio }
                    if (ocupadoPorOtro) {
                        onComplete(false, "El código $codigoNormalizado ya está asignado a otro estudiante.")
                    } else {
                        ejecutarGuardado()
                    }
                }
                .addOnFailureListener { e ->
                    onComplete(false, "No se pudo validar el código: ${e.localizedMessage}")
                }
        } else {
            ejecutarGuardado()
        }
    }

    fun eliminarPerfilEstudiante(
        uid: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        db.collection(COL_USERS).document(uid.trim())
            .delete()
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // PARSERS Y SERIALIZADORES COMPATIBLES CON :app
    // ========================================================================

    private fun parsearUsuario(doc: DocumentSnapshot): UsuarioPerfil {
        return UsuarioPerfil(
            uid = doc.getString("uid")?.takeIf { it.isNotBlank() } ?: doc.id,
            nombre = doc.getString("nombre") ?: "",
            codigoUniversitario = doc.getString("codigoUniversitario") ?: "",
            carrera = doc.getString("carrera") ?: "",
            email = doc.getString("email") ?: "",
            fechaRegistro = doc.getLong("fechaRegistro") ?: 0L
        )
    }

    private fun parsearEncuesta(id: String, data: Map<String, Any?>): Encuesta {
        val rawPreguntas = (data["preguntas"] as? List<*>) ?: emptyList<Any>()
        val preguntas = rawPreguntas.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val rawAlts = (map["alternativas"] as? List<*>) ?: emptyList<Any>()
            val alts = rawAlts.mapNotNull { aItem ->
                val aMap = aItem as? Map<*, *> ?: return@mapNotNull null
                Alternativa(
                    id = aMap["id"] as? String ?: UUID.randomUUID().toString(),
                    texto = aMap["texto"] as? String ?: ""
                )
            }
            Pregunta(
                id = map["id"] as? String ?: UUID.randomUUID().toString(),
                texto = map["texto"] as? String ?: "",
                tipo = map["tipo"] as? String ?: "UNICA",
                alternativas = alts
            )
        }

        return Encuesta(
            id = id,
            titulo = data["titulo"] as? String ?: "",
            descripcion = data["descripcion"] as? String ?: "",
            categoria = data["categoria"] as? String ?: "General",
            activa = data["activa"] as? Boolean ?: true,
            fechaCreacion = data["fechaCreacion"] as? String ?: "",
            creadorUid = data["creadorUid"] as? String ?: "",
            creadorNombre = data["creadorNombre"] as? String ?: "Usuario",
            carreraRestringida = data["carreraRestringida"] as? String ?: "TODAS",
            codigosPermitidos = data["codigosPermitidos"] as? String ?: "",
            preguntas = preguntas,
            totalPreguntas = preguntas.size
        )
    }

    private fun parsearVoto(doc: DocumentSnapshot): VotoAuditoria {
        val uid = doc.getString("uid")?.takeIf { it.isNotBlank() } ?: doc.id
        val participante = doc.getString("participante") ?: "Usuario"
        val fechaVoto = doc.getString("fechaVoto") ?: ""
        val respuestasParsed = LinkedHashMap<String, List<String>>()
        val respMap = doc.get("respuestas") as? Map<*, *>
        if (respMap != null) {
            for ((k, v) in respMap) {
                val preguntaId = k as? String ?: continue
                val listaIds = (v as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                respuestasParsed[preguntaId] = listaIds
            }
        }
        return VotoAuditoria(
            uid = uid,
            participante = participante,
            fechaVoto = fechaVoto,
            respuestas = respuestasParsed
        )
    }

    private fun serializarPreguntas(preguntas: List<Pregunta>): List<Map<String, Any>> {
        return preguntas.map { p ->
            val pId = p.id.ifBlank { UUID.randomUUID().toString() }
            hashMapOf(
                "id" to pId,
                "texto" to p.texto.trim(),
                "tipo" to p.tipo.ifBlank { "UNICA" },
                "alternativas" to p.alternativas.map { a ->
                    hashMapOf(
                        "id" to a.id.ifBlank { UUID.randomUUID().toString() },
                        "texto" to a.texto.trim()
                    )
                }
            )
        }
    }
}
