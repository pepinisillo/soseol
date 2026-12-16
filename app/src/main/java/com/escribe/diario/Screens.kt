package com.escribe.diario

import android.content.Intent
import android.widget.Toast
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale("es", "MX")
fun prettyDate(iso: String): String = runCatching {
    LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("d MMM yyyy", ES))
}.getOrDefault(iso)

/** Título de la tarjeta de la semana: [ago] es cuántas semanas atrás (0 = esta). */
private fun weekTitle(ago: Int, from: LocalDate, to: LocalDate): String = when (ago) {
    0 -> "Esta semana"
    1 -> "Semana pasada"
    else -> {
        val f = DateTimeFormatter.ofPattern("d MMM", ES)
        "${from.format(f)} – ${to.format(f)}" + if (to.year != LocalDate.now().year) " ${to.year}" else ""
    }
}

/** Forma de arco (como las fotos de la referencia de viajes). */
private val Arch = RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomEndPercent = 12, bottomStartPercent = 12)

private val placeholderColors get() = listOf(C.LilaSoft, C.Night, C.Peach, C.Sky)

/** Portada de una historia, o un relleno de color con la inicial si no tiene. */
@Composable
fun Cover(entryTitle: String, path: String?, modifier: Modifier, seed: Long, letterSize: Int = 64) {
    val img = remember(path) { Covers.load(path) }
    if (img != null) {
        Image(img, null, modifier, contentScale = ContentScale.Crop)
    } else {
        val bg = placeholderColors[(seed % placeholderColors.size).toInt().let { if (it < 0) -it else it }]
        Box(modifier.background(bg), contentAlignment = Alignment.Center) {
            H(entryTitle.take(1).uppercase(), letterSize, if (bg == C.Night) C.Lila else if (bg == C.LilaSoft) C.Ink.copy(alpha = 0.75f) else C.OnLila.copy(alpha = 0.75f), italic = true)
        }
    }
}

/** Alto de los botones de Android, para que las listas terminen por encima de ellos y de la barra. */
@Composable
fun navBottom() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

// ---------------------------------------------------------------- INICIO

@Composable
fun HomeScreen(store: Store, prompt: Prompt?, busy: Boolean, blocked: Boolean, tick: Int,
               onWrite: () -> Unit, onCustom: (Pair<String, String>) -> Unit, onReroll: () -> Unit, onDownload: () -> Unit,
               onList: () -> Unit = {}, onContinue: (Long) -> Unit = {}) {
    val ctx = LocalContext.current
    val aiReady = remember(tick, busy) { Prompts.available(ctx, store) }
    val m = remember(tick) { store.model() }
    val partial = remember(tick, busy) { LocalModel.partialBytes(ctx, m) }
    val done = remember(tick) { store.doneToday() }
    val streak = remember(tick) { store.streak() }
    val days = remember(tick) { store.daysWritten() }
    val total = remember(tick) { store.totalWords() }
    var askCustom by remember { mutableStateOf(false) }
    val today = LocalDate.now()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(today.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)).replaceFirstChar { it.uppercase() },
                    color = C.Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                H("Escribe hoy", 32)
            }
            // Racha arriba a la derecha (abajo ya no se repite: ahí va el tiempo escribiendo).
            Row(Modifier.clip(RoundedCornerShape(50)).background(C.LilaSoft).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_fire), null, tint = C.LilaDeep, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                H("$streak", 22)
            }
        }

        UpdateBanner()
        AutostartBanner(store)
        if (blocked && !done) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.Night).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(C.Lila), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Lock, null, tint = C.OnLila, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text("Tus apps están en pausa hasta que escribas ${store.minWords} palabras.",
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (done) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.LilaSoft).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(C.Lila), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, null, tint = C.OnLila)
                }
                Spacer(Modifier.width(12.dp))
                Text("¡Listo por hoy! Ya escribiste y tus apps están libres.", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Reto del día
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(C.Lila).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) { CompositionLocalProvider(LocalContentColor provides C.OnLila) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tag(if (prompt != null) Prompts.label(prompt.kind) else "RETO DEL DÍA", C.Night, C.Lila)
                Spacer(Modifier.weight(1f))
                // También después de escribir: por si quieres escribir algo más, pero con otra idea.
                if (prompt != null) {
                    // «Lista» saca un reto al instante de la lista hecha a mano; discreto junto al de la IA.
                    Pill("Lista", { if (!busy) onList() }, bg = Color.White.copy(alpha = 0.45f), fg = C.OnLila,
                        height = 34.dp, hPad = 14.dp, textSize = 13)
                    // Rehacer usa el origen de cada tipo (Musa o Lista); sin IA lista, sale de la lista.
                    Spacer(Modifier.width(8.dp)); RoundIcon(Icons.Rounded.Refresh, { if (!busy) onReroll() }, bg = C.Night, fg = Color.White, size = 38.dp)
                }
            }
            Spacer(Modifier.height(4.dp))
            when {
                prompt != null -> {
                    H(prompt.title, when (prompt.kind) { "palabra", "japonesa" -> 42; "raras", "random" -> 28; else -> 32 }, italic = true)
                    if (prompt.language.isNotBlank()) Text(prompt.language, fontFamily = Display, fontStyle = FontStyle.Italic, color = C.OnLila.copy(alpha = 0.65f), fontSize = 15.sp)
                    if (prompt.meaning.isNotBlank()) Text(prompt.meaning, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    if (prompt.theme.isNotBlank() || prompt.twist.isNotBlank()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = 0.55f)).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (prompt.theme.isNotBlank()) Text(prompt.theme, fontSize = 17.sp)
                        if (prompt.twist.isNotBlank()) Text(prompt.twist, fontSize = 14.sp, color = C.OnLila.copy(alpha = 0.7f))
                    }
                }
                busy -> { H("La musa está pensando…", 26, italic = true) }
                aiReady -> {
                    H("Aún no hay reto", 26)
                    Text("Pídele a la musa tu reto de hoy.", fontSize = 15.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill("Pedir reto", onReroll, bg = C.Night, fg = Color.White, height = 46.dp, textSize = 15)
                        Spacer(Modifier.width(10.dp))
                        Pill("De la lista", onList, bg = Color.White.copy(alpha = 0.45f), fg = C.OnLila, height = 46.dp, textSize = 15)
                    }
                }
                else -> {
                    H("Conoce a tu musa", 28)
                    Text("Los retos los inventa ${m.name}, una IA que vive en tu teléfono: gratis y sin internet. " +
                        "Solo hay que descargarla una vez (${LocalModel.gb(m.size)} GB, mejor con Wi-Fi). Puedes cambiar de modelo en Ajustes.",
                        fontSize = 15.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(6.dp))
                    Pill(if (partial > 0) "Continuar descarga (${LocalModel.gb(partial)} / ${LocalModel.gb(m.size)} GB)"
                        else "Descargar musa (${LocalModel.gb(m.size)} GB)", onDownload, bg = C.Night, fg = Color.White, height = 46.dp, textSize = 15)
                    Pill("O saca uno de la lista", onList, bg = Color.White.copy(alpha = 0.45f), fg = C.OnLila, height = 42.dp, textSize = 14)
                }
            }
        } }

        // Si este reto ya tiene una historia guardada sin terminar, se sigue esa en vez de empezar otra.
        val pending = remember(tick, prompt) { prompt?.let { p -> store.entries().firstOrNull { !it.complete && !it.custom && it.title == p.title } } }
        if (pending != null) Pill("Continuar escribiendo", { onContinue(pending.id) }, Modifier.fillMaxWidth(),
            enabled = !busy, icon = Icons.Rounded.Create)
        // «Otro con este reto» solo si ya hay una historia terminada con este mismo reto (no solo por haber escrito hoy).
        val used = remember(tick, prompt) { prompt?.let { p -> store.entries().any { it.complete && !it.custom && it.title == p.title } } ?: false }
        if (pending == null && prompt != null) Pill(if (used) "Escribir otro con este reto" else "Escribir ahora", onWrite, Modifier.fillMaxWidth(),
            enabled = !busy, icon = Icons.Rounded.Create)
        GhostPill("Escribir sobre un tema propio", { askCustom = true }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)

        // Semana (ref. flat "Daily goal"). Se desliza hacia la derecha para ver las pasadas, hasta la de la primera historia.
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(C.Night).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
            val weeks = remember(days, monday) {
                val first = days.minOrNull()?.let { LocalDate.parse(it) } ?: today
                (java.time.temporal.ChronoUnit.DAYS.between(first, monday.plusDays(6)) / 7).toInt().coerceAtLeast(0) + 1
            }
            val pager = rememberPagerState { weeks }
            fun weekOf(page: Int) = monday.minusWeeks(page.toLong()).let { m -> (0..6).map { m.plusDays(it.toLong()) } }
            val week = weekOf(pager.currentPage)
            Row(verticalAlignment = Alignment.CenterVertically) {
                H(weekTitle(pager.currentPage, week.first(), week.last()), 20, Color.White, Modifier.weight(1f))
                Tag("${week.count { it.toString() in days }}/7", C.Lila, C.OnLila)
            }
            HorizontalPager(pager, pageSpacing = 20.dp, reverseLayout = true) { page -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                weekOf(page).forEachIndexed { i, d ->
                    val hit = d.toString() in days
                    val isToday = d == today
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(38.dp).clip(CircleShape)
                            .background(if (hit) C.Lila else if (isToday) C.Lila.copy(alpha = 0.28f) else C.Ink2),
                            contentAlignment = Alignment.Center) {
                            if (hit) Icon(Icons.Rounded.Check, null, tint = C.OnLila, modifier = Modifier.size(20.dp))
                            else Text("${d.dayOfMonth}", color = if (isToday) C.Lila else if (d.isAfter(today)) C.Muted else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(listOf("L", "M", "M", "J", "V", "S", "D")[i], color = if (isToday) C.Lila else C.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // La racha ya está arriba: aquí va el tiempo total escribiendo (lo que mide el cronómetro).
            val secs = remember(tick) { store.entries().sumOf { it.seconds } }
            Column(Modifier.weight(1f).height(112.dp).clip(RoundedCornerShape(26.dp)).background(C.LilaSoft).padding(18.dp),
                verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_clock), null, tint = C.LilaDeep, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(8.dp))
                    H(if (secs < 3600) "${secs / 60}" else "${secs / 3600}h ${secs % 3600 / 60}", 34, maxLines = 1)
                }
                Text(if (secs < 3600) "minutos escribiendo" else "escribiendo", color = C.Ink.copy(alpha = 0.7f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).height(112.dp).clip(RoundedCornerShape(26.dp)).background(C.Card).padding(18.dp),
                verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_pen), null, tint = C.LilaDeep, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(8.dp))
                    H("%,d".format(total), 34)
                }
                Text("palabras escritas", color = C.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (askCustom) {
        // Igual que los retos de la musa: un título corto y, si quieres, una descripción que va debajo.
        var t by remember { mutableStateOf("") }
        var d by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { askCustom = false }, containerColor = C.Bg, shape = RoundedCornerShape(28.dp),
            title = { H("Tu propio tema", 24) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LineField(t, { t = it }, "Título: palabra, tema, frase…")
                    LineField(d, { d = it }, "Descripción corta (opcional)", singleLine = false)
                }
            },
            confirmButton = { Pill("Escribir", { if (t.isNotBlank()) { askCustom = false; onCustom(t.trim() to d.trim()) } }, height = 44.dp) },
            dismissButton = { TextButton(onClick = { askCustom = false }) { Text("Cancelar", color = C.Ink) } })
    }
}

// ---------------------------------------------------------------- ESCRIBIR

/**
 * Pantalla de escribir. Con [editing] abre una historia ya guardada (para continuarla o corregirla)
 * en vez de una nueva; en ese caso no toca el borrador.
 */
@Composable
fun WriteScreen(store: Store, prompt: Prompt, custom: Pair<String, String>?, onComplete: () -> Unit, onBack: () -> Unit, editing: Entry? = null,
                startAt: Int? = null) {
    val ctx = LocalContext.current
    val min = store.minWords; val max = store.maxWords
    // Con [startAt] (doble toque al leer) el cursor empieza ahí y se abre el teclado; si no, al final.
    // TextFieldState (y no TextFieldValue): con este el doble toque selecciona la palabra, como en cualquier app.
    val field = remember { (editing?.body ?: store.draft).let { TextFieldState(it, TextRange(startAt?.coerceIn(0, it.length) ?: it.length)) } }
    val editScope = rememberCoroutineScope()
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { if (startAt != null) runCatching { focusRequester.requestFocus() } }
    val text = field.text.toString()
    // Al picar el recuadro para editar, el cursor va al final de lo escrito (no donde cayó el dedo).
    // Solo el primer toque: ya con el teclado abierto se puede mover el cursor para corregir.
    var jumpToEnd by remember { mutableStateOf(startAt == null) }
    var cover by remember { mutableStateOf(if (editing != null) editing.cover else store.draftCover) }
    var celebrate by remember { mutableStateOf(false) }
    val words = wordCount(text)
    // La historia en la que se va guardando: la que se abrió para editar, o la nueva en cuanto tiene una palabra.
    var entryId by remember { mutableStateOf(editing?.id) }
    // El máximo no corta: se puede seguir escribiendo si llega la inspiración. Al cruzarlo sale un aviso
    // unos segundos arriba a la derecha (no al abrir una historia que ya lo pasaba).
    var limitNotice by remember { mutableStateOf(false) }
    var wasOver by remember { mutableStateOf(words >= max) }
    LaunchedEffect(words >= max) {
        val over = words >= max
        if (over && !wasOver) { limitNotice = true; delay(4000); limitNotice = false }
        wasOver = over
    }
    // Si ya contaba como terminada; se celebra solo la primera vez que llega al mínimo.
    var complete by remember { mutableStateOf(editing?.complete ?: false) }

    // Cronómetro: solo corre con el cursor en el recuadro y la app en pantalla (se pausa al salir o apagar la pantalla).
    var seconds by remember { mutableLongStateOf(editing?.seconds ?: store.draftSeconds) }
    var focused by remember { mutableStateOf(false) }
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
        .isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(focused && resumed) {
        while (focused && resumed) {
            delay(1000); seconds++
            if (entryId == null) store.draftSeconds = seconds
        }
    }

    val isCustom = editing?.custom ?: (custom != null)
    val title = editing?.title ?: custom?.first ?: prompt.title
    val language = editing?.language ?: if (custom == null) prompt.language else ""
    val theme = editing?.theme ?: custom?.second ?: prompt.theme

    // No hay botón de guardar: con la primera palabra se vuelve historia y de ahí se guarda sola un momento
    // después de dejar de teclear y al salir. Al llegar al mínimo cuenta para hoy (desbloquea las apps) y se celebra.
    fun persist(body: String = text, c: String? = cover) {
        val id = entryId
        if (id == null) {
            if (wordCount(body) == 0) { store.draft = body; store.draftCover = c; return }
            val newId = System.currentTimeMillis()
            store.addEntry(title, language, theme, body.trim(), c, isCustom, id = newId, seconds = seconds)
            entryId = newId
        } else if (editing == null && wordCount(body) == 0) {
            // Si se borra todo lo de una historia recién empezada, vuelve a ser borrador.
            store.delete(id); entryId = null; store.draft = body; store.draftCover = c; return
        }
        val e = store.updateEntry(entryId!!, body.trim(), c, seconds) ?: return
        if (e.complete && !complete) { complete = true; celebrate = true; onComplete() }
    }
    LaunchedEffect(text) { if (entryId != null) delay(800); persist() }
    // Al salir se guarda antes de cambiar de pantalla, para que Inicio e Historial ya vean lo último.
    val leave = { persist(); onBack() }
    BackHandler(onBack = leave)
    val latest by rememberUpdatedState(text to cover)
    DisposableEffect(Unit) { onDispose {
        persist(latest.first, latest.second)
        if (entryId != null && !complete) Toast.makeText(ctx, "Guardada sin terminar: no cuenta para hoy hasta llegar a " +
            "${store.minWords} palabras.", Toast.LENGTH_LONG).show()
    } }

    // La portada se guarda en cuanto se elige o se quita.
    fun setCover(c: String?) { Covers.delete(cover); cover = c; persist(c = c) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Covers.import(ctx, uri)?.let { setCover(it) }
    }
    val pickCover = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    // Con portada, arriba queda oscuro: los íconos de la hora y la batería se ponen blancos; al salir vuelven a negros.
    val view = LocalView.current
    DisposableEffect(cover != null) {
        val window = (view.context as? android.app.Activity)?.window
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = cover == null && !C.dark
        onDispose { bars?.isAppearanceLightStatusBars = !C.dark }
    }
    // La portada va de fondo de toda la pantalla, aclarada para que se lea encima (como un fondo de terminal).
    Box(Modifier.fillMaxSize()) {
    if (cover != null) {
        Cover(title, cover, Modifier.fillMaxSize(), 0)
        Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.35f)))
        // Arriba se oscurece poco a poco, como un póster, para que el título blanco se lea sin recuadro.
        Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.8f), 0.55f to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent)))
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundIcon(Icons.Rounded.ArrowBack, leave)
            Spacer(Modifier.weight(1f))
            if (cover == null) Pill("Portada", pickCover, bg = C.Soft, fg = C.Ink, height = 36.dp, hPad = 14.dp, textSize = 13, icon = Icons.Rounded.Add)
            else {
                RoundIcon(Icons.Rounded.Edit, pickCover, bg = Color.White, fg = C.OnLila, size = 36.dp)
                RoundIcon(Icons.Rounded.Close, { setCover(null) },
                    bg = Color.White, fg = C.OnLila, size = 36.dp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column {
            H(title, 30, if (cover != null) Color.White else C.Ink, italic = true)
            if (theme.isNotBlank()) Text(theme, color = if (cover != null) Color.White.copy(alpha = 0.7f) else C.Muted,
                fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(12.dp))

        // Oscuro con letra blanca si está activado en Ajustes; con portada, además, transparente para que se vea la imagen.
        val dark = store.darkWriter
        val ink = if (dark) Color.White else C.Ink
        val muted = if (dark) Color.White.copy(alpha = 0.6f) else C.Muted
        val accent = if (dark) C.Lila else C.LilaDeep
        val line = if (dark) Color.White.copy(alpha = 0.15f) else C.Line
        Column(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(26.dp))
            .background(when { dark && cover != null -> C.Night.copy(alpha = 0.72f); dark -> if (C.dark) C.Card else C.Night
                cover != null -> C.Card.copy(alpha = 0.8f); else -> C.Card })) {
            // Seleccionar (toque largo) para copiar, cortar o pegar: agarraderas y resaltado en lila.
            CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(accent, accent.copy(alpha = 0.35f))) {
            // El recuadro se desplaza solo para que el cursor quede siempre a la vista, también cuando
            // el teclado sube y lo achica (el campo por sí solo no se acomoda al cambiar de tamaño).
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val scroll = rememberScrollState()
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val density = LocalDensity.current
            val viewH = constraints.maxHeight; val boxH = maxHeight
            LaunchedEffect(field.selection, viewH, layout, focused) {
                val l = layout ?: return@LaunchedEffect
                if (!focused) return@LaunchedEffect
                val r = l.getCursorRect(field.selection.end.coerceIn(0, l.layoutInput.text.length))
                val pad = with(density) { 18.dp.toPx() }
                val top = (pad + r.top).toInt(); val bottom = (pad + r.bottom + pad).toInt()
                // Sin animación: el teclado ya sube animado y cambia el tamaño en cada cuadro, así el texto
                // lo acompaña al mismo ritmo en vez de alcanzarlo después.
                when {
                    bottom > scroll.value + viewH -> scroll.scrollTo(bottom - viewH)
                    top < scroll.value -> scroll.scrollTo(top - pad.toInt())
                }
            }
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            BasicTextField(field,
                Modifier.fillMaxWidth().heightIn(min = boxH).padding(horizontal = 20.dp, vertical = 18.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (!it.isFocused) jumpToEnd = true
                        else if (jumpToEnd) {
                            jumpToEnd = false
                            // Después de que el toque puso el cursor; si fue un toque largo (hay selección) se deja.
                            editScope.launch { withFrameNanos { }; if (field.selection.collapsed) field.edit { placeCursorAtEnd() } }
                        }
                    },
                textStyle = TextStyle(fontFamily = Reading, fontSize = 18.sp, lineHeight = 29.sp, color = ink),
                cursorBrush = SolidColor(accent),
                onTextLayout = { layout = it() },
                decorator = TextFieldDecorator { inner ->
                    if (text.isEmpty()) Text("Empieza con una sola frase…", fontFamily = Reading, fontStyle = FontStyle.Italic, fontSize = 18.sp, color = muted)
                    inner()
                })
            }
            }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = line)
            // Barra compacta estilo Twitter: estado · anillo · contador
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        words < min -> "Faltan ${min - words}"
                        words > max -> "+${words - max} extra"
                        words == max -> "Llegaste al límite"
                        else -> "Mínimo"
                    }, color = if (words >= min) accent else muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    if (words in min until max) {
                        Spacer(Modifier.width(4.dp))
                        Icon(painterResource(R.drawable.ic_check), null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                }
                Ring(words, min, max, dark)
                Spacer(Modifier.width(6.dp))
                Text("$words/$max", color = muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    // Aviso del límite: arriba a la derecha, debajo de los botones, y se va solo.
    AnimatedVisibility(limitNotice, Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(top = 60.dp, end = 20.dp),
        enter = fadeIn() + slideInHorizontally { it / 2 }, exit = fadeOut() + slideOutHorizontally { it / 2 }) {
        Column(Modifier.widthIn(max = 240.dp).clip(RoundedCornerShape(18.dp)).background(C.Night)
            .padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Llegaste al límite", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Si llegó la inspiración, sigue escribiendo.", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
        }
    }
    }

    // Al cerrar la celebración se sigue escribiendo, incluso pasando el máximo.
    if (celebrate) Celebrate(words, store.streak()) { celebrate = false }
}

/** Anillo pequeño como el de Twitter: crece y muestra lo que queda al acercarse al límite. */
@Composable
fun Ring(words: Int, min: Int, max: Int, dark: Boolean = false) {
    val left = max - words
    val near = left in 1..20
    val progress = (words.toFloat() / max).coerceIn(0f, 1f)
    // Pasar el máximo no es un error (llegó la inspiración): el anillo queda lleno en lila y cuenta las de más.
    val accent = if (dark) C.Lila else C.LilaDeep
    val color = when { left <= 0 -> accent; near -> Color(0xFFE5A03A); words >= min -> accent; else -> if (dark) Color.White else C.Ink }
    Box(Modifier.size(if (near || left < 0) 30.dp else 22.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            drawArc(if (dark) Color.White.copy(alpha = 0.2f) else C.Line, 0f, 360f, false, style = stroke)
            if (progress > 0f) drawArc(color, -90f, 360f * progress, false, style = stroke)
            // puntito del mínimo
            if (words < min) {
                val a = Math.toRadians((-90.0 + 360.0 * min / max))
                val r = size.minDimension / 2
                drawCircle(if (dark) C.Lila else C.LilaDeep, 2.dp.toPx(), center.copy(x = center.x + r * Math.cos(a).toFloat(), y = center.y + r * Math.sin(a).toFloat()))
            }
        }
        if (near) Text("$left", color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        else if (left < 0) Text("+${-left}", color = color, fontSize = if (left > -100) 10.sp else 8.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Celebrate(words: Int, streak: Int, onDone: () -> Unit) {
    val msg = remember { listOf("Hoy escribiste $words palabras.", "No fue tan difícil como parecía, ¿verdad?", "Otro día cumplido. Qué orgullo.").random() }
    Dialog(onDismissRequest = onDone) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(C.Night).padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(R.drawable.ic_trophy), null, tint = C.Lila, modifier = Modifier.size(72.dp))
            H("¡Sigue así!", 30, Color.White)
            Text(msg, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, fontSize = 15.sp)
            Row(Modifier.clip(RoundedCornerShape(50)).background(C.Lila).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_fire), null, tint = C.OnLila, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("$streak ${if (streak == 1) "DÍA" else "DÍAS"} DE RACHA", color = C.OnLila, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 0.8.sp)
            }
            Spacer(Modifier.height(4.dp))
            Pill("Genial", onDone, Modifier.fillMaxWidth(), bg = Color.White, fg = C.OnLila, height = 50.dp)
        }
    }
}

// ---------------------------------------------------------------- HISTORIAL

@Composable
fun HistoryScreen(store: Store, tick: Int, onOpen: (Long) -> Unit) {
    val all = remember(tick) { store.entries() }
    var filter by remember { mutableIntStateOf(0) }
    val list = when (filter) { 1 -> all.filter { it.cover != null }; 2 -> all.filter { it.custom }; else -> all }

    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 80.dp + navBottom()),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(span = { GridItemSpan(2) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                H("Tus historias", 32)
                Text("${all.size} historias · ${"%,d".format(all.sumOf { it.words })} palabras", color = C.Muted, fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Todas", "Con portada", "Temas propios").forEachIndexed { i, s -> Chip(s, filter == i, { filter = i }) }
                }
            }
        }
        if (list.isEmpty()) item(span = { GridItemSpan(2) }) {
            Text("Aún no hay historias aquí. ¡La primera es la más importante!", color = C.Muted, modifier = Modifier.padding(top = 30.dp))
        }
        items(list, key = { it.id }) { e ->
            Column(Modifier.clickable { onOpen(e.id) }) {
                Cover(e.title, e.cover, Modifier.fillMaxWidth().aspectRatio(0.82f).clip(Arch), e.id)
                Spacer(Modifier.height(8.dp))
                H(e.title, 19, maxLines = 2, italic = true)
                Text("${prettyDate(e.date)} · ${e.words} pal.", color = C.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------------------------------------------------------- LEER (ref. Kidory)

@Composable
fun ReadScreen(store: Store, id: Long, onBack: () -> Unit, onChanged: () -> Unit, onEdit: (Long, Int?) -> Unit = { _, _ -> }, tick: Int = 0) {
    val ctx = LocalContext.current
    var e by remember(id, tick) { mutableStateOf(store.entry(id)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val cur = e
        if (uri != null && cur != null) Covers.import(ctx, uri)?.let {
            Covers.delete(cur.cover); store.setCover(cur.id, it); e = store.entry(id); onChanged()
        }
    }
    val entry = e ?: run { onBack(); return }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(if (entry.cover != null) 340.dp else 220.dp)
            .clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))) {
            Cover(entry.title, entry.cover, Modifier.fillMaxSize(), entry.id, letterSize = 120)
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp)) {
                RoundIcon(Icons.Rounded.ArrowBack, onBack, bg = Color.White, fg = C.OnLila)
                Spacer(Modifier.weight(1f))
                RoundIcon(if (entry.cover == null) Icons.Rounded.Add else Icons.Rounded.Edit,
                    { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, bg = Color.White, fg = C.OnLila)
            }
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            H(entry.title, 34, italic = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Si la palabra viene con su escritura original («japonés · 幽玄») se muestra solo esa: el nombre del
                // idioma más la palabra no caben en la línea.
                Text(if (entry.custom) "tema propio" else entry.language.substringAfter(" · ").ifBlank { "reto del día" }, fontFamily = Display, fontStyle = FontStyle.Italic, color = C.LilaDeep, fontSize = 16.sp)
                Text("  ·  ${entry.words} palabras${if (entry.seconds > 0) "  ·  ${duration(entry.seconds)}" else ""}  ·  ${prettyDate(entry.date)}", color = C.Muted, fontSize = 13.sp)
            }
            if (entry.theme.isNotBlank()) Text(entry.theme, color = C.Muted, fontStyle = FontStyle.Italic, fontSize = 15.sp)
            Pill(if (entry.complete) "Editar" else "Continuar escribiendo", { onEdit(entry.id, null) }, bg = C.Soft, fg = C.Ink,
                height = 40.dp, hPad = 18.dp, textSize = 14, icon = Icons.Rounded.Create)
            HorizontalDivider(color = C.Line)
            val body = entry.body
            // Doble toque en el texto: se abre para editar con el cursor justo ahí.
            var bodyLayout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            Text(buildAnnotatedString {
                if (body.isNotEmpty()) {
                    withStyle(SpanStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 48.sp, color = C.LilaDeep)) { append(body.take(1)) }
                    append(body.drop(1))
                }
            }, Modifier.pointerInput(entry.id) {
                detectTapGestures(onDoubleTap = { pos -> bodyLayout?.let { onEdit(entry.id, it.getOffsetForPosition(pos)) } })
            }, fontFamily = Reading, fontSize = 18.sp, lineHeight = 30.sp, color = C.Ink, onTextLayout = { bodyLayout = it })
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = C.Line)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (entry.cover != null) TextButton(onClick = {
                    Covers.delete(entry.cover); store.setCover(entry.id, null); e = store.entry(id); onChanged()
                }) { Text("Quitar portada", color = C.Ink, fontWeight = FontWeight.Medium) }
                TextButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.Delete, null, tint = Color(0xFFB4483C), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Eliminar historia", color = Color(0xFFB4483C), fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }

    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, containerColor = C.Bg,
        title = { H("¿Eliminar esta historia?", 22) },
        text = { Text("No se puede deshacer.") },
        confirmButton = { Pill("Eliminar", { Covers.delete(entry.cover); store.delete(entry.id); confirmDelete = false; onChanged(); onBack() }, height = 44.dp) },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar", color = C.Ink) } })
}

// ---------------------------------------------------------------- AJUSTES

@Composable
fun Section(title: String, onInfo: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(C.Card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            H(title, 19, modifier = Modifier.weight(1f))
            if (onInfo != null) InfoButton(onInfo)
        }
        content()
    }
}

/** «?» en un círculo: abre la explicación de una sección. */
@Composable
fun InfoButton(onClick: () -> Unit) =
    Box(Modifier.size(26.dp).clip(CircleShape).background(C.Soft).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text("?", color = C.Muted, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }

/** Campo con contorno suave y esquinas redondeadas (estilo de Ajustes). */
@Composable
fun LineField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
              number: Boolean = false, singleLine: Boolean = true) =
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Ink, unfocusedBorderColor = C.Line,
            focusedLabelColor = C.LilaDeep, unfocusedLabelColor = C.Muted, cursorColor = C.Ink))

/** Botón de píldora con contorno (solo en Ajustes). */
@Composable
fun OutlinePill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(50)).background(C.Card)
        .border(1.5.dp, C.Line, RoundedCornerShape(50)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }

/** Todo se guarda en cuanto cambia: no hay botón de guardar. */
@Composable
fun SettingsScreen(store: Store, tick: Int = 0, onDownload: (ModelSpec) -> Unit = {}, onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    var min by remember { mutableStateOf(store.minWords.toString()) }
    var max by remember { mutableStateOf(store.maxWords.toString()) }
    var hour by remember { mutableStateOf(store.cutoffHour.toString()) }
    var blocker by remember { mutableStateOf(store.blockerOn) }
    var musa by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(store.blockedApps) }
    var pickApps by remember { mutableStateOf(false) }
    var blockerInfo by remember { mutableStateOf(false) }
    var notifInfo by remember { mutableStateOf(false) }
    var useOnline by remember { mutableStateOf(store.useOnline) }
    var darkWriter by remember { mutableStateOf(store.darkWriter) }
    var chosen by remember { mutableStateOf(store.modelId) }
    var refresh by remember { mutableIntStateOf(0) }

    if (pickApps) { AppPicker(blocked, { blocked = it; store.blockedApps = it }) { pickApps = false }; return }
    if (musa) { MusaScreen(store) { musa = false }; return }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        H("Ajustes", 32)
        Section("Tu meta diaria") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Campo vacío o a medio escribir: se queda lo último que sí era un número.
                LineField(min, { min = it; it.toIntOrNull()?.let { n ->
                    store.minWords = n.coerceAtLeast(1)
                    store.maxWords = (max.toIntOrNull() ?: store.maxWords).coerceAtLeast(store.minWords); onChanged()
                } }, "Mínimo", Modifier.weight(1f), number = true)
                LineField(max, { max = it; it.toIntOrNull()?.let { n ->
                    store.maxWords = n.coerceAtLeast(store.minWords); onChanged()
                } }, "Máximo", Modifier.weight(1f), number = true)
            }
            Text("palabras por historia", color = C.Muted, fontSize = 13.sp)
        }
        Section("Bloqueo de apps", onInfo = { blockerInfo = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bloquear si no he escrito", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Switch(blocker, { blocker = it; store.blockerOn = it }, colors = switchColors())
            }
            LineField(hour, { hour = it; it.toIntOrNull()?.let { h -> store.cutoffHour = h.coerceIn(0, 23) } },
                "Desde la hora (0-23)", number = true)
            OutlinePill("Elegir apps (${blocked.size})", { pickApps = true })
            // Si está conectado de verdad (no solo activado): Xiaomi y otros lo desconectan al limpiar recientes.
            val running = remember(refresh) { blockerRunning(ctx) }
            LaunchedEffect(Unit) { while (true) { delay(2000); refresh++ } }
            Text(if (running) "● Funcionando" else "● Desconectado: no está bloqueando",
                color = if (running) C.LilaDeep else Color(0xFFB02A2A), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            OutlinePill(if (running) "Permiso de accesibilidad" else "Volver a activarlo", {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            val free = remember(refresh) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
            if (!free) OutlinePill("Quitar límite de batería", {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) else Text("✓ Sin límite de batería", color = C.LilaDeep, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (blockerInfo) BlockerInfoDialog { blockerInfo = false }
        Section("Notificaciones", onInfo = { notifInfo = true }) {
            // Si se pica la de una app bloqueada, esa app se abre (y da «visto»). Con este permiso soseol pone
            // una copia que abre soseol mientras dure el bloqueo.
            val notifs = remember(refresh) { NotifService.enabled(ctx) }
            val listenerSettings = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                Unit
            }
            // Para encender: primero el permiso de mostrar notificaciones (para la copia), luego el acceso.
            // Para apagar solo se puede desde Ajustes de Android.
            val askPost = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { listenerSettings() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Que abran soseol", fontWeight = FontWeight.SemiBold)
                    Text("Solo las de tus apps bloqueadas", color = C.Muted, fontSize = 12.sp)
                }
                Switch(notifs, { on ->
                    if (on && android.os.Build.VERSION.SDK_INT >= 33) askPost.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    else listenerSettings()
                }, colors = switchColors())
            }
        }
        if (notifInfo) NotifInfoDialog { notifInfo = false }
        Section("Musa con IA") {
            Text("Modelo en tu teléfono", fontWeight = FontWeight.SemiBold)
            LocalModel.models.forEach { m ->
                val ready = remember(tick, refresh) { LocalModel.isReady(ctx, m) }
                val partial = remember(tick, refresh) { LocalModel.partialBytes(ctx, m) }
                ModelCard(m, selected = chosen == m.id, ready = ready, partial = partial,
                    onSelect = { chosen = m.id; store.modelId = m.id },
                    onDownload = { onDownload(m) },
                    onDelete = { LocalModel.delete(ctx, m); refresh++ })
            }
            Text("Puedes descargar las dos y cambiar cuando quieras.", color = C.Muted, fontSize = 12.sp)
            HorizontalDivider(color = C.Line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Usar IA en línea", fontWeight = FontWeight.SemiBold)
                    Text("Más preciso, necesita internet y API key", color = C.Muted, fontSize = 12.sp)
                }
                Switch(useOnline, { useOnline = it; store.useOnline = it }, colors = switchColors())
            }
            if (useOnline) OnlineSettings(store)
            HorizontalDivider(color = C.Line)
            // Gustos, tipos de reto e instrucciones viven en su propia pantalla para no llenar Ajustes.
            SettingRow("Tu musa", "gustos, retos e instrucciones") { musa = true }
        }
        Section("Apariencia") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tema", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Segmented(listOf("claro" to "Claro", "oscuro" to "Oscuro", "sistema" to "Sistema"), C.mode) {
                    C.mode = it; store.theme = it
                }
            }
        }
        Section("Al escribir") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recuadro oscuro al escribir", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Switch(darkWriter, { darkWriter = it; store.darkWriter = it }, colors = switchColors())
            }
        }
        BackupSection()
        UpdateSection()
    }
}

/** Guardar todo en un .zip donde la persona quiera, y restaurarlo (en este teléfono o en otro). */
@Composable
private fun BackupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<android.net.Uri?>(null) }
    fun summary(s: Backup.Summary) = "${s.stories} ${if (s.stories == 1) "historia" else "historias"} y " +
        "${s.covers} ${if (s.covers == 1) "portada" else "portadas"}"
    fun run(work: () -> String) {
        working = true; msg = null
        scope.launch {
            msg = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { work() } }
                .getOrElse { it.message?.takeIf { m -> m.endsWith(".") } ?: "No se pudo. Inténtalo otra vez." }
            working = false
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) run { "Respaldo guardado: " + summary(Backup.export(ctx, uri)) + "." }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> confirm = uri }
    Section("Respaldo") {
        Text("Tus historias, portadas y ajustes en un archivo.", color = C.Muted, fontSize = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinePill("Restaurar", { if (!working) open.launch(arrayOf("application/zip", "application/octet-stream")) }, Modifier.weight(1f))
            OutlinePill("Guardar", { if (!working) save.launch(Backup.fileName()) }, Modifier.weight(1f))
        }
        if (working) Text("Un momento…", color = C.Muted, fontSize = 13.sp)
        msg?.let { Text(it, color = C.LilaDeep, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
    confirm?.let { uri ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = C.Bg, shape = RoundedCornerShape(28.dp),
            title = { H("¿Restaurar este respaldo?", 22) },
            text = { Text("Lo que hay ahora en soseol se reemplaza por lo del respaldo: historias, portadas y ajustes. " +
                "Si quieres conservar lo de ahora, guarda primero un respaldo.", fontSize = 14.sp) },
            confirmButton = { Pill("Restaurar", {
                confirm = null
                run {
                    val s = Backup.restore(ctx, uri)
                    // Se vuelve a abrir la app para que todas las pantallas lean lo restaurado.
                    ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                        ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    }
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Runtime.getRuntime().exit(0) }, 300)
                    "Restaurado: " + summary(s) + "."
                }
            }, height = 44.dp) },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar", color = C.Ink) } })
    }
}

/**
 * En Inicio, solo en Xiaomi y si le quitó a soseol el «Inicio automático» (lo hace al actualizarse): sin él
 * el bloqueo y las notificaciones dejan de funcionar aunque se vean activados. Se revisa cada vez que vuelves.
 */
@Composable
fun AutostartBanner(store: Store) {
    val ctx = LocalContext.current
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
        .isAtLeast(Lifecycle.State.RESUMED)
    val off = remember(resumed) { store.blockerOn && Xiaomi.autostartAllowed(ctx) == false }
    if (!off) return
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.LilaSoft).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Activa el inicio automático", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Xiaomi se lo quitó a soseol al actualizarse. Busca soseol y actívalo.", color = C.Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(10.dp))
        Pill("Activar", { Xiaomi.openAutostart(ctx) }, Modifier, height = 40.dp, hPad = 16.dp, textSize = 14)
    }
}

/** En Inicio, solo si hay una versión nueva: un aviso con el botón para actualizar. */
@Composable
fun UpdateBanner() {
    val rel = Updater.available ?: return
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.LilaSoft).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Hay una versión nueva de soseol", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(updateLine(rel), color = C.Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(10.dp))
        UpdateButton(rel, Modifier, compact = true)
    }
}

/**
 * Pantallita de la actualización, igual que la de la musa: anillo con el avance de la descarga; al terminar,
 * «Reiniciar» (se cierra, se instala y se vuelve a abrir) o «Después» (queda el botón en Inicio y Ajustes).
 */
@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val rel = Updater.ready?.first ?: Updater.available
    val ready = Updater.ready != null
    val restarting = Updater.status == "Reiniciando…"
    val failed = !Updater.busy && !ready && Updater.status != null
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        val shown by animateFloatAsState(if (ready || restarting) 1f else Updater.progress, tween(450), label = "actualizacion")
        Column(Modifier.padding(horizontal = 12.dp).widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(C.Night).padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxSize(), color = C.Lila,
                    trackColor = C.Ink2, strokeWidth = 9.dp, strokeCap = StrokeCap.Round)
                if (ready || restarting) Icon(painterResource(R.drawable.ic_check), null, tint = C.Lila, modifier = Modifier.size(52.dp))
                else Text("${(shown * 100).toInt()}%", color = Color.White, fontFamily = Display, fontWeight = FontWeight.Medium, fontSize = 30.sp)
            }
            Spacer(Modifier.height(2.dp))
            H(when { restarting -> "Reiniciando…"; ready -> "Lista la versión ${rel?.name?.removePrefix("soseol ") ?: "nueva"}"
                failed -> "No se pudo"; else -> "Actualizando soseol" }, 26, Color.White)
            if (failed) Text(Updater.status!!, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, fontSize = 15.sp)
            val (done, total) = Updater.bytes
            if (Updater.busy && !restarting && total > 0)
                Text("${"%.1f".format(done / 1e6)} / ${"%.1f".format(total / 1e6)} MB", color = C.Lila, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            when {
                restarting -> Unit
                ready -> {
                    Pill("Reiniciar", { Updater.restart(ctx) }, Modifier.fillMaxWidth(), bg = C.Lila, fg = C.OnLila, height = 48.dp)
                    TextButton(onClick = { Updater.dialog = false }) { Text("Después", color = Color.White) }
                }
                failed -> {
                    if (rel != null) Pill("Reintentar", { Updater.start(ctx, rel) }, Modifier.fillMaxWidth(), bg = C.Lila, fg = C.OnLila, height = 48.dp)
                    TextButton(onClick = { Updater.dialog = false; Updater.status = null }) { Text("Cerrar", color = Color.White) }
                }
                else -> TextButton(onClick = { Updater.cancel() }) { Text("Cancelar", color = Color.White) }
            }
        }
    }
}

/** Qué está pasando con la actualización. */
private fun updateLine(rel: Updater.Release): String =
    Updater.status ?: if (Updater.ready != null) "Lista para instalar" else rel.name

/** «Actualizar» (descarga) y, ya descargada, «Reiniciar» (instala y vuelve a abrir). */
@Composable
private fun UpdateButton(rel: Updater.Release, modifier: Modifier, compact: Boolean) {
    if (Updater.busy) return
    val ctx = LocalContext.current
    val ready = Updater.ready != null
    val label = if (ready) (if (compact) "Reiniciar" else "Reiniciar para actualizar") else "Actualizar"
    val onClick = { if (ready) Updater.restart(ctx) else Updater.start(ctx, rel) }
    if (compact) Pill(label, onClick, modifier, height = 40.dp, hPad = 16.dp, textSize = 14)
    else Pill(label, onClick, modifier, height = 48.dp)
}

/** En Ajustes: qué versión tienes, buscar una nueva y qué trae. */
@Composable
private fun UpdateSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val rel = Updater.available
    Section("Actualizaciones") {
        Text("Tienes la versión ${remember { Updater.installedName(ctx) }}", color = C.Muted, fontSize = 13.sp)
        if (rel != null) {
            Text("Versión nueva: ${rel.name}", fontWeight = FontWeight.SemiBold)
            if (rel.notes.isNotBlank()) Text(rel.notes.trim(), color = C.Muted, fontSize = 13.sp)
            Text(updateLine(rel), color = C.LilaDeep, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            UpdateButton(rel, Modifier.fillMaxWidth(), compact = false)
        } else {
            OutlinePill(if (checking) "Buscando…" else "Buscar actualizaciones", {
                if (checking) return@OutlinePill
                checking = true; result = null
                scope.launch {
                    result = runCatching { Updater.check(ctx) }.fold(
                        { if (it == null) "Ya tienes la última versión." else null },
                        { "No se pudo revisar. ¿Tienes internet?" })
                    checking = false
                }
            })
            result?.let { Text(it, color = C.Muted, fontSize = 13.sp) }
        }
    }
}

/** Proveedor, API key, modelo y (en «Personalizado») URL. Cada proveedor recuerda su key y su modelo. */
@Composable
private fun OnlineSettings(store: Store) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf(store.providerId) }
    val prov = Providers.get(id)
    // Al cambiar de proveedor se recargan sus campos.
    var key by remember(id) { mutableStateOf(store.apiKey(id)) }
    var model by remember(id) { mutableStateOf(store.onlineModel(id)) }
    var url by remember { mutableStateOf(store.customUrl) }
    var open by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var test by remember(id) { mutableStateOf<String?>(null) }   // resultado de «Probar conexión»
    var testing by remember { mutableStateOf(false) }
    val ready = if (prov.custom) url.isNotBlank() else key.isNotBlank()

    Box {
        // Parece un campo de Ajustes, pero abre la lista de proveedores.
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, C.Line, RoundedCornerShape(16.dp))
            .clickable { open = true }.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("Proveedor", color = C.Muted, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(prov.name, Modifier.weight(1f), fontSize = 16.sp)
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = C.Muted)
            }
        }
        DropdownMenu(open, { open = false }, containerColor = C.Card, shape = RoundedCornerShape(18.dp)) {
            Providers.all.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.name, fontWeight = if (p.id == id) FontWeight.SemiBold else FontWeight.Normal) },
                    trailingIcon = {
                        when {
                            p.custom -> Text("tu URL", color = C.Muted, fontSize = 12.sp)
                            store.ready(p.id) -> Text("● con key", color = C.LilaDeep, fontSize = 12.sp)
                        }
                    },
                    onClick = { id = p.id; store.providerId = p.id; open = false },
                    modifier = if (p.id == id) Modifier.background(C.LilaSoft) else Modifier,
                )
            }
        }
    }
    if (prov.custom) LineField(url, { url = it; store.customUrl = it; test = null }, "URL base (p. ej. http://192.168.1.20:11434/v1)")
    OutlinedTextField(key, { key = it; store.setApiKey(id, it); test = null }, Modifier.fillMaxWidth(),
        label = { Text(if (prov.custom) "API key (opcional)" else "API key de ${prov.name}") }, singleLine = true,
        shape = RoundedCornerShape(16.dp),
        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { TextButton({ showKey = !showKey }) { Text(if (showKey) "Ocultar" else "Ver", color = C.Muted) } },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.Ink, unfocusedBorderColor = C.Line,
            focusedLabelColor = C.LilaDeep, unfocusedLabelColor = C.Muted, cursorColor = C.Ink))
    LineField(model, { model = it; store.setOnlineModel(id, it); test = null }, "Modelo")
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!prov.custom) Text("Conseguir una API key ↗", Modifier.clickable {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(prov.keyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.padding(vertical = 4.dp), color = C.LilaDeep, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        Text(if (ready) "● Lista para usarse" else "Falta la API key", color = if (ready) C.LilaDeep else C.Muted,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
    OutlinePill(if (testing) "Probando…" else "Probar conexión", {
        if (!testing && ready) { testing = true; scope.launch { test = Prompts.testOnline(store) ?: ""; testing = false } }
    })
    test?.let {
        if (it.isEmpty()) Text("✓ Conectó con ${if (prov.custom) "tu servidor" else prov.name}", color = C.LilaDeep, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        else Text("No conectó: $it", color = Color(0xFFB02A2A), fontSize = 13.sp)
    }
    if (!ready) Text(if (prov.custom) "Sin URL se usa la musa del teléfono." else "Sin API key se usa la musa del teléfono.",
        color = C.Muted, fontSize = 12.sp)
}

@Composable
fun AppPicker(selected: Set<String>, onChange: (Set<String>) -> Unit, onDone: () -> Unit) {
    BackHandler(onBack = onDone)   // el Atrás del teléfono regresa a Ajustes, no a Inicio
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }.filter { it.first != ctx.packageName }.sortedBy { it.second.lowercase() }
    }
    var query by remember { mutableStateOf("") }
    // Sin buscar, las marcadas van arriba; al buscar, se filtra por nombre sin importar acentos ni mayúsculas.
    val shown = remember(query) {
        val q = plain(query.trim())
        if (q.isEmpty()) apps.sortedByDescending { it.first in selected }
        else apps.filter { plain(it.second).contains(q) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Rounded.ArrowBack, onDone)
            Spacer(Modifier.width(12.dp))
            H("Apps a bloquear", 24, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        LineField(query, { query = it }, "Buscar app")
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 80.dp + navBottom())) {
            items(shown, key = { it.first }) { (pkg, label) ->
                val on = pkg in selected
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Card)
                    .clickable { onChange(if (on) selected - pkg else selected + pkg) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Box(Modifier.size(28.dp).clip(CircleShape).background(if (on) C.Lila else C.Soft), contentAlignment = Alignment.Center) {
                        if (on) Icon(Icons.Rounded.Check, null, tint = C.OnLila, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- TRABAJANDO

/** Lo que la musa está haciendo: descarga o generación. progress va de 0 a 1. */
data class Work(val title: String, val stage: String, val progress: Float, val detail: String? = null,
                val cancellable: Boolean = false, val cancelLabel: String = "Pausar")

/** Aviso tipo «felicitación» con anillo de progreso. No se cierra tocando fuera, para no interrumpir. */
@Composable
fun WorkDialog(w: Work, onCancel: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        val view = LocalView.current
        DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        val shown by animateFloatAsState(w.progress.coerceIn(0f, 1f), tween(450), label = "progreso")
        Column(Modifier.padding(horizontal = 12.dp).widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(C.Night).padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(128.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxSize(), color = C.Lila,
                    trackColor = C.Ink2, strokeWidth = 9.dp, strokeCap = StrokeCap.Round)
                Text("${(shown * 100).toInt()}%", color = Color.White, fontFamily = Display, fontWeight = FontWeight.Medium, fontSize = 30.sp)
            }
            Spacer(Modifier.height(2.dp))
            H(w.title, 26, Color.White)
            Text(w.stage, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, fontSize = 15.sp)
            if (w.detail != null) Text(w.detail, color = C.Lila, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("No cierres la app mientras trabaja.", color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            if (w.cancellable) TextButton(onClick = onCancel) { Text(w.cancelLabel, color = Color.White) }
        }
    }
}

@Composable
fun ErrorDialog(message: String, onRetry: (() -> Unit)?, onClose: () -> Unit) =
    AlertDialog(onDismissRequest = onClose, containerColor = C.Bg, shape = RoundedCornerShape(28.dp),
        title = { H("Algo salió mal", 24) }, text = { Text(message) },
        confirmButton = { if (onRetry != null) Pill("Reintentar", onRetry, height = 44.dp) else Pill("Cerrar", onClose, height = 44.dp) },
        dismissButton = { if (onRetry != null) TextButton(onClick = onClose) { Text("Cerrar", color = C.Ink) } })

/** Tarjeta de un modelo del teléfono: se elige tocándola; abajo, descargar o eliminar. */
@Composable
fun ModelCard(m: ModelSpec, selected: Boolean, ready: Boolean, partial: Long, onSelect: () -> Unit, onDownload: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (selected) C.LilaSoft else C.Bg)
        .clickable(onClick = onSelect).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(if (selected) C.Fill else C.Line), contentAlignment = Alignment.Center) {
                if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(if (C.dark) C.Night else C.Lila))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(m.blurb, color = C.Muted, fontSize = 12.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                ready -> "Descargada · ${LocalModel.gb(m.size)} GB"
                partial > 0 -> "A medias · ${LocalModel.gb(partial)} / ${LocalModel.gb(m.size)} GB"
                else -> "No descargada · ${LocalModel.gb(m.size)} GB"
            }, Modifier.weight(1f).padding(start = 34.dp), color = if (ready) C.LilaDeep else C.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (ready) TextButton(onClick = onDelete) { Text("Eliminar", color = Color(0xFFB4483C)) }
            else Pill(if (partial > 0) "Continuar" else "Descargar", onDownload, height = 36.dp, hPad = 16.dp, textSize = 13)
        }
    }
}

/** 45 s → «<1 min», 754 s → «12 min», 4000 s → «1 h 6 min». */
fun duration(seconds: Long): String {
    val m = seconds / 60
    return when {
        m < 1 -> "<1 min"
        m < 60 -> "$m min"
        m % 60 == 0L -> "${m / 60} h"
        else -> "${m / 60} h ${m % 60} min"
    }
}

/** Minúsculas y sin acentos, para buscar «camara» y encontrar «Cámara». */
private fun plain(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{M}"), "")

/** Si el servicio de bloqueo está conectado ahora mismo (activado y corriendo). */
fun blockerRunning(ctx: android.content.Context): Boolean {
    if (BlockerService.connected) return true
    val am = ctx.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
    return am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.resolveInfo.serviceInfo.packageName == ctx.packageName }
}

/** Por qué soseol cambia las notificaciones de las apps bloqueadas. */
@Composable
private fun NotifInfoDialog(onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, containerColor = C.Bg, shape = RoundedCornerShape(28.dp),
    title = { H("Notificaciones", 24) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Si picas la notificación de una app bloqueada, como un mensaje de Instagram, esa app se abre y da " +
                "«visto» antes de que el bloqueo alcance a taparla.", fontSize = 14.sp)
            Text("Con esto activado, mientras dure el bloqueo soseol cambia esas notificaciones por una copia igual: " +
                "ves quién te escribió y qué dice, pero al picarla se abre soseol. Ya que escribiste, la misma copia " +
                "te lleva a la conversación.", fontSize = 14.sp)
            Text("Solo toca las de tus apps bloqueadas; las demás, las llamadas y los avisos fijos llegan normal. " +
                "Para activarlo, dale acceso a las notificaciones a soseol.", fontSize = 14.sp)
        }
    },
    confirmButton = { Pill("Entendido", onClose, height = 44.dp) },
)

/** Qué hace el bloqueo y cómo dejarlo funcionando, sobre todo en Xiaomi. */
@Composable
private fun BlockerInfoDialog(onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, containerColor = C.Bg, shape = RoundedCornerShape(28.dp),
    title = { H("Bloqueo de apps", 24) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Desde la hora que elijas, si todavía no escribes tu historia del día, al abrir una de tus apps " +
                "distractoras se abre soseol encima. Al llegar al mínimo de palabras quedan libres el resto del día; " +
                "al día siguiente, desde esa misma hora, se vuelven a bloquear hasta que escribas.", fontSize = 14.sp)
            Text("Para que funcione", fontWeight = FontWeight.SemiBold)
            Text("• Activa el permiso: Accesibilidad → Apps instaladas → soseol. Solo se usa para saber qué app está " +
                "al frente; no lee lo que hay en la pantalla.", fontSize = 14.sp)
            Text("• Si dice «Desconectado» aunque esté activado, apágalo y vuelve a prenderlo.", fontSize = 14.sp)
            Text("En Xiaomi, Redmi y POCO", fontWeight = FontWeight.SemiBold)
            Text("El sistema cierra soseol al limpiar recientes y el bloqueo se desconecta. Para evitarlo: ponle candado " +
                "en recientes (deja presionada su tarjeta), quita el límite de batería y activa «Inicio automático» " +
                "en Seguridad → Apps → Permisos. La guía completa está en el README.", fontSize = 14.sp)
        }
    },
    confirmButton = { Pill("Entendido", onClose, height = 44.dp) },
)
