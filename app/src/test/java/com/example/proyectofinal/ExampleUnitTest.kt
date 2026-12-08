package com.example.proyectofinal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun parsearManifestJson_detectaNuevaVersionYValidaUrlSegura() {
        val json = """
            {
              "versionCode": 3,
              "versionName": "3.0",
              "changelog": "Mejoras visuales Swiss Civic.",
              "apkUrl": "https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk"
            }
        """.trimIndent()

        val info = AppUpdateChecker.parsearManifestJson(json)
        assertNotNull(info)
        assertEquals(3L, info!!.versionCode)
        assertEquals("3.0", info.versionName)
        assertTrue(AppUpdateChecker.requiereActualizacion(localVersionCode = 2L, remota = info))
        assertFalse(AppUpdateChecker.requiereActualizacion(localVersionCode = 3L, remota = info))
    }

    @Test
    fun parsearManifestJson_bloqueaUrlExternaNoAutorizada() {
        val json = """
            {
              "versionCode": 4,
              "versionName": "4.0",
              "changelog": "Prueba seguridad",
              "apkUrl": "https://sitio-externo.com/malware.apk"
            }
        """.trimIndent()

        val info = AppUpdateChecker.parsearManifestJson(json)
        assertNotNull(info)
        assertTrue(info!!.apkUrl.startsWith("https://github.com/Maickel69/VotaApp-UNAMAD/"))
    }

    @Test
    fun parsearManifestJson_leeMinVersionCodeYCalculaObligatoriedad() {
        val json = """
            {
              "versionCode": 8,
              "versionName": "3.0",
              "minVersionCode": 6,
              "changelog": "Cambio de reglas de seguridad",
              "apkUrl": "https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk"
            }
        """.trimIndent()

        val info = AppUpdateChecker.parsearManifestJson(json)
        assertNotNull(info)
        assertEquals(6L, info!!.minVersionCode)
        assertTrue(AppUpdateChecker.requiereActualizacionObligatoria(5L, info))
        assertFalse(AppUpdateChecker.requiereActualizacionObligatoria(6L, info))
    }

    @Test
    fun parsearManifestJson_sinMinVersionCodeNoObligaAActualizar() {
        val json = """{ "versionCode": 5, "versionName": "2.3" }"""

        val info = AppUpdateChecker.parsearManifestJson(json)
        assertNotNull(info)
        assertEquals(0L, info!!.minVersionCode)
        assertFalse(AppUpdateChecker.requiereActualizacionObligatoria(0L, info))
    }
}
