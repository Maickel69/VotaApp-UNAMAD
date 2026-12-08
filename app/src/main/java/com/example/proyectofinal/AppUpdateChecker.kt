package com.example.proyectofinal

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Verificador y descargador OTA silencioso en segundo plano vía GitHub (releases/version.json).
 *
 * Flujo 100 % dentro de la app (sin abrir navegador):
 * 1. Consulta `version.json` en segundo plano.
 * 2. Si hay una versión nueva, descarga automáticamente el APK en `cacheDir/updates/`
 *    mientras el usuario sigue usando la aplicación sin interrupciones.
 * 3. Valida el archivo descargado (firma ZIP, tamaño mínimo y `versionCode` del paquete).
 * 4. Cuando ya está listo en el dispositivo, muestra un aviso limpio ("Actualización lista")
 *    y lanza directamente el instalador nativo de Android mediante `FileProvider`.
 */
object AppUpdateChecker {

    private const val VERSION_MANIFEST_URL =
        "https://raw.githubusercontent.com/Maickel69/VotaApp-UNAMAD/main/releases/version.json"
    private const val ALLOWED_APK_PREFIX =
        "https://github.com/Maickel69/VotaApp-UNAMAD/"
    private const val DEFAULT_APK_URL =
        "https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk"

    private const val UPDATES_SUBDIR = "updates"
    private const val MIN_VALID_APK_BYTES = 512 * 1024L // 512 KB mínimo para descartar respuestas HTML/truncadas
    private const val MAX_REDIRECTS = 6

    data class InfoVersionRemota(
        val versionCode: Long,
        val versionName: String,
        val changelog: String,
        val apkUrl: String,
        val minVersionCode: Long = 0L
    )

    @Volatile
    private var versionOmitidaEnSesion: Long = -1L

    @Volatile
    private var verificandoODescargando: Boolean = false

    @Volatile
    private var dialogoMostrandose: Boolean = false

    @Volatile
    private var esperandoPermisoInstalacion: Boolean = false

    @Volatile
    private var actualizacionPendienteInstalar: Pair<InfoVersionRemota, File>? = null

    @Volatile
    private var actividadActivaRef: WeakReference<AppCompatActivity>? = null

    @Volatile
    private var callbacksRegistrados: Boolean = false

    private val executor = Executors.newSingleThreadExecutor()

    private val REGEX_VERSION_CODE = Regex(""""versionCode"\s*:\s*(\d+)""")
    private val REGEX_MIN_VERSION_CODE = Regex(""""minVersionCode"\s*:\s*(\d+)""")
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

        val minCode = REGEX_MIN_VERSION_CODE.find(rawJson)
            ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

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
            apkUrl = safeUrl,
            minVersionCode = minCode
        )
    }

    internal fun requiereActualizacion(localVersionCode: Long, remota: InfoVersionRemota?): Boolean {
        if (remota == null) return false
        return remota.versionCode > localVersionCode
    }

    /**
     * Una versión por debajo de `minVersionCode` no puede seguir usando la app:
     * se muestra el diálogo de actualización sin opción de omitir.
     */
    internal fun requiereActualizacionObligatoria(
        localVersionCode: Long,
        remota: InfoVersionRemota?
    ): Boolean {
        if (remota == null) return false
        return localVersionCode < remota.minVersionCode
    }

    private fun registrarSeguimientoActividad(app: Application) {
        if (callbacksRegistrados) return
        synchronized(this) {
            if (callbacksRegistrados) return
            callbacksRegistrados = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}

                override fun onActivityResumed(activity: Activity) {
                    if (activity is AppCompatActivity) {
                        actividadActivaRef = WeakReference(activity)
                        // Si el usuario acaba de volver de Ajustes tras conceder "Instalar apps desconocidas",
                        // lanzamos automáticamente el instalador con el APK ya descargado.
                        if (esperandoPermisoInstalacion) {
                            val pendiente = actualizacionPendienteInstalar
                            if (pendiente != null && puedeInstalarPaquetes(activity)) {
                                esperandoPermisoInstalacion = false
                                actualizacionPendienteInstalar = null
                                lanzarInstaladorApk(activity, pendiente.second)
                                return
                            }
                        }
                    }
                }

                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {
                    if (actividadActivaRef?.get() === activity) {
                        actividadActivaRef = null
                    }
                }
            })
        }
    }

    fun verificarEnSegundoPlano(activity: AppCompatActivity) {
        val app = activity.application
        registrarSeguimientoActividad(app)
        actividadActivaRef = WeakReference(activity)

        val appContext = activity.applicationContext
        val localCode = obtenerVersionCodeInstalada(appContext) ?: return

        if (verificandoODescargando) return
        verificandoODescargando = true

        executor.execute {
            try {
                limpiarApksAntiguos(appContext, localCode)

                val remota = consultarManifestRemoto() ?: return@execute
                val obligatoria = requiereActualizacionObligatoria(localCode, remota)
                if (!requiereActualizacion(localCode, remota) && !obligatoria) return@execute
                if (!obligatoria && versionOmitidaEnSesion >= remota.versionCode) return@execute

                // Si el APK de esta versión ya se descargó antes en caché y es válido, no vuelve a consumir datos
                val archivoApk = prepararODescargarApkSilencioso(appContext, remota) ?: return@execute

                if (!obligatoria && versionOmitidaEnSesion >= remota.versionCode) return@execute

                val hostActivity = actividadActivaRef?.get() ?: activity
                hostActivity.runOnUiThread {
                    val target = actividadActivaRef?.get() ?: hostActivity
                    if (target.isFinishing || target.isDestroyed || dialogoMostrandose) return@runOnUiThread
                    mostrarDialogoListoParaInstalar(target, remota, archivoApk, obligatoria)
                }
            } catch (_: Exception) {
                // Silencioso en segundo plano para no interrumpir la experiencia del usuario
            } finally {
                verificandoODescargando = false
            }
        }
    }

    private fun obtenerVersionCodeInstalada(context: Context): Long? = try {
        val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        PackageInfoCompat.getLongVersionCode(pInfo)
    } catch (_: Exception) {
        null
    }

    private fun consultarManifestRemoto(): InfoVersionRemota? {
        val cacheBust = System.currentTimeMillis() / 60_000L
        val conn = (URL("$VERSION_MANIFEST_URL?t=$cacheBust").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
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
        return body?.let { parsearManifestJson(it) }
    }

    /**
     * Descarga el APK en segundo plano hacia un archivo `.part` y lo renombra atómicamente
     * solo después de verificar integridad ZIP y `packageInfo` de Android.
     */
    private fun prepararODescargarApkSilencioso(context: Context, remota: InfoVersionRemota): File? {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        if (!dir.exists() && !dir.mkdirs()) return null

        val destinoFinal = File(dir, "VotaApp-UNAMAD-v${remota.versionCode}.apk")
        if (esApkValido(context, destinoFinal, remota.versionCode)) {
            return destinoFinal
        }
        if (destinoFinal.exists()) {
            destinoFinal.delete()
        }

        val temporal = File(dir, "VotaApp-UNAMAD-v${remota.versionCode}.apk.part")
        if (temporal.exists()) {
            temporal.delete()
        }

        val descargadoOk = descargarConRedireccionesHttps(remota.apkUrl, temporal)
        if (!descargadoOk || !esApkValido(context, temporal, remota.versionCode)) {
            temporal.delete()
            return null
        }

        if (!temporal.renameTo(destinoFinal)) {
            temporal.copyTo(destinoFinal, overwrite = true)
            temporal.delete()
        }
        return if (destinoFinal.exists()) destinoFinal else null
    }

    private fun descargarConRedireccionesHttps(urlInicial: String, destino: File): Boolean {
        var urlActual = urlInicial
        var saltos = 0

        while (saltos <= MAX_REDIRECTS) {
            val parsed = URL(urlActual)
            if (!parsed.protocol.equals("https", ignoreCase = true)) {
                return false
            }

            val conn = (parsed.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                useCaches = false
                setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            }

            try {
                val code = conn.responseCode
                if (code in listOf(
                        HttpURLConnection.HTTP_MOVED_PERM,
                        HttpURLConnection.HTTP_MOVED_TEMP,
                        HttpURLConnection.HTTP_SEE_OTHER,
                        307,
                        308
                    )
                ) {
                    val location = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (location.isEmpty()) return false
                    urlActual = URL(parsed, location).toString()
                    saltos++
                    continue
                }

                if (code !in 200..299) {
                    return false
                }

                conn.inputStream.use { input ->
                    FileOutputStream(destino).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val leidos = input.read(buffer)
                            if (leidos == -1) break
                            output.write(buffer, 0, leidos)
                        }
                        output.flush()
                    }
                }
                return true
            } finally {
                conn.disconnect()
            }
        }
        return false
    }

    private fun esApkValido(context: Context, archivo: File, versionEsperada: Long): Boolean {
        if (!archivo.exists() || archivo.length() < MIN_VALID_APK_BYTES) return false

        // Verificar cabecera mágica ZIP ("PK\x03\x04")
        val magicOk = try {
            archivo.inputStream().use { ins ->
                val header = ByteArray(4)
                ins.read(header) == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        } catch (_: Exception) {
            false
        }
        if (!magicOk) return false

        // Verificar con PackageManager que el APK corresponde a este mismo applicationId y es nuevo
        return try {
            val archiveInfo = context.packageManager.getPackageArchiveInfo(archivo.absolutePath, 0)
                ?: return false
            val archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
            archiveInfo.packageName == context.packageName && archiveCode >= versionEsperada
        } catch (_: Exception) {
            false
        }
    }

    private fun limpiarApksAntiguos(context: Context, localVersionCode: Long) {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        val archivos = dir.listFiles() ?: return
        for (f in archivos) {
            if (f.name.endsWith(".part")) {
                f.delete()
                continue
            }
            val codeEnNombre = Regex("""v(\d+)\.apk$""").find(f.name)
                ?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (codeEnNombre != null && codeEnNombre <= localVersionCode) {
                f.delete()
            }
        }
    }

    private fun mostrarDialogoListoParaInstalar(
        activity: AppCompatActivity,
        remota: InfoVersionRemota,
        archivoApk: File,
        obligatoria: Boolean
    ) {
        dialogoMostrandose = true
        val tamanoMb = String.format(java.util.Locale.US, "%.1f MB", archivoApk.length() / (1024.0 * 1024.0))
        val mensaje = buildString {
            append("La versión v${remota.versionName} ($tamanoMb) ya se descargó en segundo plano y está lista para instalarse.\n\n")
            append("Novedades:\n")
            append(remota.changelog)
            append("\n\nNo perderás tu sesión ni tus datos.")
            if (obligatoria) {
                append("\n\nEsta actualización es obligatoria para seguir usando la aplicación.")
            }
        }

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(if (obligatoria) "Actualización obligatoria" else "Actualización lista para instalar")
            .setMessage(mensaje)
            .setCancelable(!obligatoria)
            .setPositiveButton("Actualizar ahora") { _, _ ->
                iniciarInstalacionEnApp(activity, remota, archivoApk)
            }
        if (!obligatoria) {
            builder.setNegativeButton("Más tarde") { _, _ ->
                versionOmitidaEnSesion = remota.versionCode
            }
        }
        val dialog = builder.create()

        dialog.setOnDismissListener {
            dialogoMostrandose = false
        }
        dialog.show()
    }

    private fun puedeInstalarPaquetes(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun iniciarInstalacionEnApp(
        activity: AppCompatActivity,
        remota: InfoVersionRemota,
        archivoApk: File
    ) {
        if (!archivoApk.exists()) {
            Toast.makeText(activity, "El archivo de actualización ya no está disponible. Reintentando...", Toast.LENGTH_SHORT).show()
            verificarEnSegundoPlano(activity)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !puedeInstalarPaquetes(activity)) {
            // En Android 8+ se requiere autorizar una única vez "Instalar apps desconocidas" para VotaApp
            actualizacionPendienteInstalar = remota to archivoApk
            esperandoPermisoInstalacion = true
            MaterialAlertDialogBuilder(activity)
                .setTitle("Autorizar instalación automática")
                .setMessage("Por seguridad de Android, activa una sola vez la opción «Permitir desde esta fuente» para que VotaApp UNAMAD pueda actualizarse sola sin salir al navegador.")
                .setPositiveButton("Activar permiso") { _, _ ->
                    try {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${activity.packageName}")
                        )
                        activity.startActivity(intent)
                    } catch (_: Exception) {
                        esperandoPermisoInstalacion = false
                        Toast.makeText(activity, "No se pudo abrir la pantalla de permisos.", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Cancelar") { _, _ ->
                    esperandoPermisoInstalacion = false
                }
                .show()
            return
        }

        lanzarInstaladorApk(activity, archivoApk)
    }

    private fun lanzarInstaladorApk(activity: AppCompatActivity, archivoApk: File) {
        try {
            val apkUri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                archivoApk
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
        } catch (e: Exception) {
            Toast.makeText(
                activity,
                "No se pudo iniciar el instalador: ${e.localizedMessage}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
