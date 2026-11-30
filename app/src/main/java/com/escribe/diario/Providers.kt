package com.escribe.diario

/**
 * Proveedores de IA en línea. Claude usa su propia API; los demás hablan el formato de OpenAI
 * (`/chat/completions`), así que basta con la URL base y el modelo. «Personalizado» sirve para
 * Ollama, LM Studio o cualquier servicio compatible: la URL la pone la persona y la key es opcional.
 */
data class Provider(
    val id: String,
    val name: String,
    val baseUrl: String,      // vacío en «Personalizado»
    val model: String,        // modelo por defecto; se puede cambiar en Ajustes
    val keyUrl: String,       // dónde conseguir la API key; vacío en «Personalizado»
    val anthropic: Boolean = false,
) {
    val custom get() = id == "custom"
}

object Providers {
    val all = listOf(
        Provider("claude", "Claude", "https://api.anthropic.com/v1", "claude-opus-5-5",
            "https://console.anthropic.com/settings/keys", anthropic = true),
        Provider("openai", "ChatGPT", "https://api.openai.com/v1", "gpt-5-mini", "https://platform.openai.com/api-keys"),
        Provider("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-flash-latest",
            "https://aistudio.google.com/apikey"),
        Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", "https://platform.deepseek.com/api_keys"),
        Provider("groq", "Groq", "https://api.groq.com/openai/v1", "openai/gpt-oss-120b", "https://console.groq.com/keys"),
        Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto", "https://openrouter.ai/keys"),
        Provider("custom", "Personalizado", "", "llama3.1", ""),
    )

    fun get(id: String) = all.firstOrNull { it.id == id } ?: all.first()

    /** URL completa de chat: acepta la base (…/v1) o la dirección ya terminada en /chat/completions. */
    fun chatUrl(base: String): String {
        val b = base.trim().trimEnd('/')
        return if (b.endsWith("/chat/completions")) b else "$b/chat/completions"
    }
}
