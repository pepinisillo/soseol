package com.escribe.diario

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Actualizaciones fuera de la Play Store: cada versión se publica en Releases de GitHub (con ./publicar.sh) con
 * el APK llamado `soseol-<versionCode>.apk`. La app pregunta por la última, la descarga y se instala encima;
 * las historias y ajustes se quedan.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/pepinisillo/soseol/releases/latest"
    private const val EVERY = 6 * 60 * 60 * 1000L   // revisar solo al abrir, y no más de cada 6 horas

    data class Release(val code: Long, val name: String, val apkUrl: String, val notes: String)

    /** La versión nueva encontrada (null si no hay o no se ha revisado). Inicio y Ajustes la observan. */
    var available by mutableStateOf<Release?>(null)
    /** «Descargando 40 %», «Instalando…» o un error; null si no está pasando nada. */
    var status by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    /** Ya descargada: el botón pasa a «Reiniciar para actualizar». */
    var ready by mutableStateOf<Pair<Release, File>?>(null)
    /** La pantallita de progreso (como la de la musa): abierta mientras se actualiza, hasta que se pica «Después». */
    var dialog by mutableStateOf(false)
    /** Avance de la descarga, de 0 a 1, y cuánto lleva / cuánto pesa. */
    var progress by mutableStateOf(0f)
    var bytes by mutableStateOf(0L to 0L)
    private var job: kotlinx.coroutines.Job? = null
    // La descarga sigue aunque se cambie de pantalla.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Botón «Actualizar»: primero el permiso de instalar (una sola vez), luego descarga. */
    fun start(ctx: Context, rel: Release) {
        if (!canInstall(ctx)) {
            status = "Permite que soseol instale apps y vuelve a picar Actualizar."
            askInstallPermission(ctx); return
        }
        dialog = true
        if (busy || ready != null) return
        busy = true; status = null; progress = 0f
        val app = ctx.applicationContext
        job = scope.launch {
            try { ready = rel to download(app, rel); status = null }
            catch (e: kotlinx.coroutines.CancellationException) { status = null; dialog = false }
            catch (e: Exception) { Log.w("Actualizar", "descarga", e); status = "No se pudo descargar. Revisa tu internet e inténtalo otra vez." }
            busy = false
        }
    }

    /** «Cancelar» mientras descarga. */
    fun cancel() { job?.cancel() }

    /**
     * Botón «Reiniciar para actualizar»: instala encima. Android cierra soseol para instalar; una alarma la
     * vuelve a abrir en cuanto ya está la versión nueva ([ReopenActivity]).
     */
    fun restart(ctx: Context) {
        val (rel, apk) = ready ?: return
        if (busy) return
        busy = true; status = "Reiniciando…"; dialog = true
        val app = ctx.applicationContext
        ReopenActivity.schedule(app, rel.code)
        scope.launch {
            try { withContext(Dispatchers.IO) { commit(app, apk) } }
            catch (e: Exception) {
                Log.w("Actualizar", "instalar", e); ReopenActivity.cancel(app)
                status = "No se pudo instalar. Inténtalo otra vez."; busy = false
            }
        }
    }

    private const val UPDATED_ID = 4242
    /** Por si no se volvió a abrir sola: aviso de que ya se actualizó, para abrirla con un toque. */
    fun notifyUpdated(ctx: Context) {
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        if (nm.getNotificationChannel("actualizaciones") == null) nm.createNotificationChannel(
            android.app.NotificationChannel("actualizaciones", "Actualizaciones", android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, UPDATED_ID, Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        runCatching { nm.notify(UPDATED_ID, android.app.Notification.Builder(ctx, "actualizaciones")
            .setSmallIcon(R.drawable.ic_pen)
            .setContentTitle("soseol se actualizó a la ${installedName(ctx)}")
            .setContentText("Toca para abrir")
            .setContentIntent(open).setAutoCancel(true).build()) }
    }
    fun clearUpdatedNotice(ctx: Context) = ctx.getSystemService(android.app.NotificationManager::class.java).cancel(UPDATED_ID)

    fun installedCode(ctx: Context) = PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))
    fun installedName(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Pregunta a GitHub por la última versión. Devuelve la nueva, o null si ya tienes la última. Lanza si falla la red. */
    suspend fun check(ctx: Context): Release? = withContext(Dispatchers.IO) {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "soseol")
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        val code = c.responseCode
        if (code == 404) return@withContext null.also { available = null }   // todavía no hay versiones publicadas
        if (code != 200) error("GitHub respondió $code")
        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val assets = j.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { Regex("""soseol-(\d+)\.apk""").matches(it.getString("name")) } ?: return@withContext null
        val rel = Release(
            code = Regex("""\d+""").find(apk.getString("name"))!!.value.toLong(),
            name = j.optString("name").ifBlank { j.getString("tag_name") },
            apkUrl = apk.getString("browser_download_url"),
            notes = j.optString("body"))
        Store(ctx).lastUpdateCheck = System.currentTimeMillis()
        (if (rel.code > installedCode(ctx)) rel else null).also { available = it }
    }

    /** Al abrir la app: revisa en silencio si ya pasó un rato desde la última vez. */
    suspend fun checkIfDue(ctx: Context) {
        if (System.currentTimeMillis() - Store(ctx).lastUpdateCheck < EVERY) return
        runCatching { check(ctx) }.onFailure { Log.d("Actualizar", "no se pudo revisar: $it") }
    }

    /** Android pide una sola vez permitir que soseol instale apps. */
    fun canInstall(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()
    fun askInstallPermission(ctx: Context) = ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private suspend fun download(ctx: Context, rel: Release): File = withContext(Dispatchers.IO) {
        val out = File(ctx.cacheDir, "actualizacion.apk")
        var url = URL(rel.apkUrl)
        // GitHub redirige a otro servidor para el archivo; se sigue a mano por si cambia de http a https.
        var c: HttpURLConnection
        while (true) {
            c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "soseol")
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            if (c.responseCode in 300..399) { url = URL(url, c.getHeaderField("Location")); c.disconnect() } else break
        }
        if (c.responseCode != 200) error("descarga: ${c.responseCode}")
        val total = c.contentLengthLong
        c.inputStream.use { input -> out.outputStream().use { o ->
            val buf = ByteArray(64 * 1024); var done = 0L; var last = -1
            while (true) {
                val n = input.read(buf); if (n < 0) break
                o.write(buf, 0, n); done += n
                kotlin.coroutines.coroutineContext.ensureActive()
                if (total > 0) { val pct = (done * 100 / total).toInt(); if (pct != last) {
                    last = pct; status = "Descargando $pct %"; progress = done.toFloat() / total; bytes = done to total } }
            }
        } }
        out
    }

    private fun commit(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            // Desde Android 12, si soseol fue quien se instaló la última vez, se actualiza sin preguntar.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("soseol.apk", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags).intentSender)
        }
    }
}

/** Respuesta del instalador de Android: pedir confirmación si hace falta, o avisar si falló. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android pide confirmar (la primera vez): la alarma podría tapar ese aviso, así que se quita;
                // al terminar queda la notificación para volver a abrirla.
                ReopenActivity.cancel(ctx)
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit   // Android ya está abriendo la versión nueva
            else -> {
                Log.w("Actualizar", "instalación: $st ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                ReopenActivity.cancel(ctx)
                Updater.busy = false
                Updater.status = if (st == PackageInstaller.STATUS_FAILURE_ABORTED) null
                    else "No se pudo instalar la actualización."
                if (st != PackageInstaller.STATUS_FAILURE_ABORTED)
                    Toast.makeText(ctx, "No se pudo instalar la actualización.", Toast.LENGTH_LONG).show()
            }
        }
    }
}
