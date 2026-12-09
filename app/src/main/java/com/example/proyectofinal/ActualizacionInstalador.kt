package com.example.proyectofinal

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.annotation.WorkerThread
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File

/**
 * Instala una actualización ya descargada con la API de sesiones de [PackageInstaller].
 *
 * - En Android 12+ la app se actualiza a sí misma sin ningún diálogo
 *   (`USER_ACTION_NOT_REQUIRED` + permiso `UPDATE_PACKAGES_WITHOUT_USER_ACTION`).
 * - En versiones anteriores, o si el sistema lo exige, llega `STATUS_PENDING_USER_ACTION`
 *   y se muestra el diálogo compacto del sistema ("¿Deseas actualizar esta app?") encima
 *   de la app, sin abrir el instalador a pantalla completa.
 *
 * Android siempre cierra el proceso de la app al reemplazar su APK: tras instalarse,
 * [AppActualizadaReceiver] avisa con una notificación para volver a abrirla.
 */
object InstaladorActualizacion {

    const val ACCION_RESULTADO = "com.example.proyectofinal.action.RESULTADO_INSTALACION"
    const val EXTRA_VERSION_NAME = "upd_version_name"

    private const val PREFS = "votaapp_actualizaciones"
    private const val PREF_INSTALACION_OTA = "instalacion_ota_en_curso"

    /** Copia el APK en una sesión y la confirma. Lanza excepción si no se pudo confirmar. */
    @WorkerThread
    fun instalar(context: Context, apk: File, versionName: String) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        var confirmada = false
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                val resultado = Intent(context, ResultadoInstalacionReceiver::class.java).apply {
                    action = ACCION_RESULTADO
                    putExtra(EXTRA_VERSION_NAME, versionName)
                }
                // El sistema añade el estado como extra: el PendingIntent debe ser mutable (es explícito).
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, resultado, flags)
                marcarInstalacionOta(context, true)
                session.commit(pendingIntent.intentSender)
                confirmada = true
            }
        } finally {
            if (!confirmada) {
                marcarInstalacionOta(context, false)
                runCatching { installer.abandonSession(sessionId) }
            }
        }
    }

    fun marcarInstalacionOta(context: Context, enCurso: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(PREF_INSTALACION_OTA, enCurso)
            .apply()
    }

    /** Devuelve si había una instalación OTA en curso y borra la marca. */
    fun consumirInstalacionOta(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enCurso = prefs.getBoolean(PREF_INSTALACION_OTA, false)
        if (enCurso) prefs.edit().putBoolean(PREF_INSTALACION_OTA, false).apply()
        return enCurso
    }
}

/** Recibe el resultado de la sesión de instalación (receptor no exportado). */
class ResultadoInstalacionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != InstaladorActualizacion.ACCION_RESULTADO) return
        val versionName = intent.getStringExtra(InstaladorActualizacion.EXTRA_VERSION_NAME).orEmpty()
        when (val estado = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmar = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirmar == null) {
                    AppUpdateChecker.alTerminarInstalacion(context, exito = false, mensaje = null, cancelada = false)
                } else {
                    AppUpdateChecker.pedirConfirmacionInstalacion(context, confirmar, versionName)
                }
            }
            PackageInstaller.STATUS_SUCCESS ->
                AppUpdateChecker.alTerminarInstalacion(context, exito = true, mensaje = null, cancelada = false)
            else -> AppUpdateChecker.alTerminarInstalacion(
                context,
                exito = false,
                mensaje = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                cancelada = estado == PackageInstaller.STATUS_FAILURE_ABORTED
            )
        }
    }
}

/** Tras actualizarse con la OTA, avisa al usuario para que vuelva a abrir la app. */
class AppActualizadaReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Solo si la instaló nuestra OTA: no al instalar desde Android Studio ni a mano.
        if (!InstaladorActualizacion.consumirInstalacionOta(context)) return
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
        NotificacionesActualizacion.mostrarActualizada(context, versionName)
    }
}

/**
 * Abre el diálogo de actualización encima de la pantalla actual al tocar la notificación
 * "Actualización lista". Es transparente y se cierra con el diálogo.
 */
class ActualizacionActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppUpdateChecker.mostrarDesdeNotificacion(this) { if (!isFinishing) finish() }
    }
}

object NotificacionesActualizacion {

    private const val CANAL = "actualizaciones"
    private const val ID_NOTIFICACION = 4101
    private const val REQ_ABRIR = 4102
    private const val REQ_CONFIRMAR = 4103

    private fun crearCanal(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val canal = NotificationChannel(
            CANAL,
            context.getString(R.string.upd_canal_nombre),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = context.getString(R.string.upd_canal_descripcion) }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(canal)
    }

    fun puedeNotificar(context: Context): Boolean {
        val permiso = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permiso && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun publicar(context: Context, builder: NotificationCompat.Builder) {
        if (!puedeNotificar(context)) return
        crearCanal(context)
        try {
            NotificationManagerCompat.from(context).notify(ID_NOTIFICACION, builder.build())
        } catch (_: SecurityException) {
            // El usuario retiró el permiso justo ahora: no hay nada que mostrar.
        }
    }

    private fun base(context: Context) = NotificationCompat.Builder(context, CANAL)
        .setSmallIcon(R.drawable.ic_download)
        .setColor(ContextCompat.getColor(context, R.color.primary))
        .setCategory(NotificationCompat.CATEGORY_STATUS)

    fun mostrarProgreso(context: Context, versionName: String, leidos: Long, total: Long) {
        val builder = base(context)
            .setContentTitle(context.getString(R.string.upd_notif_descargando, versionName))
            .setContentText(context.getString(R.string.upd_notif_descargando_detalle))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
        if (total > 0) {
            builder.setProgress(100, ((leidos * 100) / total).toInt().coerceIn(0, 100), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        publicar(context, builder)
    }

    fun mostrarLista(context: Context, versionName: String) {
        val abrir = Intent(context, ActualizacionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = PendingIntent.getActivity(
            context, REQ_ABRIR, abrir,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        publicar(
            context,
            base(context)
                .setContentTitle(context.getString(R.string.upd_notif_lista_titulo, versionName))
                .setContentText(context.getString(R.string.upd_notif_lista_texto))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
        )
    }

    /** La app está en segundo plano y el sistema pide confirmar: se confirma al tocar. */
    fun mostrarConfirmar(context: Context, versionName: String, confirmar: Intent) {
        val pendingIntent = PendingIntent.getActivity(
            context, REQ_CONFIRMAR, confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        publicar(
            context,
            base(context)
                .setContentTitle(context.getString(R.string.upd_notif_confirmar_titulo))
                .setContentText(context.getString(R.string.upd_notif_confirmar_texto, versionName))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
        )
    }

    fun mostrarActualizada(context: Context, versionName: String) {
        val abrir = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        val pendingIntent = PendingIntent.getActivity(
            context, REQ_ABRIR, abrir,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        publicar(
            context,
            base(context)
                .setSmallIcon(R.drawable.ic_check_circle)
                .setContentTitle(context.getString(R.string.upd_notif_actualizada_titulo))
                .setContentText(context.getString(R.string.upd_notif_actualizada_texto, versionName))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
        )
    }

    fun mostrarError(context: Context, detalle: String) {
        publicar(
            context,
            base(context)
                .setContentTitle(context.getString(R.string.upd_notif_error_titulo))
                .setContentText(detalle)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
        )
    }

    fun cancelar(context: Context) {
        NotificationManagerCompat.from(context).cancel(ID_NOTIFICACION)
    }
}
