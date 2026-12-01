package com.escribe.diario

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Vuelve a abrir soseol después de actualizarse. Una app no puede abrirse sola desde segundo plano, pero una
 * alarma tipo despertador sí (y sobrevive a la actualización). Esta pantalla invisible revisa: si ya está la
 * versión nueva abre soseol; si todavía se está instalando, vuelve a intentar en unos segundos (hasta 3 minutos).
 */
class ReopenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val code = intent.getLongExtra(CODE, 0)
        val tries = intent.getIntExtra(TRIES, 0)
        if (Updater.installedCode(this) >= code) {
            Updater.clearUpdatedNotice(this)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } else if (tries < 60) schedule(this, code, tries + 1)   // hasta 3 minutos: Play Protect puede detener la instalación con su aviso
        finish()
    }

    companion object {
        private const val CODE = "code"
        private const val TRIES = "tries"
        private const val ID = 7171

        private fun pending(ctx: Context, code: Long = 0, tries: Int = 0) = PendingIntent.getActivity(ctx, ID,
            Intent(ctx, ReopenActivity::class.java).putExtra(CODE, code).putExtra(TRIES, tries)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun schedule(ctx: Context, code: Long, tries: Int = 0) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) return
            val pi = pending(ctx, code, tries)
            runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(System.currentTimeMillis() + 3000, pi), pi) }
        }

        fun cancel(ctx: Context) = ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx))
    }
}
