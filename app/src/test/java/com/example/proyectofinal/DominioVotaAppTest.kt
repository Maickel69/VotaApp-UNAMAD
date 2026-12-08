package com.example.proyectofinal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de la lógica de dominio pura (sin Android/Firebase):
 * control de acceso a encuestas, normalización del catálogo UNAMAD
 * y extracción de códigos desde texto pegado.
 */
class DominioVotaAppTest {

    private fun encuesta(
        carrera: String = "TODAS",
        codigos: String = "",
        creador: String = "creador-1"
    ) = Encuesta(
        id = "enc-1",
        titulo = "Encuesta de prueba",
        carreraRestringida = carrera,
        codigosPermitidos = codigos,
        creadorUid = creador
    )

    private fun perfil(carrera: String = "", codigo: String = "") = UsuarioPerfil(
        uid = "u-1",
        nombre = "Estudiante",
        carrera = carrera,
        codigoUniversitario = codigo
    )

    // ---------------- Acceso a encuestas ----------------

    @Test
    fun accesoAbierto_cuandoNoHayRestricciones() {
        val (permitido, motivo) = encuesta().verificarAcceso(perfil(), "u-1")
        assertTrue(permitido)
        assertEquals("Acceso abierto", motivo)
    }

    @Test
    fun creadorSiempreTieneAcceso_aunqueNoCumplaRestricciones() {
        val enc = encuesta(carrera = "Derecho y Ciencias Políticas", codigos = "202201")
        val (permitido, motivo) = enc.verificarAcceso(
            perfil(carrera = "Enfermería", codigo = "999999"),
            "creador-1"
        )
        assertTrue(permitido)
        assertEquals("Creador de la encuesta", motivo)
    }

    @Test
    fun restriccionPorCarrera_permiteSoloLaCoincidente() {
        val enc = encuesta(carrera = "Enfermería")
        assertTrue(enc.verificarAcceso(perfil(carrera = "Enfermería"), "u-1").first)
        assertFalse(enc.verificarAcceso(perfil(carrera = "Derecho y Ciencias Políticas"), "u-1").first)
    }

    @Test
    fun restriccionPorCarrera_sinCarreraEnPerfil_rechaza() {
        val (permitido, motivo) = encuesta(carrera = "Enfermería").verificarAcceso(perfil(), "u-1")
        assertFalse(permitido)
        assertTrue(motivo.contains("Escuela Profesional"))
    }

    @Test
    fun restriccionPorCodigos_aceptaExactoYPrefijoDePromocion() {
        val enc = encuesta(codigos = "2022\n202305")
        assertTrue(enc.verificarAcceso(perfil(codigo = "202201"), "u-1").first)
        assertTrue(enc.verificarAcceso(perfil(codigo = "202305"), "u-1").first)
        assertFalse(enc.verificarAcceso(perfil(codigo = "202499"), "u-1").first)
    }

    @Test
    fun restriccionPorCodigos_sinCodigoEnPerfil_rechaza() {
        val (permitido, motivo) = encuesta(codigos = "202201").verificarAcceso(perfil(), "u-1")
        assertFalse(permitido)
        assertTrue(motivo.contains("código universitario"))
    }

    @Test
    fun etiquetaRestriccion_resumeElEstadoCorrectamente() {
        assertEquals("Abierta a toda la UNAMAD", encuesta().etiquetaRestriccion())
        assertEquals("Solo: Enfermería", encuesta(carrera = "Enfermería").etiquetaRestriccion())
        assertEquals("Grupo cerrado (2 códigos)", encuesta(codigos = "2022\n202305").etiquetaRestriccion())
    }

    // ---------------- Catálogo UNAMAD ----------------

    @Test
    fun normalizarCarrera_ignoraAcentosYMayusculas() {
        assertEquals(
            "Ingeniería de Sistemas e Informática",
            CatalogoUnamad.normalizarCarrera("INGENIERÍA DE SISTEMAS E INFORMÁTICA")
        )
    }

    @Test
    fun normalizarCarrera_aceptaCoincidenciaParcial() {
        assertEquals(
            "Ingeniería de Sistemas e Informática",
            CatalogoUnamad.normalizarCarrera("SISTEMAS E INFORMATICA")
        )
    }

    @Test
    fun normalizarCarrera_desconocidaLaConservaYVacioDevuelveVacio() {
        assertEquals("Carrera Desconocida", CatalogoUnamad.normalizarCarrera("Carrera Desconocida"))
        assertEquals("", CatalogoUnamad.normalizarCarrera("   "))
    }

    // ---------------- Extracción de códigos ----------------

    @Test
    fun extraerCodigos_desdeTextoMultilineaSinDuplicados() {
        val codigos = CatalogoUnamad.extraerCodigosDesdeTexto(
            "Juan Perez - 202201\nMaria Flores - 202305\n202201"
        )
        assertEquals(listOf("202201", "202305"), codigos)
    }

    @Test
    fun extraerCodigos_desdeCsvConNombresYColumnas() {
        val csv = "nombre,codigo,carrera\nJuan,202110,Sistemas\nAna,202215,Forestal"
        assertEquals(listOf("202110", "202215"), CatalogoUnamad.extraerCodigosDesdeTexto(csv))
    }

    @Test
    fun extraerCodigos_fallbackParaCodigosAlfanumericosCortos() {
        assertEquals(
            listOf("AB-1", "CD-2"),
            CatalogoUnamad.extraerCodigosDesdeTexto("AB-1, CD-2")
        )
    }

    @Test
    fun extraerCodigos_textoVacioDevuelveListaVacia() {
        assertTrue(CatalogoUnamad.extraerCodigosDesdeTexto("   ").isEmpty())
    }
}
