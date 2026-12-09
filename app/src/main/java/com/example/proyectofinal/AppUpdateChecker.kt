package com.example.proyectofinal

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Actualizaciones OTA desde GitHub (releases/version.json), todo dentro de la app:
 * 1. Consulta `version.json` en segundo plano.
 * 2. Si hay una versión nueva, descarga el APK en `cacheDir/updates/` mientras el usuario
 *    sigue usando la app (notificación silenciosa con el progreso).
 * 3. Valida el archivo (cabecera ZIP, tamaño mínimo, paquete y `versionCode`).
 * 4. Avisa de que está lista: diálogo si la app está abierta, notificación si no.
 * 5. Instala con [InstaladorActualizacion] (sesión de PackageInstaller): sin diálogo en
 *    Android 12+, con el diálogo compacto del sistema en versiones anteriores.
 */
object AppUpdateChecker {

    private const val VERSION_MANIFEST_URL =
        "https://raw.githubusercontent.com/Maickel69/VotaApp-UNAMAD/main/releases/version.json"
    private const val ALLOWED_APK_PREFIX =
        "https://github.com/Maickel69/VotaApp-UNAMAD/"
    private const val DEFAULT_APK_URL =
        "https://github.com/Maickel69/VotaApp-UNAMAD/releases/download/latest-apk/VotaApp-UNAMAD.apk"

    private const val UPDATES_SUBDIR = "updates"
    private const val MIN_VALID_APK_BYTES = 512 * 1024L // descarta respuestas HTML o truncadas
    private const val MAX_VALID_APK_BYTES = 300L * 1024 * 1024
    private const val MAX_REDIRECTS = 6

    private const val PREFS = "votaapp_actualizaciones"
    private const val PREF_PERMISO_NOTIF_PEDIDO = "permiso_notificaciones_pedido"
    private const val REQ_PERMISO_NOTIF = 4110

    data class InfoVersionRemota(
        val versionCode: Long,
        val versionName: String,
        val changelog: String,
        val apkUrl: String,
        val minVersionCode: Long = 0L
    )

    /** Actualización descargada y validada, lista para instalarse. */
    private data class ActualizacionLista(
        val remota: InfoVersionRemota,
        val apk: File,
        val obligatoria: Boolean
    )

    /** Vistas del diálogo abierto, para reflejar el avance de la instalación. */
    private class DialogoActualizacion(
        val activity: WeakReference<Activity>,
        val dialog: AlertDialog,
        val llProgreso: LinearLayout,
        val tvEstado: TextView,
        val btnInstalar: MaterialButton,
        val btnMasTarde: MaterialButton,
        val obligatoria: Boolean
    )

    @Volatile private var versionOmitidaEnSesion: Long = -1L
    @Volatile private var verificandoODescargando: Boolean = false
    @Volatile private var instalando: Boolean = false
    @Volatile private var esperandoPermisoInstalacion: Boolean = false
    @Volatile private var lista: ActualizacionLista? = null
    @Volatile private var actividadEnPrimerPlano: WeakReference<AppCompatActivity>? = null
    @Volatile private var callbacksRegistrados: Boolean = false

    private var dialogoActual: DialogoActualizacion? = null // solo hilo principal

    private val executor = Executors.newSingleThreadExecutor()
    private val principal by lazy { Handler(Looper.getMainLooper()) }

    // ---------------------------------------------------------------------
    // Manifiesto remoto (funciones puras, cubiertas por tests)
    // ---------------------------------------------------------------------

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

        val safeUrl = if (candidateUrl.startsWith(ALLOWED_APK_PREFIX)) candidateUrl else DEFAULT_APK_URL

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

    // ---------------------------------------------------------------------
    // Seguimiento de la pantalla visible
    // ---------------------------------------------------------------------

    private fun registrarSeguimientoActividad(app: Application) {
        if (callbacksRegistrados) return
        synchronized(this) {
            if (callbacksRegistrados) return
            callbacksRegistrados = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}

                override fun onActivityResumed(activity: Activity) {
                    if (activity !is AppCompatActivity) return
                    actividadEnPrimerPlano = WeakReference(activity)
                    // Vuelve de Ajustes tras conceder "Instalar apps desconocidas": instala ya.
                    if (esperandoPermisoInstalacion && puedeInstalarPaquetes(activity)) {
                        esperandoPermisoInstalacion = false
                        lista?.let { iniciarInstalacion(activity, it) }
                    }
                }

                override fun onActivityPaused(activity: Activity) {
                    if (actividadEnPrimerPlano?.get() === activity) actividadEnPrimerPlano = null
                }

                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {
                    if (dialogoActual?.activity?.get() === activity) dialogoActual = null
                }
            })
        }
    }

    // ---------------------------------------------------------------------
    // Comprobación y descarga
    // ---------------------------------------------------------------------

    fun verificarEnSegundoPlano(activity: AppCompatActivity) {
        verificar(activity, forzarDialogo = false, alNoHaberNada = null)
    }

    /** Desde la notificación "Actualización lista": muestra el diálogo aunque se pospusiera. */
    fun mostrarDesdeNotificacion(activity: AppCompatActivity, alCerrar: () -> Unit) {
        verificar(activity, forzarDialogo = true, alNoHaberNada = alCerrar)
    }

    private fun verificar(
        activity: AppCompatActivity,
        forzarDialogo: Boolean,
        alNoHaberNada: (() -> Unit)?
    ) {
        registrarSeguimientoActividad(activity.application)
        actividadEnPrimerPlano = WeakReference(activity)
        val appContext = activity.applicationContext
        val localCode = obtenerVersionCodeInstalada(appContext)

        if (localCode == null || verificandoODescargando || instalando) {
            alNoHaberNada?.invoke()
            return
        }

        // Ya descargada en esta sesión: no hace falta volver a consultar.
        val enMemoria = lista
        if (enMemoria != null && enMemoria.apk.exists() && enMemoria.remota.versionCode > localCode) {
            avisarListaParaInstalar(appContext, enMemoria, forzarDialogo, alNoHaberNada)
            return
        }

        verificandoODescargando = true
        executor.execute {
            var encontrada: ActualizacionLista? = null
            try {
                limpiarApksAntiguos(appContext, localCode)

                val remota = consultarManifestRemoto()
                val obligatoria = remota != null && requiereActualizacionObligatoria(localCode, remota)
                val hayNueva = remota != null && (requiereActualizacion(localCode, remota) || obligatoria)
                val omitida = remota != null && !obligatoria && !forzarDialogo &&
                    versionOmitidaEnSesion >= remota.versionCode

                if (remota != null && hayNueva && !omitida) {
                    principal.post { pedirPermisoNotificaciones() }
                    val apk = prepararODescargarApkSilencioso(appContext, remota)
                    if (apk != null) encontrada = ActualizacionLista(remota, apk, obligatoria)
                }
            } catch (_: Exception) {
                // En segundo plano: un fallo de red no debe molestar al usuario.
            } finally {
                verificandoODescargando = false
            }

            val resultado = encontrada
            principal.post {
                if (resultado == null) {
                    alNoHaberNada?.invoke()
                } else {
                    lista = resultado
                    avisarListaParaInstalar(appContext, resultado, forzarDialogo, alNoHaberNada)
                }
            }
        }
    }

    /** Diálogo si hay una pantalla de la app visible; si no, notificación. Hilo principal. */
    private fun avisarListaParaInstalar(
        context: Context,
        actualizacion: ActualizacionLista,
        forzarDialogo: Boolean,
        alCerrar: (() -> Unit)?
    ) {
        val omitida = !actualizacion.obligatoria && !forzarDialogo &&
            versionOmitidaEnSesion >= actualizacion.remota.versionCode
        if (omitida) {
            alCerrar?.invoke()
            return
        }
        val activity = actividadEnPrimerPlano?.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            NotificacionesActualizacion.mostrarLista(context, actualizacion.remota.versionName)
            alCerrar?.invoke()
            return
        }
        if (dialogoActual?.dialog?.isShowing == true) {
            alCerrar?.invoke()
            return
        }
        NotificacionesActualizacion.cancelar(context)
        mostrarDialogo(activity, actualizacion, alCerrar)
    }

    private fun obtenerVersionCodeInstalada(context: Context): Long? = try {
        val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        PackageInfoCompat.getLongVersionCode(pInfo)
    } catch (_: Exception) {
        null
    }

    private fun obtenerVersionNameInstalada(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    } catch (_: Exception) {
        ""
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
     * Descarga el APK a un `.part` y lo renombra solo tras validarlo. Si ya estaba
     * descargado y es válido, no vuelve a gastar datos.
     */
    private fun prepararODescargarApkSilencioso(context: Context, remota: InfoVersionRemota): File? {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        if (!dir.exists() && !dir.mkdirs()) return null

        val destinoFinal = File(dir, "VotaApp-UNAMAD-v${remota.versionCode}.apk")
        if (esApkValido(context, destinoFinal, remota.versionCode)) return destinoFinal
        if (destinoFinal.exists()) destinoFinal.delete()

        val temporal = File(dir, "VotaApp-UNAMAD-v${remota.versionCode}.apk.part")
        if (temporal.exists()) temporal.delete()

        var ultimoPorcentaje = -1L
        val descargadoOk = try {
            descargarConRedireccionesHttps(remota.apkUrl, temporal) { leidos, total ->
                val porcentaje = if (total > 0) (leidos * 100) / total else -1L
                if (porcentaje != ultimoPorcentaje && (porcentaje < 0 || porcentaje % 5 == 0L)) {
                    ultimoPorcentaje = porcentaje
                    NotificacionesActualizacion.mostrarProgreso(context, remota.versionName, leidos, total)
                }
            }
        } finally {
            NotificacionesActualizacion.cancelar(context)
        }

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

    private fun descargarConRedireccionesHttps(
        urlInicial: String,
        destino: File,
        alProgresar: (leidos: Long, total: Long) -> Unit
    ): Boolean {
        var urlActual = urlInicial
        var saltos = 0

        while (saltos <= MAX_REDIRECTS) {
            val parsed = URL(urlActual)
            if (!parsed.protocol.equals("https", ignoreCase = true)) return false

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
                if (code !in 200..299) return false

                val total = conn.contentLengthLong
                if (total > MAX_VALID_APK_BYTES) return false

                conn.inputStream.use { input ->
                    FileOutputStream(destino).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var leidos = 0L
                        alProgresar(0L, total)
                        while (true) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            output.write(buffer, 0, n)
                            leidos += n
                            if (leidos > MAX_VALID_APK_BYTES) return false
                            alProgresar(leidos, total)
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

        // Cabecera mágica ZIP ("PK\x03\x04")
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

        // Mismo applicationId y versión nueva. La firma la comprueba Android al instalar.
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
            if (codeEnNombre != null && codeEnNombre <= localVersionCode) f.delete()
        }
    }

    /** Android 13+: pide una sola vez permiso para avisar con notificaciones. */
    private fun pedirPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val activity = actividadEnPrimerPlano?.get() ?: return
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(PREF_PERMISO_NOTIF_PEDIDO, false)) return
        prefs.edit().putBoolean(PREF_PERMISO_NOTIF_PEDIDO, true).apply()
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQ_PERMISO_NOTIF
        )
    }

    // ---------------------------------------------------------------------
    // Diálogo
    // ---------------------------------------------------------------------

    private fun mostrarDialogo(
        activity: AppCompatActivity,
        actualizacion: ActualizacionLista,
        alCerrar: (() -> Unit)?
    ) {
        val remota = actualizacion.remota
        val obligatoria = actualizacion.obligatoria
        val vista = activity.layoutInflater.inflate(R.layout.dialog_actualizacion, null)

        val tamanoMb = String.format(Locale.US, "%.1f MB", actualizacion.apk.length() / (1024.0 * 1024.0))
        vista.findViewById<TextView>(R.id.tvUpdTitulo).setText(
            if (obligatoria) R.string.upd_titulo_obligatoria else R.string.upd_titulo_lista
        )
        vista.findViewById<TextView>(R.id.tvUpdSubtitulo).text = if (obligatoria) {
            activity.getString(R.string.upd_subtitulo_obligatoria)
        } else {
            activity.getString(R.string.upd_subtitulo_lista, tamanoMb)
        }
        vista.findViewById<TextView>(R.id.tvUpdVersionActual).text =
            activity.getString(R.string.upd_version, obtenerVersionNameInstalada(activity))
        vista.findViewById<TextView>(R.id.tvUpdVersionNueva).text =
            activity.getString(R.string.upd_version, remota.versionName)
        vista.findViewById<TextView>(R.id.tvUpdNovedades).text = remota.changelog

        val btnInstalar = vista.findViewById<MaterialButton>(R.id.btnUpdInstalar)
        val btnMasTarde = vista.findViewById<MaterialButton>(R.id.btnUpdMasTarde)
        btnMasTarde.visibility = if (obligatoria) View.GONE else View.VISIBLE

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(vista)
            .setCancelable(!obligatoria)
            .create()
        dialog.setCanceledOnTouchOutside(false)

        val ui = DialogoActualizacion(
            activity = WeakReference(activity),
            dialog = dialog,
            llProgreso = vista.findViewById(R.id.llUpdProgreso),
            tvEstado = vista.findViewById(R.id.tvUpdEstado),
            btnInstalar = btnInstalar,
            btnMasTarde = btnMasTarde,
            obligatoria = obligatoria
        )

        btnInstalar.setOnClickListener { iniciarInstalacion(activity, actualizacion) }
        btnMasTarde.setOnClickListener {
            versionOmitidaEnSesion = remota.versionCode
            // Queda en la barra de notificaciones para instalarla cuando quiera.
            NotificacionesActualizacion.mostrarLista(activity.applicationContext, remota.versionName)
            dialog.dismiss()
        }
        dialog.setOnDismissListener {
            // Cerrarlo con "atrás" cuenta como "Más tarde": no reaparece en cada pantalla.
            if (!obligatoria && !instalando) versionOmitidaEnSesion = remota.versionCode
            if (dialogoActual === ui) dialogoActual = null
            alCerrar?.invoke()
        }

        dialogoActual = ui
        dialog.show()
        if (instalando) mostrarEstadoInstalando(R.string.upd_estado_instalando)
    }

    private fun mostrarEstadoInstalando(textoRes: Int) {
        val ui = dialogoActual ?: return
        ui.llProgreso.visibility = View.VISIBLE
        ui.tvEstado.setText(textoRes)
        ui.btnInstalar.isEnabled = false
        ui.btnMasTarde.isEnabled = false
        ui.dialog.setCancelable(false)
    }

    private fun restaurarBotonesDialogo() {
        val ui = dialogoActual ?: return
        ui.llProgreso.visibility = View.GONE
        ui.btnInstalar.isEnabled = true
        ui.btnMasTarde.isEnabled = true
        ui.dialog.setCancelable(!ui.obligatoria)
    }

    // ---------------------------------------------------------------------
    // Instalación
    // ---------------------------------------------------------------------

    private fun puedeInstalarPaquetes(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    private fun iniciarInstalacion(activity: AppCompatActivity, actualizacion: ActualizacionLista) {
        if (instalando) return
        val appContext = activity.applicationContext

        if (!actualizacion.apk.exists()) {
            lista = null
            Toast.makeText(activity, R.string.upd_error_archivo, Toast.LENGTH_SHORT).show()
            dialogoActual?.dialog?.dismiss()
            verificarEnSegundoPlano(activity)
            return
        }

        if (!puedeInstalarPaquetes(activity)) {
            // Android 8+: hay que autorizar una vez "Instalar apps desconocidas" para VotaApp.
            esperandoPermisoInstalacion = true
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.upd_permiso_titulo)
                .setMessage(R.string.upd_permiso_mensaje)
                .setPositiveButton(R.string.upd_permiso_btn) { _, _ ->
                    try {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}")
                            )
                        )
                    } catch (_: Exception) {
                        esperandoPermisoInstalacion = false
                        Toast.makeText(activity, R.string.upd_permiso_error, Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(R.string.upd_cancelar) { _, _ -> esperandoPermisoInstalacion = false }
                .show()
            return
        }

        instalando = true
        NotificacionesActualizacion.cancelar(appContext)
        mostrarEstadoInstalando(R.string.upd_estado_preparando)
        executor.execute {
            try {
                InstaladorActualizacion.instalar(appContext, actualizacion.apk, actualizacion.remota.versionName)
                principal.post { mostrarEstadoInstalando(R.string.upd_estado_instalando) }
            } catch (e: Exception) {
                principal.post {
                    alTerminarInstalacion(appContext, exito = false, mensaje = e.localizedMessage, cancelada = false)
                }
            }
        }
    }

    /** El sistema pide confirmación (Android < 12 o si lo exige). Lo llama el receptor. */
    fun pedirConfirmacionInstalacion(context: Context, confirmar: Intent, versionName: String) {
        principal.post {
            val activity = actividadEnPrimerPlano?.get()
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                try {
                    activity.startActivity(confirmar)
                    return@post
                } catch (_: Exception) {
                    // Si no se puede abrir aquí, se ofrece desde la notificación.
                }
            }
            NotificacionesActualizacion.mostrarConfirmar(context.applicationContext, versionName, confirmar)
        }
    }

    /** Resultado final de la sesión. Si tuvo éxito, Android ya está reiniciando la app. */
    fun alTerminarInstalacion(context: Context, exito: Boolean, mensaje: String?, cancelada: Boolean) {
        principal.post {
            instalando = false
            if (exito) return@post
            InstaladorActualizacion.marcarInstalacionOta(context, false)
            restaurarBotonesDialogo()
            if (cancelada) return@post
            val detalle = context.getString(R.string.upd_error_instalar, mensaje.orEmpty().ifBlank { "-" })
            val activity = actividadEnPrimerPlano?.get()
            if (activity != null) {
                Toast.makeText(activity, detalle, Toast.LENGTH_LONG).show()
            } else {
                NotificacionesActualizacion.mostrarError(context.applicationContext, detalle)
            }
        }
    }
}
