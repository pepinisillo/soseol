package com.escribe.diario

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

class NoModelException : Exception("Descarga primero a la musa.")

object Prompts {
    val kinds = PromptText.kinds
    /** Un tipo al azar entre los que están encendidos en «Tu musa». */
    fun randomKind(store: Store) = store.enabledKinds().random()

    /** Si este tipo debe pedirse a la musa: su origen es «Musa» y hay una IA lista; si no, sale de la lista. */
    fun usesMusa(ctx: Context, store: Store, kind: String) = store.origin(kind) == "musa" && available(ctx, store)
    fun label(kind: String) = PromptText.label(kind)

    /** ¿Hay alguna IA lista para pedirle un reto? */
    fun available(ctx: Context, store: Store) = store.onlineOn() || LocalModel.isReady(ctx, store.model())

    /** ¿Ya está en una historia? El título completo o, en los retos de tres palabras, alguna de ellas. */
    private fun repeats(p: Prompt, avoid: Set<String>) =
        p.title.lowercase() in avoid || p.title.split(" · ").any { it.trim().lowercase() in avoid }

    /**
     * Pide el reto a la IA en línea (si está activada y configurada) o al modelo del teléfono. Nunca devuelve algo
     * que ya esté en una historia: si la IA lo repite, se le pide otro (por eso puede tardar el doble).
     */
    suspend fun generate(ctx: Context, store: Store, kind: String, onProgress: (Float, String) -> Unit): Prompt {
        val avoid = store.storyTitles()
        val recent = store.entries().map { it.title }   // los más recientes primero
        if (store.onlineOn()) {
            repeat(2) { attempt ->
                if (attempt > 0) onProgress(0.03f, "Esa ya la usaste; pidiendo otra…")
                val p = fromOnline(store, kind, recent, onProgress)
                if (!repeats(p, avoid)) return p.also { store.markUsed(it.title) }
            }
            error("${whoName(store.provider())} repitió algo que ya usaste. Intenta de nuevo o usa la lista.")
        }
        val m = store.model()
        if (!LocalModel.isReady(ctx, m)) throw NoModelException()
        // Aquí solo se llega con origen «Musa»: el modelo crea el reto; las palabras las da de memoria (la persona aceptó el aviso).
        repeat(3) {
            val text = LocalModel.generate(ctx, m, PromptText.askLocal(kind, store.musaInstructions, store.interests, recent),
                when (kind) { "random" -> 40; "palabra", "japonesa" -> 120; "raras" -> 200; else -> 90 }, onProgress)
            PromptText.parseLocal(text, kind)?.takeIf { !repeats(it, avoid) }
                ?.let { store.markUsed(it.title); onProgress(1f, "¡Listo!"); return it }
        }
        error("La musa no logró formular el reto. Intenta de nuevo o usa la lista.")
    }

    /** Un reto al instante de la lista hecha a mano, sin IA. */
    fun fromList(ctx: Context, store: Store, kind: String = randomKind(store)): Prompt =
        Words.pick(ctx, kind, store.usedTitles, store.storyTitles()).also { store.markUsed(it.title) }

    private suspend fun fromOnline(store: Store, kind: String, avoid: List<String>, onProgress: (Float, String) -> Unit): Prompt = coroutineScope {
        val who = whoName(store.provider())
        // La API no informa avance: el anillo avanza por tiempo y se completa al llegar la respuesta.
        val ticker = launch { var p = 0.03f; while (true) { onProgress(p, "Consultando a $who…"); p += (0.92f - p) * 0.04f; delay(200) } }
        try {
            val ask = PromptText.ask(kind, store.musaInstructions, store.interests, LocalDate.now().toString(), avoid)
            val text = try { withContext(Dispatchers.IO) { send(store, ask, 600) } }
                catch (e: Exception) { error("$who no respondió (${e.message}). Revisa tu API key, el modelo o tu conexión.") }
            (PromptText.parse(text, kind) ?: error("$who respondió algo que no se pudo leer. Intenta de nuevo."))
                .also { onProgress(1f, "¡Listo!") }
        } finally { ticker.cancelAndJoin() }
    }

    private fun whoName(p: Provider) = if (p.custom) "tu modelo" else p.name

    /** Petición mínima para «Probar conexión»: null si funcionó, o el motivo si no. */
    suspend fun testOnline(store: Store): String? = withContext(Dispatchers.IO) {
        runCatching { send(store, "Responde solo con la palabra: ok", 20) }.exceptionOrNull()?.let { it.message ?: "Error desconocido" }
    }

    /** Manda un mensaje al proveedor elegido y devuelve el texto de la respuesta. Lanza excepción con el motivo si falla. */
    private fun send(store: Store, ask: String, maxTokens: Int): String {
        val p = store.provider()
        val key = store.apiKey(p.id)
        val model = store.onlineModel(p.id)
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", ask))
        val url = when {
            p.anthropic -> "${p.baseUrl}/messages"
            p.custom -> Providers.chatUrl(store.customUrl)
            else -> Providers.chatUrl(p.baseUrl)
        }
        // En el formato OpenAI no se manda límite: unos modelos piden max_tokens y otros max_completion_tokens,
        // y los que «piensan» gastan parte en razonar. La respuesta igual es corta.
        val body = JSONObject().put("model", model).put("messages", msgs)
        if (p.anthropic) body.put("max_tokens", maxTokens)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 90000; c.doOutput = true
        c.setRequestProperty("content-type", "application/json")
        if (p.anthropic) {
            c.setRequestProperty("x-api-key", key)
            c.setRequestProperty("anthropic-version", "2023-06-01")
        } else if (key.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $key")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        if (code !in 200..299) {
            val detail = runCatching { c.errorStream?.bufferedReader()?.readText().orEmpty() }.getOrDefault("")
            val msg = runCatching { JSONObject(detail).getJSONObject("error").getString("message") }.getOrNull()
            error(when (code) { 401, 403 -> "API key no válida"; 404 -> "modelo o URL no encontrados"; 429 -> "sin saldo o límite alcanzado"
                else -> "HTTP $code" } + (msg?.let { ": ${it.take(120)}" } ?: ""))
        }
        val json = JSONObject(c.inputStream.bufferedReader().readText())
        val text = if (p.anthropic) json.getJSONArray("content").getJSONObject(0).getString("text")
            else json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "")
        if (text.isBlank()) error("respuesta vacía")
        return text
    }
}
