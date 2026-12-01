package com.escribe.diario

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Al prender el teléfono o actualizar soseol, revisa que el bloqueo siga encendido en Accesibilidad. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED)
            BlockerService.ensureEnabled(ctx)
    }
}
