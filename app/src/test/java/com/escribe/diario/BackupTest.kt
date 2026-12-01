package com.escribe.diario

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Guardar un respaldo, borrar todo y restaurarlo deja lo mismo (menos las API keys, que no viajan). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun ida_y_vuelta() {
        val prefs = ctx.getSharedPreferences("escribe", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = Store(ctx)
        val cover = File(ctx.filesDir, "covers/123.jpg").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        store.minWords = 50
        store.addEntry("Yūgen", "japonés · 幽玄", "tema", "x ".repeat(80), cover.absolutePath, false, LocalDate.now(), 1)
        store.blockedApps = setOf("com.instagram.android")
        store.interests = "misterio"
        store.setApiKey("claude", "sk-secreta")
        store.draft = "un borrador"

        val zip = File(ctx.cacheDir, "r.zip")
        val saved = Backup.export(ctx, Uri.fromFile(zip))
        assertEquals(1, saved.stories); assertEquals(1, saved.covers)

        // Se borra todo y se cambia la key: la key de este teléfono no se pisa.
        prefs.edit().clear().commit(); File(ctx.filesDir, "covers").deleteRecursively()
        store.setApiKey("claude", "sk-de-este-telefono")

        val back = Backup.restore(ctx, Uri.fromFile(zip))
        assertEquals(1, back.stories); assertEquals(1, back.covers)
        val e = store.entries().single()
        assertEquals("Yūgen", e.title); assertEquals("japonés · 幽玄", e.language)
        assertTrue(File(e.cover!!).readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals(50, store.minWords)
        assertEquals(setOf("com.instagram.android"), store.blockedApps)
        assertEquals("misterio", store.interests)
        assertEquals("un borrador", store.draft)
        assertEquals("sk-de-este-telefono", store.apiKey("claude"))
    }
}
