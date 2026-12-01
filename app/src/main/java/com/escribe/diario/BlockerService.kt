package com.escribe.diario

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import java.time.LocalTime

class BlockerService : AccessibilityService() {
    private var lastBlock = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable { activeApp()?.let(::maybeBlock) }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        e ?: return
        // Si el aviso dice de qué app es, se revisa al momento.
        if (e.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED) e.packageName?.toString()?.let(::maybeBlock)
        // Además, un instante después de cualquier aviso se mira qué app quedó al frente: en Xiaomi, al volver
        // a una app desde recientes no llega «ventana nueva» y «cambiaron las ventanas» llega antes de que cambie.
        handler.removeCallbacks(check)
        handler.postDelayed(check, 350)
    }

    private fun maybeBlock(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastBlock < 1500) return
        val s = Store(this)
        // De lo más barato a lo más caro: estos avisos llegan muy seguido.
        if (!s.blockerOn || pkg !in s.blockedApps) return
        if (LocalTime.now().hour < s.cutoffHour || s.doneToday()) return
        lastBlock = now
        Log.d("Bloqueo", "bloqueando $pkg")
        // Solo se abre la app encima. Antes se mandaba también «inicio», pero en Xiaomi llega tarde y tapa a la app.
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("blocked", true))
    }

    /** El paquete de la app que está al frente (solo su nombre; no se lee lo que hay en la pantalla). */
    private fun activeApp(): String? = runCatching {
        val w = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
            ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
        val root = w?.root ?: rootInActiveWindow
        root?.packageName?.toString()
    }.getOrNull()

    override fun onServiceConnected() {
        super.onServiceConnected(); connected = true
        Store(this).accessibilityGranted = true
    }
    override fun onDestroy() {
        connected = false; handler.removeCallbacks(check)
        // Si el sistema lo apagó (o lo apagaron en Accesibilidad), un momento después se vuelve a encender.
        val app = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({ ensureEnabled(app) }, 1000)
        super.onDestroy()
    }

    companion object {
        /** Si el servicio está corriendo en este proceso (Ajustes lo muestra como «Funcionando»). */
        @Volatile var connected = false

        private fun canWrite(ctx: Context) = ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") ==
            PackageManager.PERMISSION_GRANTED

        /**
         * Si quedó apagado en Accesibilidad (al reiniciar, actualizar la app, o porque Xiaomi lo quitó) lo vuelve
         * a encender, siempre que la persona ya lo hubiera activado una vez y el bloqueo siga prendido en Ajustes de
         * soseol. Para apagarlo de verdad se usa el interruptor de soseol. Necesita el mismo permiso de adb que [revive].
         */
        fun ensureEnabled(ctx: Context): Boolean {
            val s = Store(ctx)
            if (!s.accessibilityGranted || !s.blockerOn || !canWrite(ctx)) return false
            val me = ComponentName(ctx, BlockerService::class.java).flattenToString()
            val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            val cr = ctx.contentResolver
            val list = (Settings.Secure.getString(cr, key) ?: "").split(':').filter { it.isNotBlank() }
            if (list.any { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName }) return false
            return runCatching {
                Log.d("Bloqueo", "estaba apagado en Accesibilidad: encendiéndolo")
                Settings.Secure.putString(cr, key, (list + me).joinToString(":"))
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                true
            }.getOrDefault(false)
        }

        /**
         * Si el bloqueo está activado en Accesibilidad pero el sistema lo dejó «No funciona» (pasa cuando matan
         * el proceso), lo apaga y lo vuelve a prender, igual que hacerlo a mano. Solo funciona si se dio una vez
         * el permiso por adb: `adb shell pm grant com.soseol.app android.permission.WRITE_SECURE_SETTINGS`.
         */
        fun revive(ctx: Context) {
            if (connected || !canWrite(ctx)) return
            if (ensureEnabled(ctx)) return
            val me = ComponentName(ctx, BlockerService::class.java).flattenToString()
            val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            val cr = ctx.contentResolver
            val list = (Settings.Secure.getString(cr, key) ?: "").split(':').filter { it.isNotBlank() }
            val mine = list.filter { ComponentName.unflattenFromString(it)?.packageName == ctx.packageName }
            if (mine.isEmpty()) return  // nunca lo activó: eso lo decide la persona, no se prende solo
            runCatching {
                Log.d("Bloqueo", "reactivando el servicio")
                Settings.Secure.putString(cr, key, (list - mine.toSet()).joinToString(":"))
                // Con una pausa, para que el sistema vea el «apagado» y olvide que estaba caído.
                Handler(Looper.getMainLooper()).postDelayed({
                    runCatching {
                        val now = (Settings.Secure.getString(cr, key) ?: "").split(':').filter { it.isNotBlank() }
                        Settings.Secure.putString(cr, key, (now + me).distinct().joinToString(":"))
                        Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                    }
                }, 600)
            }
        }
    }
    override fun onInterrupt() {}
}
