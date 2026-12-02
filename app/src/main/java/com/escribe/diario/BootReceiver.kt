package com.escribe.diario

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Revisa que el bloqueo siga encendido en Accesibilidad: al prender el teléfono, al actualizar soseol y cada
 * 15 minutos más o menos. La revisión periódica cubre cuando el ahorro de batería (por ejemplo al quedarse casi
 * sin carga) mata a soseol sin reiniciar el teléfono: ahí no llega ningún otro aviso.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, CHECK -> {
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updater.notifyUpdated(app)
                schedule(app)
                BlockerService.ensureEnabled(app)
                NotifService.rebind(app)
                // Por si el teléfono durmió justo a la hora del bloqueo y se pasó la revisión programada.
                NotifService.instance?.sweep()
                // Si está activado pero no conectado («No funciona»), se reconecta. Con una pausa, por si el sistema
                // lo estaba conectando por su cuenta al despertar a soseol; goAsync mantiene vivo el proceso mientras.
                val done = goAsync()
                val h = Handler(Looper.getMainLooper())
                h.postDelayed({ BlockerService.revive(app); h.postDelayed({ done.finish() }, 1500) }, 3000)
            }
        }
    }

    companion object {
        const val CHECK = "com.soseol.app.REVISAR_BLOQUEO"
        private const val EVERY = 15 * 60 * 1000L

        /** Programa la revisión periódica (reemplaza la anterior si ya estaba). Sin despertar el teléfono. */
        fun schedule(ctx: Context) {
            val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, BootReceiver::class.java).setAction(CHECK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            ctx.getSystemService(AlarmManager::class.java).setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + EVERY, EVERY, pi)
        }
    }
}
