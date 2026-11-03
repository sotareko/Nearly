package com.melnikgames.rave
import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.lang.ref.WeakReference
object NetGuard {
    private const val REQUIRE_VALIDATED = true
    private const val OFFLINE_DELAY_MS = 1200L
    private val main = Handler(Looper.getMainLooper())
    private val recheck = Runnable { evaluate() }
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var started = 0
    private var current: WeakReference<Activity>? = null
    private var dialog: AlertDialog? = null
    private var owner: WeakReference<Activity>? = null
    fun isOnline(ctx: Context): Boolean {
        return try {
            val cm = ctx.applicationContext
                .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val n = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(n) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (!REQUIRE_VALIDATED || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        } catch (e: Exception) {
            true
        }
    }
    fun start(activity: Activity) {
        started++
        current = WeakReference(activity)
        register(activity)
        activity.window.decorView.post { evaluate() }
    }
    fun stop(activity: Activity) {
        if (started > 0) started--
        if (owner?.get() === activity) dismiss()
        if (current?.get() === activity) current = null
        if (started <= 0) {
            started = 0
            unregister(activity)
            main.removeCallbacks(recheck)
        }
    }
    private fun register(ctx: Context) {
        if (callback != null) return
        val cm = ctx.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed()
            override fun onLost(network: Network) = changed()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = changed()
        }
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                cb
            )
            callback = cb
        } catch (e: Exception) {
        }
    }
    private fun unregister(ctx: Context) {
        val cb = callback ?: return
        callback = null
        try {
            val cm = ctx.applicationContext
                .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (e: Exception) {
        }
    }
    private fun changed() {
        main.post {
            main.removeCallbacks(recheck)
            val a = current?.get()
            val delay = if (a != null && isOnline(a)) 0L else OFFLINE_DELAY_MS
            main.postDelayed(recheck, delay)
        }
    }
    private fun evaluate() {
        val a = current?.get() ?: return
        if (a.isFinishing || a.isDestroyed) return
        if (isOnline(a)) dismiss() else show(a)
    }
    private fun dismiss() {
        val d = dialog
        dialog = null
        owner = null
        try {
            d?.dismiss()
        } catch (e: Exception) {
        }
    }
    private fun show(a: Activity) {
        if (dialog?.isShowing == true && owner?.get() === a) return
        dismiss()
        val dlg = MaterialAlertDialogBuilder(a)
            .setTitle("Нет подключения")
            .setMessage("Для работы Nearly нужен интернет. Проверь соединение и попробуй снова.")
            .setCancelable(false)
            .setPositiveButton("Повторить", null)
            .setNegativeButton("Выйти") { _, _ -> a.finishAffinity() }
            .create()
        dlg.setCanceledOnTouchOutside(false)
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (isOnline(a)) {
                    dismiss()
                } else {
                    Toast.makeText(a, "Интернета всё ещё нет", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog = dlg
        owner = WeakReference(a)
        try {
            dlg.show()
        } catch (e: Exception) {
            dialog = null
            owner = null
        }
    }
}
