package com.murat.abiiptv

import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.*
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.lazy.LazyListScope
import java.net.HttpURLConnection
import java.net.URL

private val Bg = Color(0xFF05060A)
private val Card = Color(0xFF161B2B)
private val Gold = Color(0xFFE2BE70)
private val Muted = Color(0xFF8A91A0)
private const val AGENT = "VLC/3.0.20 LibVLC/3.0.20"
private val OTHER_AGENTS = listOf("IPTVSmartersPlayer", "okhttp/4.12.0", "Lavf/60.16.100", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
private const val ALL = "Tümü"
private const val FAV = "★ Favoriler"

data class Channel(val name: String, val url: String, val group: String, val logo: String?, val agent: String?, val referer: String?)

class MainActivity : ComponentActivity() {
    var onKey: (Int) -> Boolean = { false }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App(this) }
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && onKey(event.keyCode)) return true
        return super.dispatchKeyEvent(event)
    }
}

@Composable
private fun App(activity: MainActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("abi_iptv", 0) }
    val cache = remember { File(context.filesDir, "list.m3u") }
    val http = remember { DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent(AGENT) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
    }
    var channels by remember { mutableStateOf(emptyList<Channel>()) }
    var current by remember { mutableStateOf<Channel?>(null) }
    var group by remember { mutableStateOf(ALL) }
    var search by remember { mutableStateOf("") }
    var link by remember { mutableStateOf(prefs.getString("playlist_url", "") ?: "") }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())!!.toSet()) }
    var status by remember { mutableStateOf("") }
    var full by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf("tv") }
    var attempt by remember { mutableIntStateOf(0) }

    val groups = remember(channels, section) { listOf(ALL, FAV) + channels.map { it.group }.filter { inSection(it, section) }.distinct() }
    val visible = remember(channels, group, search, favorites, section) {
        channels.filter {
            inSection(it.group, section) &&
            (group == ALL || (group == FAV && it.url in favorites) || it.group == group) &&
                (search.isBlank() || it.name.contains(search, true))
        }
    }

    fun play(c: Channel) {
        current = c
        attempt = 0
        player.stop()
        status = c.name
        prefs.edit().putString("last", c.url).apply()
        http.setUserAgent(c.agent ?: AGENT)
        http.setDefaultRequestProperties(c.referer?.let { mapOf("Referer" to it) } ?: emptyMap())
        player.setMediaItem(MediaItem.fromUri(c.url))
        player.prepare()
        player.play()
    }

    fun zap(step: Int) {
        val list = if (visible.isEmpty()) channels else visible
        if (list.isEmpty()) return
        val i = list.indexOf(current)
        play(list[if (i < 0) 0 else (i + step).mod(list.size)])
    }

    fun toggleFavorite(c: Channel) {
        favorites = if (c.url in favorites) favorites - c.url else favorites + c.url
        prefs.edit().putStringSet("favorites", favorites).apply()
    }

    fun load(read: () -> String) {
        scope.launch {
            status = "Liste yükleniyor…"
            try {
                val list = withContext(Dispatchers.IO) {
                    val text = read()
                    val parsed = parseM3u(text)
                    if (parsed.isNotEmpty()) cache.writeText(text)
                    parsed
                }
                if (list.isEmpty()) error("Kanal bulunamadı")
                channels = list
                group = ALL
                status = "${list.size} kanal yüklendi"
            } catch (e: Exception) {
                status = "Liste yüklenemedi: ${e.message}"
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load { context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
    }

    LaunchedEffect(Unit) {
        if (cache.exists()) {
            channels = withContext(Dispatchers.IO) { parseM3u(cache.readText()) }
            channels.firstOrNull { it.url == prefs.getString("last", null) }?.let { play(it) }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val c = current ?: return
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                if (attempt < OTHER_AGENTS.size) {
                    http.setUserAgent(OTHER_AGENTS[attempt])
                    attempt++
                    status = "Tekrar deneniyor ($attempt/${OTHER_AGENTS.size})…"
                    val item = MediaItem.Builder().setUri(c.url)
                    if (code == null) item.setMimeType(MimeTypes.APPLICATION_M3U8)
                    player.setMediaItem(item.build())
                    player.prepare()
                } else status = "Yayın açılamadı: " + (code?.let { "HTTP $it" } ?: error.errorCodeName)
            }
        }
        player.addListener(listener)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause()
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START) player.play()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer); player.release() }
    }

    SideEffect {
        val bars = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        WindowCompat.setDecorFitsSystemWindows(activity.window, !full)
        if (full) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        activity.onKey = { code ->
            when {
                dialog -> false
                code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_MEDIA_NEXT -> { zap(1); true }
                code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { zap(-1); true }
                code == KeyEvent.KEYCODE_MENU -> { current?.let { toggleFavorite(it) }; true }
                full && code == KeyEvent.KEYCODE_DPAD_UP -> { zap(1); true }
                full && code == KeyEvent.KEYCODE_DPAD_DOWN -> { zap(-1); true }
                full && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) -> { full = false; true }
                else -> false
            }
        }
    }
    BackHandler(full) { full = false }

    var searching by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
    LaunchedEffect(current, full) { banner = true; delay(3500); banner = false }
    val listFocus = remember { FocusRequester() }
    val tr = Locale("tr", "TR")

    val video: @Composable (Modifier) -> Unit = { m ->
        Box(m.background(Color.Black)) {
            AndroidView(
                factory = { PlayerView(it).apply { useController = false; keepScreenOn = true; isFocusable = false } },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().clickable { full = !full })
            val ch = current
            if (full && banner && ch != null) {
                Column(Modifier.align(Alignment.BottomStart).padding(32.dp).panel().padding(horizontal = 24.dp, vertical = 14.dp)) {
                    Text("${visible.indexOf(ch) + 1}  •  ${ch.name}", color = Color.White, fontSize = 24.sp, fontFamily = FontFamily.Serif)
                    Text(status, color = Gold, fontSize = 13.sp)
                }
            }
        }
    }
    val categories: LazyListScope.() -> Unit = {
        items(groups) { g -> Item(group == g, { group = g }) { c -> Text(g, color = c, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    }
    val channelList: @Composable (Modifier) -> Unit = { m ->
        val start = visible.indexOf(current).coerceAtLeast(0)
        val state = rememberLazyListState(start)
        LaunchedEffect(current, visible) {
            val i = visible.indexOf(current).coerceAtLeast(0)
            if (visible.isNotEmpty() && state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem(i)
            delay(150)
            if (!searching && !dialog) runCatching { listFocus.requestFocus() }
        }
        if (visible.isEmpty()) Box(m, contentAlignment = Alignment.Center) {
            Text(if (channels.isEmpty()) "Ayarlar’dan yayın listesi ekleyin" else "Bu bölümde kanal yok", color = Muted, fontSize = 13.sp)
        } else LazyColumn(m, state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(visible) { i, ch ->
                val target = ch == current || (current !in visible && i == 0)
                Item(ch == current, { if (ch == current) full = true else play(ch) },
                    Modifier.fillMaxWidth().then(if (target) Modifier.focusRequester(listFocus) else Modifier), { toggleFavorite(ch) }) { c ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${i + 1}", color = c, fontSize = 12.sp, modifier = Modifier.width(30.dp))
                        Box(Modifier.size(44.dp, 30.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF232A40)), contentAlignment = Alignment.Center) {
                            Text(ch.name.take(2).uppercase(), color = Gold, fontSize = 11.sp)
                            AsyncImage(ch.logo, null, Modifier.fillMaxSize())
                        }
                        Text(ch.name, color = c, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (ch.url in favorites) Text("★", color = c)
                    }
                }
            }
        }
    }
    val info: @Composable (Modifier) -> Unit = { m ->
        Column(m.panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(current?.name ?: "Kanal seçin", color = Color.White, fontSize = 22.sp, fontFamily = FontFamily.Serif, maxLines = 1)
            Text(current?.let { "${it.group}  •  Canlı yayın" } ?: status, color = Muted, fontSize = 12.sp, maxLines = 1)
            current?.let { ch ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Item(true, { full = true }) { c -> Text("Tam ekran", color = c, fontSize = 13.sp) }
                    Item(false, { toggleFavorite(ch) }) { c -> Text(if (ch.url in favorites) "Favoriden çıkar" else "Favorilere ekle", color = c, fontSize = 13.sp) }
                }
                Text(status, color = Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
    fun select(tab: String) { section = tab; group = ALL; search = "" }

    MaterialTheme(colorScheme = darkColorScheme(primary = Gold, surface = Card, background = Bg)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            if (full) video(Modifier.fillMaxSize())
            else Column(Modifier.background(Brush.linearGradient(listOf(Color(0xFF101830), Bg, Color(0xFF241D10)))).safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Row {
                            Text("ABİ ", color = Color.White, fontSize = 24.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                            Text("İPTV", color = Gold, fontSize = 24.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                        }
                        Text("PREMIUM", color = Gold, fontSize = 9.sp, letterSpacing = 5.sp)
                    }
                    Row(Modifier.weight(1f).padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("tv" to "Canlı TV", "film" to "Filmler", "dizi" to "Diziler", "spor" to "Spor", "fav" to "Favoriler").forEach { (key, label) ->
                            Item(section == key, { select(key); if (key == "fav") group = FAV }) { c -> Text(label, color = c, fontSize = 14.sp) }
                        }
                        Item(searching, { searching = !searching; search = "" }) { c -> Text("Ara", color = c, fontSize = 14.sp) }
                        Item(false, { dialog = true }) { c -> Text("Ayarlar", color = c, fontSize = 14.sp) }
                    }
                    if (wide) Column(horizontalAlignment = Alignment.End) {
                        Text(SimpleDateFormat("HH:mm", tr).format(now), color = Color.White, fontSize = 22.sp, fontFamily = FontFamily.Serif)
                        Text(SimpleDateFormat("d MMMM yyyy EEEE", tr).format(now), color = Muted, fontSize = 11.sp)
                    }
                }
                if (searching) OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Kanal ara", color = Muted) })
                if (wide) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LazyColumn(Modifier.weight(0.75f).fillMaxHeight().panel().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = categories)
                        channelList(Modifier.weight(1.25f).fillMaxHeight().panel().padding(8.dp))
                        Column(Modifier.weight(1.75f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            video(Modifier.fillMaxWidth().aspectRatio(16f / 9f).border(1.dp, Gold, RoundedCornerShape(14.dp)).padding(3.dp))
                            info(Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                } else {
                    video(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), content = categories)
                    channelList(Modifier.weight(1f).fillMaxWidth())
                }
                Text("Bu program MURAT CENGİZ tarafından yapılmıştır  •  2027", color = Gold, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
        if (dialog) AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Yayın listesi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(link, { link = it }, singleLine = true, label = { Text("M3U bağlantısı") })
                    OutlinedButton({ dialog = false; picker.launch(arrayOf("*/*")) }) { Text("Dosyadan seç") }
                }
            },
            confirmButton = {
                Button({
                    dialog = false
                    val address = link.trim()
                    prefs.edit().putString("playlist_url", address).apply()
                    load { download(address) }
                }) { Text("Yükle") }
            }
        )
    }
}

private fun Modifier.panel() = clip(RoundedCornerShape(16.dp))
    .background(Brush.verticalGradient(listOf(Color(0xF0181E30), Color(0xF00C0F19))))
    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(16.dp))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Item(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, content: @Composable (Color) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val fill = when {
        focused -> Brush.verticalGradient(listOf(Color(0xFFF2D692), Color(0xFFBE9242)))
        selected -> Brush.verticalGradient(listOf(Color(0xFF3E341F), Color(0xFF261F13)))
        else -> Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Box(modifier.clip(shape)
        .background(fill)
        .border(1.dp, if (selected) Gold else Color.Transparent, shape)
        .onFocusChanged { focused = it.isFocused }
        .combinedClickable(onLongClick = onLong, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        content(if (focused) Color(0xFF181208) else if (selected) Gold else Color(0xFFE6E4DE))
    }
}

private fun download(address: String): String {
    val c = URL(address).openConnection() as HttpURLConnection
    c.connectTimeout = 20000
    c.readTimeout = 60000
    c.setRequestProperty("User-Agent", AGENT)
    try {
        if (c.responseCode !in 200..299) error("Sunucu HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally {
        c.disconnect()
    }
}

private val groupRegex = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
private val logoRegex = Regex("tvg-logo=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
private val nameRegex = Regex(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)(.*)$")

fun parseM3u(text: String): List<Channel> {
    val result = mutableListOf<Channel>()
    var name = ""
    var group = ""
    var agent: String? = null
    var referer: String? = null
    var logo: String? = null
    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF", true) -> {
                name = nameRegex.find(line)?.groupValues?.get(1)?.trim().orEmpty()
                logo = logoRegex.find(line)?.groupValues?.get(1)
                groupRegex.find(line)?.let { group = it.groupValues[1] } ?: run { group = "" }
            }
            line.startsWith("#EXTGRP:", true) -> group = line.substringAfter(':').trim()
            line.startsWith("#EXTVLCOPT:http-user-agent=", true) -> agent = line.substringAfter('=')
            line.startsWith("#EXTVLCOPT:http-referrer=", true) -> referer = line.substringAfter('=')
            line.contains("://") && !line.startsWith("#") -> {
                line.substringAfter('|', "").split('&').forEach {
                    if (it.startsWith("User-Agent=", true)) agent = it.substringAfter('=')
                    if (it.startsWith("Referer=", true)) referer = it.substringAfter('=')
                }
                result.add(Channel(name.ifBlank { "Kanal ${result.size + 1}" }, line.substringBefore('|'), group.ifBlank { "Diğer" }, logo, agent, referer))
                name = ""; group = ""; agent = null; referer = null; logo = null
            }
        }
    }
    return result
}

private fun inSection(group: String, section: String): Boolean {
    val words = when (section) {
        "film", "sinema" -> listOf("film", "movie", "sinema", "vod")
        "dizi" -> listOf("dizi", "series")
        "spor" -> listOf("spor", "sport")
        "muzik" -> listOf("müzik", "muzik", "music")
        else -> return true
    }
    return words.any { group.contains(it, true) }
}
