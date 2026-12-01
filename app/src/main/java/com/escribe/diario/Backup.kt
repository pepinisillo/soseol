package com.escribe.diario

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Respaldo de todo lo que la persona crea en soseol, en un solo .zip que guarda donde quiera:
 * historias, borrador, portadas, ajustes, gustos de la musa, retos usados y el reto del día.
 * No van las API keys (para que el archivo se pueda mandar o subir sin riesgo), ni los modelos de IA
 * (pesan GB y se vuelven a descargar), ni cosas de este teléfono (permisos, última revisión de actualizaciones).
 */
object Backup {
    private const val PREFS = "escribe"
    private const val FORMAT = 1
    /** Lo que no se guarda ni se pisa al restaurar. */
    private fun skip(key: String) = key.startsWith("apikey") || key in setOf("update_check", "a11y_granted")

    data class Summary(val stories: Int, val covers: Int)

    fun fileName() = "soseol-respaldo-${java.time.LocalDate.now()}.zip"

    fun export(ctx: Context, uri: Uri): Summary {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val data = JSONObject()
        for ((k, v) in prefs) {
            if (skip(k) || v == null) continue
            data.put(k, when (v) {
                is String -> JSONObject().put("t", "s").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            })
        }
        val covers = coversDir(ctx).listFiles()?.filter { it.isFile } ?: emptyList()
        val meta = JSONObject().put("format", FORMAT).put("app", Updater.installedName(ctx))
            .put("date", LocalDateTime.now().toString()).put("filesDir", ctx.filesDir.absolutePath)
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out -> ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("soseol.json")); zip.write(meta.toString(2).toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("datos.json")); zip.write(data.toString().toByteArray()); zip.closeEntry()
            covers.forEach { f -> zip.putNextEntry(ZipEntry("covers/${f.name}")); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
        } }
        return Summary(Store(ctx).entries().size, covers.size)
    }

    /** Reemplaza todo lo de este teléfono por lo del respaldo. Lanza con un mensaje entendible si el archivo no sirve. */
    fun restore(ctx: Context, uri: Uri): Summary {
        var meta: JSONObject? = null
        var data: JSONObject? = null
        val tmp = File(ctx.cacheDir, "respaldo-portadas").apply { deleteRecursively(); mkdirs() }
        ctx.contentResolver.openInputStream(uri)!!.use { inp -> ZipInputStream(inp).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == "soseol.json" -> meta = JSONObject(zip.readBytes().decodeToString())
                    e.name == "datos.json" -> data = JSONObject(zip.readBytes().decodeToString())
                    e.name.startsWith("covers/") && !e.isDirectory -> {
                        val name = File(e.name).name   // solo el nombre: que nada escriba fuera de la carpeta
                        File(tmp, name).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        } }
        val m = meta ?: error("Ese archivo no es un respaldo de soseol.")
        val d = data ?: error("El respaldo está incompleto.")
        if (m.optInt("format") > FORMAT) error("Ese respaldo es de una versión más nueva de soseol. Actualiza la app primero.")

        // Las portadas se guardan con su ruta completa; si este teléfono la tiene distinta, se corrige.
        val oldDir = m.optString("filesDir"); val newDir = ctx.filesDir.absolutePath
        fun fix(s: String) = if (oldDir.isNotEmpty() && oldDir != newDir) s.replace(oldDir, newDir) else s

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ed = prefs.edit()
        prefs.all.keys.filterNot(::skip).forEach { ed.remove(it) }
        for (k in d.keys()) {
            if (skip(k)) continue
            val o = d.getJSONObject(k)
            when (o.getString("t")) {
                "s" -> ed.putString(k, fix(o.getString("v")))
                "i" -> ed.putInt(k, o.getInt("v"))
                "l" -> ed.putLong(k, o.getLong("v"))
                "b" -> ed.putBoolean(k, o.getBoolean("v"))
                "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                "set" -> o.getJSONArray("v").let { a -> ed.putStringSet(k, (0 until a.length()).map { fix(a.getString(it)) }.toSet()) }
            }
        }
        val dir = coversDir(ctx).apply { deleteRecursively(); mkdirs() }
        val covers = tmp.listFiles().orEmpty()
        covers.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
        tmp.deleteRecursively()
        ed.commit()
        return Summary(Store(ctx).entries().size, covers.size)
    }

    private fun coversDir(ctx: Context) = File(ctx.filesDir, "covers")
}
