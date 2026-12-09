package com.example.proyectofinal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsAndExportUnitTest {

    @Test
    fun normalizarCarrera_resuelveNombreIntranetMayusculasYSinTildes() {
        assertEquals(
            "Ingeniería de Sistemas e Informática",
            CatalogoUnamad.normalizarCarrera("INGENIERIA DE SISTEMAS E INFORMATICA")
        )
        assertEquals(
            "Educación: Matemática y Computación",
            CatalogoUnamad.normalizarCarrera("educacion: matematica y computacion")
        )
    }

    @Test
    fun extraerCodigosDesdeTexto_extraeUnicosYMayusculas() {
        val bruto = "21110001, 21110002; 21110001\n2024\t21110003"
        val codigos = CatalogoUnamad.extraerCodigosDesdeTexto(bruto)
        assertEquals(listOf("21110001", "21110002", "2024", "21110003"), codigos)
    }

    @Test
    fun estadoVentana_distingueProgramadaAbiertaYCerrada() {
        val encuesta = Encuesta(
            id = "e1",
            titulo = "Elección Decanato",
            fechaInicio = 1_000L,
            fechaCierre = 2_000L
        )
        assertEquals(EstadoVentana.PROGRAMADA, encuesta.estadoVentana(ahora = 500L))
        assertEquals(EstadoVentana.ABIERTA, encuesta.estadoVentana(ahora = 1_500L))
        assertEquals(EstadoVentana.CERRADA, encuesta.estadoVentana(ahora = 2_500L))
    }

    @Test
    fun verificarAcceso_validaCreadorCarreraYPrefijosDeCodigo() {
        val encuesta = Encuesta(
            id = "e1",
            titulo = "Encuesta EPISI",
            creadorUid = "creador-1",
            carreraRestringida = "Ingeniería de Sistemas e Informática",
            codigosPermitidos = "2111, 22220099"
        )

        val creadorSinPerfil = UsuarioPerfil(uid = "creador-1", codigoUniversitario = "")
        assertTrue(encuesta.verificarAcceso(creadorSinPerfil, "creador-1").first)

        val otraCarrera = UsuarioPerfil(
            uid = "u2",
            codigoUniversitario = "21110005",
            carrera = "Enfermería"
        )
        assertFalse(encuesta.verificarAcceso(otraCarrera, "u2").first)

        val autorizadoPrefijo = UsuarioPerfil(
            uid = "u3",
            codigoUniversitario = "21110042",
            carrera = "Ingeniería de Sistemas e Informática"
        )
        assertTrue(encuesta.verificarAcceso(autorizadoPrefijo, "u3").first)

        val autorizadoExacto = UsuarioPerfil(
            uid = "u4",
            codigoUniversitario = "22220099",
            carrera = "Ingeniería de Sistemas e Informática"
        )
        assertTrue(encuesta.verificarAcceso(autorizadoExacto, "u4").first)

        val codigoNoAutorizado = UsuarioPerfil(
            uid = "u5",
            codigoUniversitario = "23330001",
            carrera = "Ingeniería de Sistemas e Informática"
        )
        assertFalse(encuesta.verificarAcceso(codigoNoAutorizado, "u5").first)
    }

    @Test
    fun generarCsvContenido_incluyeBomEscapaComasYMarcaGanadora() {
        val encuesta = Encuesta(
            id = "e1",
            titulo = "Elección, 2026 \"EPISI\"",
            categoria = "Votación",
            activa = false,
            creadorNombre = "Comité Electoral",
            totalVotos = 10
        )
        val pregunta = Pregunta(
            id = "p1",
            texto = "¿Lista ganadora?",
            tipo = "UNICA",
            alternativas = listOf(
                Alternativa("a1", "Lista A", 7),
                Alternativa("a2", "Lista B, Alianza", 3)
            )
        )
        val stats = listOf(
            PreguntaEstadistica(
                pregunta = pregunta,
                totalVotosPregunta = 10,
                alternativas = listOf(
                    AlternativaEstadistica("a1", "Lista A", 7, 70.0f, esGanadora = true),
                    AlternativaEstadistica("a2", "Lista B, Alianza", 3, 30.0f, esGanadora = false)
                )
            )
        )

        val csv = ActaExportHelper.generarCsvContenido(encuesta, stats, fechaGeneracion = "2026-12-08 22:00")
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"Elección, 2026 \"\"EPISI\"\"\""))
        assertTrue(csv.contains("1,¿Lista ganadora?,UNICA,Lista A,7,70.0,SI"))
        assertTrue(csv.contains("1,¿Lista ganadora?,UNICA,\"Lista B, Alianza\",3,30.0,NO"))
    }
}
