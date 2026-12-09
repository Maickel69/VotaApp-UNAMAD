package com.example.proyectofinal

/**
 * Modelos exclusivos del Panel Administrativo integrados en la app unificada.
 * Los modelos compartidos (`UsuarioPerfil`, `CatalogoUnamad`, `Encuesta`,
 * `Pregunta`, `Alternativa`, `AlternativaEstadistica`, `PreguntaEstadistica`)
 * se reutilizan directamente desde `Models.kt`.
 */

data class VotoAuditoria(
    val uid: String = "",
    val participante: String = "",
    val fechaVoto: String = "",
    // Campo legado: los votos nuevos no guardan respuestas y la UI no debe mostrarlas.
    val respuestas: Map<String, List<String>> = emptyMap()
)

/** Un estudiante dice que otra cuenta registró su código universitario. */
data class ReporteSuplantacion(
    val id: String = "",
    val codigo: String = "",
    val uidReclamante: String = "",
    val nombre: String = "",
    val email: String = "",
    val carrera: String = "",
    val fechaMillis: Long = 0L
)

/** Cuenta que tiene reservado un código ahora mismo. */
data class TitularCodigo(
    val uid: String = "",
    val nombre: String = "",
    val email: String = ""
)

data class AdminKpis(
    val totalEncuestas: Int = 0,
    val encuestasActivas: Int = 0,
    val totalVotos: Int = 0,
    val totalEstudiantes: Int = 0
)

data class AdminDashboardData(
    val encuestas: List<Encuesta> = emptyList(),
    val estudiantes: List<UsuarioPerfil> = emptyList(),
    val kpis: AdminKpis = AdminKpis()
)

data class AuditoriaEncuestaData(
    val encuesta: Encuesta,
    val estadisticas: List<PreguntaEstadistica>,
    val votos: List<VotoAuditoria>
)
