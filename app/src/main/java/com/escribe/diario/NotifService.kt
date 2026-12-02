package com.escribe.diario

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat

/**
 * Mientras una app está bloqueada, sus notificaciones no se pueden picar: si se pica la de un mensaje de
 * Instagram, Instagram abre la conversación y da «visto» antes de que el bloqueo alcance a taparla.
 * Así que soseol quita la original y pone una copia igual; al picar la copia se abre soseol. Si para entonces
 * ya escribiste, la copia abre lo mismo que la original (la conversación). No se pierde ninguna.
 */
class NotifService : NotificationListenerService() {

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val atCutoff = Runnable { sweep(); scheduleSweep() }

    override fun onListenerConnected() {
        connected = true; instance = this
        sweep(); scheduleSweep()
    }
    override fun onListenerDisconnected() { connected = false; instance = null; handler.removeCallbacks(atCutoff) }

    /**
     * Revisa las notificaciones que ya están en la barra. Hace falta al empezar el bloqueo: una que llegó antes de
     * la hora sigue siendo la original y, si se pica, abre la app y da «visto».
     */
    fun sweep() { runCatching { activeNotifications?.forEach(::handle) } }

    /** Programa la revisión para la próxima hora de bloqueo (hoy o mañana). */
    private fun scheduleSweep() {
        handler.removeCallbacks(atCutoff)
        val now = java.time.LocalDateTime.now()
        var at = now.toLocalDate().atTime(Store(this).cutoffHour, 0)
        if (!at.isAfter(now)) at = at.plusDays(1)
        handler.postDelayed(atCutoff, java.time.Duration.between(now, at).toMillis() + 1000)
    }
    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg == packageName || !Store(this).blockingNow(pkg)) return
        val n = sbn.notification
        // Llamadas y avisos fijos (subiendo una foto, en vivo…) se dejan: no dan «visto» y quitarlos estorba.
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
            n.category == Notification.CATEGORY_CALL) return
        // El resumen de un grupo («3 mensajes nuevos») solo se quita; cada mensaje lleva su copia.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY == 0) mirror(sbn)
        cancelNotification(sbn.key)
    }

    private fun mirror(sbn: StatusBarNotification) {
        val n = sbn.notification
        val x = n.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE) ?: x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
        val text = x.getCharSequence(Notification.EXTRA_TEXT)
        val big = x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: text
        if (title == null && text == null) return
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)) }
            .getOrDefault(sbn.packageName)
        val id = sbn.key.hashCode()
        originals[id] = Original(sbn.packageName, n.contentIntent)

        ensureChannel(this)
        val open = PendingIntent.getActivity(this, id, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_ID, id).putExtra(EXTRA_PKG, sbn.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val copy = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_pen)
            .setSubText(label)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setWhen(n.`when`).setShowWhen(true)
            .setContentIntent(open)
            .setGroup("pausa:${sbn.packageName}")
            .apply { n.getLargeIcon()?.let(::setLargeIcon) }
            .build()
        getSystemService(NotificationManager::class.java).notify(id, copy)
        Log.d("Bloqueo", "notificación de ${sbn.packageName} desviada a soseol")
    }

    private class Original(val pkg: String, val intent: PendingIntent?)

    companion object {
        @Volatile var connected = false
        /** El servicio conectado, para pedirle una revisión desde fuera (la revisión periódica). */
        @Volatile var instance: NotifService? = null
        const val EXTRA_ID = "notif_id"
        const val EXTRA_PKG = "notif_pkg"
        private const val CHANNEL = "pausa"
        /** Lo que abría cada notificación original. Si el proceso muere se pierde y se abre la app sin más. */
        private val originals = java.util.concurrent.ConcurrentHashMap<Int, Original>()

        fun enabled(ctx: Context) = ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)

        /** Si el sistema lo desconectó (Xiaomi lo hace al matar la app), pide que lo vuelva a conectar. */
        fun rebind(ctx: Context) {
            if (enabled(ctx) && !connected)
                runCatching { requestRebind(ComponentName(ctx, NotifService::class.java)) }
        }

        private fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) != null) return
            // Sin sonido: la original ya sonó antes de que soseol la cambiara.
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Notificaciones en pausa",
                NotificationManager.IMPORTANCE_LOW).apply {
                description = "Notificaciones de apps bloqueadas: se abren hasta que escribas."
            })
        }

        /**
         * Se picó una copia y ya no hay bloqueo: abre lo mismo que abría la original (la conversación). Se llama
         * desde la pantalla de soseol, que está al frente, así Android deja abrir la otra app.
         */
        fun openOriginal(activity: android.app.Activity, id: Int, pkg: String) {
            activity.getSystemService(NotificationManager::class.java).cancel(id)
            val pi = originals.remove(id)?.intent
            val sent = pi != null && runCatching {
                val opts = ActivityOptions.makeBasic()
                if (Build.VERSION.SDK_INT >= 34) opts.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(activity, 0, null, null, null, null, opts.toBundle())
            }.isSuccess
            if (!sent) activity.packageManager.getLaunchIntentForPackage(pkg)?.let {
                activity.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
