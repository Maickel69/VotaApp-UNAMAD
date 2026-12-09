package com.example.proyectofinal

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.AggregateQuerySnapshot
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.google.firebase.Timestamp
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
 * - `encuestas/{encuestaId}`, subcolección `encuestas/{encuestaId}/votos/{uid}` (quién votó)
 *   y subcolección `encuestas/{encuestaId}/papeletas/{n}` (qué se votó, anónimo)
 */
object AdminRepository {

    private val db get() = Firebase.firestore
    private val auth get() = Firebase.auth

    private const val COL_ADMINS = "admins"
    private const val COL_USERS = "users"
    private const val COL_CODIGOS = "codigos_registrados"
    private const val COL_REPORTES = "reportes_suplantacion"
    private const val ESTADO_PENDIENTE = "pendiente"
    private const val COL_CONFIG = "config"
    private const val DOC_APP_CONFIG = "app"
    private const val COL_ENCUESTAS = "encuestas"
    private const val SUB_VOTOS = "votos"
    private const val SUB_PAPELETAS = "papeletas"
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

                val votosTasks: List<Pair<Encuesta, Task<AggregateQuerySnapshot>>> = encuestas.map { enc ->
                    enc to db.collection(COL_ENCUESTAS)
                        .document(enc.id)
                        .collection(SUB_VOTOS)
                        .count()
                        .get(AggregateSource.SERVER)
                }

                Tasks.whenAllComplete(votosTasks.map { it.second })
                    .addOnSuccessListener {
                        var totalVotosGlobal = 0
                        for ((enc, task) in votosTasks) {
                            val count = if (task.isSuccessful) task.result.count.toInt() else 0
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
                    .collection(SUB_VOTOS).count().get(AggregateSource.SERVER)
                    .addOnSuccessListener { agg ->
                        encuesta.totalVotos = agg.count.toInt()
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
        fechaInicio: Long? = null,
        fechaCierre: Long? = null,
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
                "codigosPermitidosLista" to CatalogoUnamad.extraerCodigosDesdeTexto(codigosPermitidos),
                "totalVotos" to 0L,
                "preguntas" to serializarPreguntas(preguntas ?: emptyList())
            )
            fechaInicio?.let { data["fechaInicio"] = Timestamp(Date(it)) }
            fechaCierre?.let { data["fechaCierre"] = Timestamp(Date(it)) }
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
                "codigosPermitidos" to codigosPermitidos.trim(),
                "codigosPermitidosLista" to CatalogoUnamad.extraerCodigosDesdeTexto(codigosPermitidos)
            )
            if (preguntas != null) {
                updates["preguntas"] = serializarPreguntas(preguntas)
            }
            updates["fechaInicio"] = fechaInicio?.let { Timestamp(Date(it)) } ?: FieldValue.delete()
            updates["fechaCierre"] = fechaCierre?.let { Timestamp(Date(it)) } ?: FieldValue.delete()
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
        val docRef = db.collection(COL_ENCUESTAS).document(encuestaId)
        docRef.get()
            .addOnSuccessListener { doc ->
                if (!doc.exists()) {
                    onComplete(false, "Encuesta no encontrada.")
                    return@addOnSuccessListener
                }
                // Las reglas de Firestore impiden modificar preguntas si ya existen votos.
                val totalVotos = doc.getLong("totalVotos") ?: 0L
                if (totalVotos > 0L) {
                    onComplete(
                        false,
                        "No se pueden modificar las preguntas: la encuesta ya tiene votos. Reinicia los votos primero."
                    )
                    return@addOnSuccessListener
                }
                docRef.update("preguntas", serializarPreguntas(preguntas))
                    .addOnSuccessListener { onComplete(true, null) }
                    .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // REINICIO DE VOTOS Y ELIMINACIÓN EN LOTES (MAX 450 OPS POR WRITEBATCH)
    // ========================================================================

    fun reiniciarVotosEncuesta(
        encuestaId: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        // El reinicio borra votos, papeletas y deja totalVotos = 0 restaurando `activa`.
        FirebaseRepository.reiniciarVotosEncuesta(encuestaId, onComplete)
    }

    /**
     * Elimina una encuesta completa respetando las reglas de Firestore:
     * 1) pone `totalVotos = 0` y `activa = false`;
     * 2) borra `votos` y `papeletas` en lotes de máximo 450 operaciones;
     * 3) borra el documento padre de `encuestas`.
     */
    fun eliminarEncuestaCompleta(
        encuestaId: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val encuestaRef = db.collection(COL_ENCUESTAS).document(encuestaId)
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
                                encuestaRef.delete()
                                    .addOnSuccessListener { onComplete(true, null) }
                                    .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
                            }
                        }
                    }
                }
            }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    private fun borrarColeccionEnLotes(
        coleccion: CollectionReference,
        onComplete: (Boolean, String?) -> Unit
    ) {
        coleccion.get()
            .addOnSuccessListener { snap ->
                eliminarReferenciasEnLotes(snap.documents.map { it.reference }, onComplete)
            }
            .addOnFailureListener { e ->
                onComplete(false, e.localizedMessage ?: "Error al leer la colección a borrar.")
            }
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
    // AUDITORÍA DE VOTOS (QUIÉN VOTÓ) Y RESULTADOS AGREGADOS (QUÉ SE VOTÓ)
    // ========================================================================

    fun listarVotosEncuesta(
        encuestaId: String,
        onResult: (List<VotoAuditoria>, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_VOTOS).get()
            .addOnSuccessListener { vSnap ->
                // Los votos nuevos no guardan `fechaVoto`: se ordena por participante.
                val votos = vSnap.documents
                    .map { parsearVoto(it) }
                    .sortedBy { it.participante.lowercase(Locale.getDefault()) }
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
                    // Los conteos salen SOLO de las papeletas anónimas, nunca de `votos`.
                    contarAlternativasEnPapeletas(encuestaId) { conteo, errPapeletas ->
                        if (errPapeletas != null || conteo == null) {
                            onResult(null, errPapeletas ?: "Error al leer las papeletas.")
                            return@contarAlternativasEnPapeletas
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
            }
            .addOnFailureListener { e ->
                onResult(null, e.localizedMessage ?: "Error al cargar auditoría.")
            }
    }

    /**
     * Recorre `encuestas/{id}/papeletas` y cuenta cuántas papeletas eligieron
     * cada alternativa. No vincula el voto con ningún estudiante.
     */
    private fun contarAlternativasEnPapeletas(
        encuestaId: String,
        onResult: (Map<String, Int>?, String?) -> Unit
    ) {
        db.collection(COL_ENCUESTAS).document(encuestaId)
            .collection(SUB_PAPELETAS).get()
            .addOnSuccessListener { snap ->
                val conteo = HashMap<String, Int>()
                for (papeleta in snap.documents) {
                    val respuestas = papeleta.get("respuestas") as? Map<*, *> ?: continue
                    for (valor in respuestas.values) {
                        val listaIds = (valor as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                        for (altId in listaIds) {
                            conteo[altId] = (conteo[altId] ?: 0) + 1
                        }
                    }
                }
                onResult(conteo, null)
            }
            .addOnFailureListener { e ->
                onResult(null, e.localizedMessage ?: "Error al leer las papeletas.")
            }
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
        val codigoNuevo = codigo.trim().uppercase()
        val carreraNormalizada = CatalogoUnamad.normalizarCarrera(carrera)
        if (codigoNuevo.isNotBlank() && !Regex("^[0-9A-Z-]{4,20}$").matches(codigoNuevo)) {
            onComplete(false, "El código universitario debe tener entre 4 y 20 caracteres alfanuméricos sin espacios.")
            return
        }

        // El perfil y la reserva en codigos_registrados cambian juntos: si se quita o se
        // cambia el código, la reserva anterior se libera y la nueva queda a su nombre.
        val userRef = db.collection(COL_USERS).document(uidLimpio)
        db.runTransaction { tx ->
            val codigoAnterior = tx.get(userRef).getString("codigoUniversitario")?.trim()?.uppercase().orEmpty()
            val reservaAnterior = codigoAnterior.takeIf { it.isNotBlank() && it != codigoNuevo }
                ?.let { tx.get(db.collection(COL_CODIGOS).document(it)) }
            val reservaNueva = codigoNuevo.takeIf { it.isNotBlank() && it != codigoAnterior }
                ?.let { tx.get(db.collection(COL_CODIGOS).document(it)) }

            val duenoNuevo = reservaNueva?.getString("uid")
            if (reservaNueva != null && reservaNueva.exists() && duenoNuevo != null && duenoNuevo != uidLimpio) {
                return@runTransaction "El código $codigoNuevo ya está asignado a otro estudiante."
            }

            tx.set(
                userRef,
                hashMapOf<String, Any>(
                    "uid" to uidLimpio,
                    "nombre" to nombreLimpio,
                    "codigoUniversitario" to codigoNuevo,
                    "carrera" to carreraNormalizada
                ),
                SetOptions.merge()
            )
            if (reservaAnterior != null && reservaAnterior.getString("uid") == uidLimpio) {
                tx.delete(reservaAnterior.reference)
            }
            if (reservaNueva != null) {
                tx.set(
                    reservaNueva.reference,
                    hashMapOf("uid" to uidLimpio, "fechaRegistro" to System.currentTimeMillis())
                )
            }
            null
        }
            .addOnSuccessListener { error -> onComplete(error == null, error) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    /** Borra el perfil y libera su código, para que el dueño real pueda registrarlo. */
    fun eliminarPerfilEstudiante(
        uid: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val userRef = db.collection(COL_USERS).document(uid.trim())
        db.runTransaction { tx ->
            val codigo = tx.get(userRef).getString("codigoUniversitario")?.trim()?.uppercase().orEmpty()
            val reserva = codigo.takeIf { it.isNotBlank() }
                ?.let { tx.get(db.collection(COL_CODIGOS).document(it)) }
            tx.delete(userRef)
            if (reserva != null && reserva.getString("uid") == userRef.id) {
                tx.delete(reserva.reference)
            }
            null
        }
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // REPORTES DE SUPLANTACIÓN
    // ========================================================================

    fun listarReportesPendientes(onResult: (List<ReporteSuplantacion>, String?) -> Unit) {
        db.collection(COL_REPORTES)
            .whereEqualTo("estado", ESTADO_PENDIENTE)
            .get()
            .addOnSuccessListener { snap ->
                val reportes = snap.documents.map { d ->
                    ReporteSuplantacion(
                        id = d.id,
                        codigo = d.getString("codigo").orEmpty(),
                        uidReclamante = d.getString("uidReclamante").orEmpty(),
                        nombre = d.getString("nombre").orEmpty(),
                        email = d.getString("email").orEmpty(),
                        carrera = d.getString("carrera").orEmpty(),
                        fechaMillis = d.getTimestamp("fecha")?.toDate()?.time ?: 0L
                    )
                }.sortedBy { it.fechaMillis }
                onResult(reportes, null)
            }
            .addOnFailureListener { e -> onResult(emptyList(), e.localizedMessage) }
    }

    /** Quién tiene reservado el código ahora (null si está libre). */
    fun obtenerTitularCodigo(codigo: String, onResult: (TitularCodigo?, String?) -> Unit) {
        db.collection(COL_CODIGOS).document(codigo).get()
            .addOnSuccessListener { reserva ->
                val uid = reserva.getString("uid")
                if (!reserva.exists() || uid.isNullOrBlank()) {
                    onResult(null, null)
                    return@addOnSuccessListener
                }
                db.collection(COL_USERS).document(uid).get()
                    .addOnSuccessListener { perfil ->
                        onResult(
                            TitularCodigo(
                                uid = uid,
                                nombre = perfil.getString("nombre").orEmpty(),
                                email = perfil.getString("email").orEmpty()
                            ),
                            null
                        )
                    }
                    .addOnFailureListener { onResult(TitularCodigo(uid = uid), null) }
            }
            .addOnFailureListener { e -> onResult(null, e.localizedMessage) }
    }

    /**
     * Da el código al estudiante que lo reportó: se lo quita a la cuenta que lo tenía
     * (también la carrera, que vino de la misma Intranet), lo reserva a nombre del
     * reclamante y marca el reporte como resuelto. Todo en una transacción.
     */
    fun transferirCodigo(reporte: ReporteSuplantacion, onComplete: (Boolean, String?) -> Unit) {
        val reservaRef = db.collection(COL_CODIGOS).document(reporte.codigo)
        val reclamanteRef = db.collection(COL_USERS).document(reporte.uidReclamante)
        val reporteRef = db.collection(COL_REPORTES).document(reporte.id)
        val adminUid = Firebase.auth.currentUser?.uid.orEmpty()

        db.runTransaction { tx ->
            val reserva = tx.get(reservaRef)
            val titularUid = reserva.getString("uid")?.takeIf { reserva.exists() && it.isNotBlank() }
            val titularRef = titularUid?.takeIf { it != reporte.uidReclamante }
                ?.let { db.collection(COL_USERS).document(it) }
            val titular = titularRef?.let { tx.get(it) }
            val reclamante = tx.get(reclamanteRef)

            if (reclamante.exists()) {
                val codigoReclamante = reclamante.getString("codigoUniversitario").orEmpty()
                if (codigoReclamante.isNotBlank() && codigoReclamante != reporte.codigo) {
                    return@runTransaction "El estudiante que reporta ya tiene otro código ($codigoReclamante)."
                }
            }

            if (titular != null && titular.exists()) {
                tx.update(titular.reference, mapOf("codigoUniversitario" to "", "carrera" to ""))
            }
            val datosReclamante = hashMapOf<String, Any>(
                "uid" to reporte.uidReclamante,
                "codigoUniversitario" to reporte.codigo
            )
            if (reporte.carrera.isNotBlank()) datosReclamante["carrera"] = reporte.carrera
            if (!reclamante.exists()) {
                datosReclamante["nombre"] = reporte.nombre.ifBlank { "Usuario UNAMAD" }
                datosReclamante["email"] = reporte.email
                datosReclamante["fechaRegistro"] = System.currentTimeMillis()
                if (reporte.carrera.isBlank()) datosReclamante["carrera"] = ""
            }
            tx.set(reclamanteRef, datosReclamante, SetOptions.merge())
            tx.set(
                reservaRef,
                hashMapOf("uid" to reporte.uidReclamante, "fechaRegistro" to System.currentTimeMillis())
            )
            tx.update(
                reporteRef,
                mapOf(
                    "estado" to "resuelto",
                    "resueltoPor" to adminUid,
                    "fechaResolucion" to FieldValue.serverTimestamp(),
                    "titularAnterior" to (titularUid ?: "")
                )
            )
            null
        }
            .addOnSuccessListener { error -> onComplete(error == null, error) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    fun descartarReporte(reporte: ReporteSuplantacion, onComplete: (Boolean, String?) -> Unit) {
        db.collection(COL_REPORTES).document(reporte.id)
            .update(
                mapOf(
                    "estado" to "descartado",
                    "resueltoPor" to Firebase.auth.currentUser?.uid.orEmpty(),
                    "fechaResolucion" to FieldValue.serverTimestamp()
                )
            )
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }

    // ========================================================================
    // PARSERS Y SERIALIZADORES COMPATIBLES CON :app
    // ========================================================================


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

    // ========================================================================
    // CONFIGURACIÓN GLOBAL (config/app)
    // ========================================================================

    fun obtenerSoloAdminsCreanEncuestas(onResult: (Boolean, String?) -> Unit) {
        db.collection(COL_CONFIG).document(DOC_APP_CONFIG).get()
            .addOnSuccessListener { doc ->
                onResult(doc.getBoolean("soloAdminsCreanEncuestas") == true, null)
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage)
            }
    }

    fun actualizarSoloAdminsCreanEncuestas(soloAdmins: Boolean, onComplete: (Boolean, String?) -> Unit) {
        db.collection(COL_CONFIG).document(DOC_APP_CONFIG)
            .set(hashMapOf("soloAdminsCreanEncuestas" to soloAdmins))
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { e -> onComplete(false, e.localizedMessage) }
    }
}
