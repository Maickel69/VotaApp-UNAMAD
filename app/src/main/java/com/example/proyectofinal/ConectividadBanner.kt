package com.example.proyectofinal

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Añade un aviso superior cuando el dispositivo se queda sin conexión.
 * Se registra mientras la Activity vive y se retira en onDestroy.
 */
fun AppCompatActivity.configurarBannerConectividad() {
    val raiz = findViewById<ViewGroup>(android.R.id.content) ?: return
    val densidad = resources.displayMetrics.density
    val paddingBase = (10 * densidad).toInt()

    val banner = TextView(this).apply {
        text = "Sin conexión · los cambios se reintentarán al reconectar"
        setTextColor(ContextCompat.getColor(context, R.color.on_danger))
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.texto_label))
        gravity = Gravity.CENTER
        setBackgroundColor(ContextCompat.getColor(context, R.color.danger))
        setPadding(paddingBase, paddingBase, paddingBase, paddingBase)
        visibility = View.GONE
    }
    raiz.addView(
        banner,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        )
    )
    ViewCompat.setOnApplyWindowInsetsListener(banner) { v, insets ->
        val barraEstado = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
        v.setPadding(v.paddingLeft, barraEstado + paddingBase, v.paddingRight, v.paddingBottom)
        insets
    }

    val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread { banner.visibility = View.GONE }
        }

        override fun onLost(network: Network) {
            runOnUiThread { banner.visibility = View.VISIBLE }
        }
    }
    connectivity.registerDefaultNetworkCallback(callback)
    if (!connectivity.estaConectado()) banner.visibility = View.VISIBLE

    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) {
            connectivity.unregisterNetworkCallback(callback)
        }
    })
}

private fun ConnectivityManager.estaConectado(): Boolean {
    val capacidades = getNetworkCapabilities(activeNetwork) ?: return false
    return capacidades.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
