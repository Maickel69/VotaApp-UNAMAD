package com.example.proyectofinal

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class FiltroEstadoAdmin { TODAS, ACTIVAS, CERRADAS }

/**
 * Estado del panel administrativo listo para pintar.
 */
data class AdminDashboardUiState(
    val encuestas: List<Encuesta> = emptyList(),
    val estudiantes: List<UsuarioPerfil> = emptyList(),
    val encuestasFiltradas: List<Encuesta> = emptyList(),
    val estudiantesFiltrados: List<UsuarioPerfil> = emptyList(),
    val kpis: AdminKpis = AdminKpis(),
    val filtroEstado: FiltroEstadoAdmin = FiltroEstadoAdmin.TODAS,
    val query: String = "",
    val soloAdminsCreanEncuestas: Boolean = false,
    val reportesPendientes: List<ReporteSuplantacion> = emptyList(),
    val cargando: Boolean = false,
    val error: String? = null
)

/**
 * Mantiene la carga global, los KPIs y el filtrado del panel admin fuera de
 * AdminDashboardActivity.
 */
class AdminDashboardViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(AdminDashboardUiState())
    val uiState: StateFlow<AdminDashboardUiState> = _uiState.asStateFlow()

    fun cargar() {
        _uiState.update { it.copy(cargando = true, error = null) }
        AdminRepository.obtenerSoloAdminsCreanEncuestas { soloAdmins, _ ->
            _uiState.update { it.copy(soloAdminsCreanEncuestas = soloAdmins) }
        }
        AdminRepository.listarReportesPendientes { reportes, _ ->
            _uiState.update { it.copy(reportesPendientes = reportes) }
        }
        AdminRepository.cargarDashboardAdmin { data, error ->
            if (data == null) {
                _uiState.update {
                    it.copy(
                        cargando = false,
                        error = error ?: "No se pudieron cargar los datos del panel."
                    )
                }
                return@cargarDashboardAdmin
            }
            _uiState.update {
                it.copy(
                    encuestas = data.encuestas,
                    estudiantes = data.estudiantes,
                    kpis = data.kpis,
                    cargando = false,
                    error = error
                )
            }
            aplicarFiltros()
        }
    }

    fun setQuery(valor: String) {
        _uiState.update { it.copy(query = valor) }
        aplicarFiltros()
    }

    fun setFiltroEstado(valor: FiltroEstadoAdmin) {
        _uiState.update { it.copy(filtroEstado = valor) }
        aplicarFiltros()
    }

    fun cambiarEstado(encuestaId: String, activa: Boolean, onDone: (Boolean, String?) -> Unit) {
        AdminRepository.cambiarEstadoEncuesta(encuestaId, activa) { ok, err ->
            if (ok) cargar()
            onDone(ok, err)
        }
    }

    fun reiniciarVotos(encuestaId: String, onDone: (Boolean, String?) -> Unit) {
        AdminRepository.reiniciarVotosEncuesta(encuestaId) { ok, err ->
            if (ok) cargar()
            onDone(ok, err)
        }
    }

    fun eliminarEncuesta(encuestaId: String, onDone: (Boolean, String?) -> Unit) {
        AdminRepository.eliminarEncuestaCompleta(encuestaId) { ok, err ->
            if (ok) cargar()
            onDone(ok, err)
        }
    }

    fun actualizarSoloAdminsCreanEncuestas(soloAdmins: Boolean, onDone: (Boolean, String?) -> Unit) {
        val anterior = _uiState.value.soloAdminsCreanEncuestas
        _uiState.update { it.copy(soloAdminsCreanEncuestas = soloAdmins) }
        AdminRepository.actualizarSoloAdminsCreanEncuestas(soloAdmins) { ok, err ->
            if (!ok) {
                _uiState.update { it.copy(soloAdminsCreanEncuestas = anterior) }
            }
            onDone(ok, err)
        }
    }

    private fun aplicarFiltros() {
        _uiState.update { state ->
            val query = state.query.trim().lowercase()

            val encuestasFiltradas = state.encuestas.filter { enc ->
                val pasaEstado = when (state.filtroEstado) {
                    FiltroEstadoAdmin.TODAS -> true
                    FiltroEstadoAdmin.ACTIVAS -> enc.activa
                    FiltroEstadoAdmin.CERRADAS -> !enc.activa
                }
                val pasaTexto = query.isEmpty() ||
                    enc.titulo.lowercase().contains(query) ||
                    enc.descripcion.lowercase().contains(query) ||
                    enc.categoria.lowercase().contains(query) ||
                    enc.creadorNombre.lowercase().contains(query) ||
                    enc.carreraRestringida.lowercase().contains(query)
                pasaEstado && pasaTexto
            }

            val estudiantesFiltrados = state.estudiantes.filter { est ->
                query.isEmpty() ||
                    est.nombre.lowercase().contains(query) ||
                    est.codigoUniversitario.lowercase().contains(query) ||
                    est.carrera.lowercase().contains(query) ||
                    est.email.lowercase().contains(query) ||
                    est.uid.lowercase().contains(query)
            }

            state.copy(
                encuestasFiltradas = encuestasFiltradas,
                estudiantesFiltrados = estudiantesFiltrados
            )
        }
    }
}
