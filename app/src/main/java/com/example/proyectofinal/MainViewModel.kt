package com.example.proyectofinal

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class FiltroEstadoMain { TODAS, ACTIVAS, CERRADAS }

/**
 * Estado inmutable que MainActivity solo se encarga de pintar.
 */
data class MainUiState(
    val encuestas: List<Encuesta> = emptyList(),
    val filtradas: List<Encuesta> = emptyList(),
    val totalEncuestas: Int = 0,
    val activas: Int = 0,
    val totalVotos: Int = 0,
    val hayFiltroActivo: Boolean = false,
    val soloAdminsCreanEncuestas: Boolean = false,
    val query: String = "",
    val categoria: String = "TODAS",
    val estado: FiltroEstadoMain = FiltroEstadoMain.TODAS,
    val cargando: Boolean = false,
    val error: String? = null
)

/**
 * Mantiene la carga de encuestas y el filtrado fuera de la Activity.
 * La Activity queda como observadora del StateFlow y dibujadora de la UI.
 */
class MainViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    fun cargar() {
        _uiState.update { it.copy(cargando = true, error = null) }
        FirebaseRepository.obtenerSoloAdminsCreanEncuestas { soloAdmins ->
            _uiState.update { it.copy(soloAdminsCreanEncuestas = soloAdmins) }
        }
        FirebaseRepository.listarEncuestas("TODAS") { todas, conteos, error ->
            // Una sola emisión atómica: datos + filtros recalculados a la vez.
            _uiState.update { state ->
                aplicarFiltrosA(
                    state.copy(
                        encuestas = todas,
                        totalEncuestas = conteos.first,
                        activas = conteos.second,
                        totalVotos = conteos.third,
                        cargando = false,
                        error = error
                    )
                )
            }
        }
    }

    fun setFiltros(nuevaQuery: String, nuevaCategoria: String, nuevoEstado: FiltroEstadoMain) {
        _uiState.update {
            aplicarFiltrosA(
                it.copy(query = nuevaQuery, categoria = nuevaCategoria, estado = nuevoEstado)
            )
        }
    }

    fun eliminar(id: String, onDone: (Boolean, String?) -> Unit) {
        FirebaseRepository.eliminarEncuesta(id) { ok, err ->
            if (ok) cargar()
            onDone(ok, err)
        }
    }

    private fun aplicarFiltrosA(state: MainUiState): MainUiState {
        val query = state.query.trim().lowercase()
        val categoria = state.categoria
        val estado = state.estado

        val filtradas = state.encuestas.filter { enc ->
            val cumpleEstado = when (estado) {
                FiltroEstadoMain.ACTIVAS -> enc.activa
                FiltroEstadoMain.CERRADAS -> !enc.activa
                FiltroEstadoMain.TODAS -> true
            }
            val cumpleCategoria = when (categoria) {
                "TODAS" -> true
                "Votación" -> enc.categoria.equals("Votación", ignoreCase = true) ||
                    enc.categoria.equals("Votación Estudiantil", ignoreCase = true)
                else -> enc.categoria.equals(categoria, ignoreCase = true)
            }
            val cumpleBusqueda = query.isEmpty() ||
                enc.titulo.lowercase().contains(query) ||
                enc.descripcion.lowercase().contains(query) ||
                enc.creadorNombre.lowercase().contains(query) ||
                enc.categoria.lowercase().contains(query)

            cumpleEstado && cumpleCategoria && cumpleBusqueda
        }

        return state.copy(
            filtradas = filtradas,
            hayFiltroActivo = query.isNotEmpty() ||
                categoria != "TODAS" ||
                estado != FiltroEstadoMain.TODAS
        )
    }
}
