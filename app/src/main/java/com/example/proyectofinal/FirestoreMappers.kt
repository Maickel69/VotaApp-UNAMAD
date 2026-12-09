package com.example.proyectofinal

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import java.util.UUID

/**
 * Mapeadores compartidos de Firestore -> modelos de dominio.
 * Antes vivían duplicados dentro de FirebaseRepository y AdminRepository.
 */

fun parsearEncuesta(id: String, data: Map<String, Any?>): Encuesta {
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
        fechaInicio = (data["fechaInicio"] as? Timestamp)?.toDate()?.time,
        fechaCierre = (data["fechaCierre"] as? Timestamp)?.toDate()?.time,
        preguntas = preguntas,
        totalPreguntas = preguntas.size,
        totalVotos = (data["totalVotos"] as? Number)?.toInt() ?: 0
    )
}

fun parsearUsuario(doc: DocumentSnapshot): UsuarioPerfil {
    return UsuarioPerfil(
        uid = doc.getString("uid")?.takeIf { it.isNotBlank() } ?: doc.id,
        nombre = doc.getString("nombre") ?: "",
        codigoUniversitario = doc.getString("codigoUniversitario") ?: "",
        carrera = doc.getString("carrera") ?: "",
        email = doc.getString("email") ?: "",
        fechaRegistro = doc.getLong("fechaRegistro") ?: 0L
    )
}
