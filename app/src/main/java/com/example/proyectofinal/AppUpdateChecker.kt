package com.example.proyectofinal

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.pm.PackageInfoCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Verificador liviano de actualizaciones OTA vía GitHub (releases/version.json).
 * Permite avisar automáticamente a las apps instaladas cuando existe un nuevo APK
 * con cambios de diseño o funcionalidades en el repositorio oficial.
 */
object AppUpdateChecker {

    private const val VERSION_MANIFEST_URL =
        "https://raw.githubusercontent.com/Maickel69/VotaApp-UNAMAD/main/releases/version.json"
    private const val ALLOWED_APK_PREFIX =
        "https://github.com/Maickel69/VotaApp-UNAMAD/"
    private const val DEFAULT_APK_URL =
        "https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk"

    data class InfoVersionRemota(
        val versionCode: Long,
        val versionName: String,
        val changelog: String,
        val apkUrl: String
    )

    @Volatile
    private var versionOmitidaEnSesion: Long = -1L

    @Volatile
    private var verificando: Boolean = false

    private val executor = Executors.newSingleThreadExecutor()

    private val REGEX_VERSION_CODE = Regex(""""versionCode"\s*:\s*(\d+)""")
    private fun regexCampoTexto(clave: String) =
        Regex(""""$clave"\s*:\s*"((?:\\.|[^"\\])*)"""")

    private fun desescaparJson(valor: String): String =
        valor
            .replace("\\n", "\n")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")

    internal fun parsearManifestJson(rawJson: String): InfoVersionRemota? {
        val code = REGEX_VERSION_CODE.find(rawJson)?.groupValues?.getOrNull(1)?.toLongOrNull()
            ?: return null
        if (code <= 0L) return null

        val name = regexCampoTexto("versionName").find(rawJson)?.groupValues?.getOrNull(1)
            ?.let { desescaparJson(it).trim() }
            .orEmpty()
            .ifBlank { code.toString() }

        val notes = regexCampoTexto("changelog").find(rawJson)?.groupValues?.getOrNull(1)
            ?.let { desescaparJson(it).trim() }
            .orEmpty()
            .ifBlank { "Incluye mejoras visuales y correcciones recientes." }

        val candidateUrl = regexCampoTexto("apkUrl").find(rawJson)?.groupValues?.getOrNull(1)
            ?.let { desescaparJson(it).trim() }
            .orEmpty()

        val safeUrl = if (candidateUrl.startsWith(ALLOWED_APK_PREFIX)) {
            candidateUrl
        } else {
            DEFAULT_APK_URL
        }

        return InfoVersionRemota(
            versionCode = code,
            versionName = name,
            changelog = notes,
            apkUrl = safeUrl
        )
    }

    internal fun requiereActualizacion(localVersionCode: Long, remota: InfoVersionRemota?): Boolean {
        if (remota == null) return false
        return remota.versionCode > localVersionCode
    }

    fun verificarEnSegundoPlano(activity: AppCompatActivity) {
        if (verificando) return
        val localCode = try {
            val pInfo = activity.packageManager.getPackageInfo(activity.packageName, 0)
            PackageInfoCompat.getLongVersionCode(pInfo)
        } catch (_: Exception) {
            return
        }

        verificando = true
        executor.execute {
            try {
                val cacheBust = System.currentTimeMillis() / 60_000L
                val conn = (URL("$VERSION_MANIFEST_URL?t=$cacheBust").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                }
                val body = try {
                    if (conn.responseCode in 200..299) {
                        conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    } else {
                        null
                    }
                } finally {
                    conn.disconnect()
                }

                val remota = body?.let { parsearManifestJson(it) }
                if (requiereActualizacion(localCode, remota) && remota != null) {
                    if (versionOmitidaEnSesion >= remota.versionCode) return@execute
                    activity.runOnUiThread {
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        mostrarDialogoActualizacion(activity, remota)
                    }
                }
            } catch (_: Exception) {
                // Silencioso si no hay conexión momentánea para no interrumpir al usuario
            } finally {
                verificando = false
            }
        }
    }

    private fun mostrarDialogoActualizacion(
        activity: AppCompatActivity,
        remota: InfoVersionRemota
    ) {
        val mensaje = buildString {
            append(remota.changelog)
            append("\n\n")
            append("Descarga e instala la actualización encima para recibir los últimos cambios sin perder tu sesión.")
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle("Nueva versión disponible (v${remota.versionName})")
            .setMessage(mensaje)
            .setCancelable(true)
            .setPositiveButton("Actualizar ahora") { _, _ ->
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(remota.apkUrl)))
                } catch (_: Exception) {
                    Toast.makeText(
                        activity,
                        "No se pudo abrir el enlace de descarga.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton("Más tarde") { _, _ ->
                versionOmitidaEnSesion = remota.versionCode
            }
            .show()
    }
}
