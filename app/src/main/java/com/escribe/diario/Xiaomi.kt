package com.escribe.diario

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Xiaomi (MIUI/HyperOS) tiene un permiso propio, «Inicio automático». Sin él no deja que soseol arranque en
 * segundo plano ni que se conecte a las notificaciones o a Accesibilidad, aunque esos permisos se vean activados.
 * Y se lo quita cada vez que soseol se actualiza, así que hay que revisarlo y pedirlo de nuevo.
 */
object Xiaomi {
    private const val OP_AUTO_START = 10008

    val isXiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

    /** true/false si se pudo saber; null si no es Xiaomi o el sistema no deja preguntarlo. */
    fun autostartAllowed(ctx: Context): Boolean? {
        if (!isXiaomi) return null
        return runCatching {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            val m = AppOpsManager::class.java.getMethod("checkOpNoThrow",
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
            m.invoke(ops, OP_AUTO_START, android.os.Process.myUid(), ctx.packageName) as Int == AppOpsManager.MODE_ALLOWED
        }.getOrNull()
    }

    /**
     * La lista de «Inicio automático» de Xiaomi, con un switch por app (en HyperOS no está en la información de
     * la app). Si ese teléfono no la tiene, la información de la app.
     */
    fun openAutostart(ctx: Context) {
        val list = Intent("miui.intent.action.OP_AUTO_START").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(list) }.onFailure { runCatching { ctx.startActivity(details) } }
    }
}
