package com.example.proyectofinal

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

private const val PREFS_THEME = "votaapp_theme_prefs"
private const val KEY_DARK_MODE = "civic_dark_mode_v2"

/**
 * Aplica el tema editorial Paper Ballot (Claro por defecto) o Nocturnal Canopy (Oscuro)
 * según la preferencia guardada del usuario.
 */
fun AppCompatActivity.aplicarTemaGuardado() {
    val prefs = getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
    val usarOscuro = prefs.getBoolean(KEY_DARK_MODE, false)
    val targetMode = if (usarOscuro) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
    if (AppCompatDelegate.getDefaultNightMode() != targetMode) {
        AppCompatDelegate.setDefaultNightMode(targetMode)
    }
}

private fun AppCompatActivity.sincronizarBarrasSistema() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    // enableEdgeToEdge() elige el velo de la barra de navegación según el modo del SISTEMA,
    // no según el tema elegido en la app: con sistema oscuro y app clara quedaba una franja gris.
    // Las barras inferiores de cada pantalla ya pintan su fondo bajo la barra del sistema.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = false
    }
    @Suppress("DEPRECATION")
    window.navigationBarColor = Color.TRANSPARENT
    val esClaro = !esModoOscuroActivo()
    WindowInsetsControllerCompat(window, window.decorView).apply {
        isAppearanceLightStatusBars = esClaro
        isAppearanceLightNavigationBars = esClaro
    }
}

/**
 * Configura Edge-to-Edge continuo adaptando el contraste de los íconos de estado
 * y navegación al modo Paper Ballot (claro) o Nocturnal Canopy (oscuro).
 */
fun AppCompatActivity.configurarEdgeToEdgeConHeader(scrollRaiz: View, headerView: View) {
    aplicarTemaGuardado()
    sincronizarBarrasSistema()

    val headerTopBase = headerView.paddingTop
    val scrollLeftBase = scrollRaiz.paddingLeft
    val scrollRightBase = scrollRaiz.paddingRight
    val scrollBottomBase = scrollRaiz.paddingBottom

    ViewCompat.setOnApplyWindowInsetsListener(scrollRaiz) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())

        headerView.setPadding(
            headerView.paddingLeft,
            headerTopBase + bars.top,
            headerView.paddingRight,
            headerView.paddingBottom
        )

        v.setPadding(
            scrollLeftBase + bars.left,
            v.paddingTop,
            scrollRightBase + bars.right,
            scrollBottomBase + maxOf(bars.bottom, ime.bottom)
        )
        insets
    }
}

fun AppCompatActivity.esModoOscuroActivo(): Boolean {
    val nightMask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    return nightMask == Configuration.UI_MODE_NIGHT_YES
}

/**
 * Edge-to-edge para pantallas cuyo contenido vive en un RecyclerView:
 * los insets laterales e inferiores (incluido el IME) se aplican al propio RecyclerView.
 */
fun AppCompatActivity.configurarEdgeToEdgeRecycler(recycler: androidx.recyclerview.widget.RecyclerView) {
    aplicarTemaGuardado()
    sincronizarBarrasSistema()

    val baseLeft = recycler.paddingLeft
    val baseRight = recycler.paddingRight
    val baseBottom = recycler.paddingBottom

    ViewCompat.setOnApplyWindowInsetsListener(recycler) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        v.setPadding(
            baseLeft + bars.left,
            v.paddingTop,
            baseRight + bars.right,
            baseBottom + maxOf(bars.bottom, ime.bottom)
        )
        insets
    }
}

fun AppCompatActivity.alternarModoOscuro() {
    val nuevoOscuro = !esModoOscuroActivo()
    getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_DARK_MODE, nuevoOscuro)
        .apply()
    AppCompatDelegate.setDefaultNightMode(
        if (nuevoOscuro) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
    )
}

fun AppCompatActivity.configurarEdgeToEdgeDashboard(
    raiz: View,
    topBarView: View,
    bottomNavView: View
) {
    aplicarTemaGuardado()
    sincronizarBarrasSistema()

    val topBase = topBarView.paddingTop
    val bottomBase = bottomNavView.paddingBottom
    val leftBase = raiz.paddingLeft
    val rightBase = raiz.paddingRight

    ViewCompat.setOnApplyWindowInsetsListener(raiz) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        topBarView.setPadding(
            topBarView.paddingLeft,
            topBase + bars.top,
            topBarView.paddingRight,
            topBarView.paddingBottom
        )
        bottomNavView.setPadding(
            bottomNavView.paddingLeft,
            bottomNavView.paddingTop,
            bottomNavView.paddingRight,
            bottomBase + bars.bottom
        )
        v.setPadding(leftBase + bars.left, v.paddingTop, rightBase + bars.right, v.paddingBottom)
        insets
    }
}
