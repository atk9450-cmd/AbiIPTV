package com.murat.abiiptv

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.widget.Toast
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private val Bg = Color(0xFF060A14)
private val Card = Color(0xFF111A2E)
private val Blue = Color(0xFF2F7BFF)
private val Muted = Color(0xFF93A1BD)
private const val AGENT = "VLC/3.0.20 LibVLC/3.0.20"
private const val ALL = "Tümü"
private const val FAV = "★ Favoriler"

data class Channel(val name: String, val url: String, val group: String, val agent: String?, val referer: String?)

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
    var screen by remember { mutableStateOf("home") }
    var section by remember { mutableStateOf("tv") }
    var retried by remember { mutableStateOf(false) }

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
        retried = false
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
            channels.firstOrNull { it.url == prefs.getString("last", null) }?.let { play(it); if (screen == "home") player.pause() }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val c = current
                if (!retried && c != null) {
                    retried = true
                    player.setMediaItem(MediaItem.Builder().setUri(c.url).setMimeType(MimeTypes.APPLICATION_M3U8).build())
                    player.prepare()
                } else status = "Yayın açılamadı (${error.errorCodeName})"
            }
        }
        player.addListener(listener)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause()
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START && screen != "home") player.play()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer); player.release() }
    }

    SideEffect {
        val bars = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        WindowCompat.setDecorFitsSystemWindows(activity.window, !full && screen != "home")
        if (full || screen == "home") bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        activity.onKey = { code ->
            when {
                dialog || screen == "home" -> false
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
    BackHandler(screen != "home") {
        if (full) full = false else { screen = "home"; player.pause() }
    }
    LaunchedEffect(screen) {
        activity.requestedOrientation = if (screen == "home") ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun open(target: String) {
        when (target) {
            "m3u", "ayar" -> dialog = true
            "epg" -> Toast.makeText(context, "TV rehberi henüz hazır değil", Toast.LENGTH_SHORT).show()
            "oyun" -> Toast.makeText(context, "Oyunlar henüz hazır değil", Toast.LENGTH_SHORT).show()
            "cikis" -> activity.finish()
            else -> {
                section = target
                group = if (target == "fav") FAV else ALL
                search = ""
                screen = "tv"
                player.play()
            }
        }
    }

    val video: @Composable (Modifier) -> Unit = { m ->
        Box(m.background(Color.Black)) {
            AndroidView(
                factory = { PlayerView(it).apply { useController = false; keepScreenOn = true; isFocusable = false } },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().clickable { full = !full })
            Text(status, color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).background(Color(0x99000000)).padding(6.dp))
        }
    }
    val categories: LazyListContent = {
        items(groups) { g -> Item(g, group == g, onClick = { group = g }) }
    }
    val channelList: @Composable (Modifier) -> Unit = { m ->
        val state = rememberLazyListState()
        LaunchedEffect(group, search) { state.scrollToItem(0) }
        LazyColumn(m, state = state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(visible) { c ->
                Item((if (c.url in favorites) "★ " else "") + c.name, c == current, Modifier.fillMaxWidth(),
                    onLong = { toggleFavorite(c) },
                    onClick = { if (c == current) full = true else play(c) })
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, surface = Card, background = Bg)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            if (screen == "home") Home(status) { open(it) }
            else if (full) video(Modifier.fillMaxSize())
            else Column(Modifier.background(Brush.verticalGradient(listOf(Color(0xFF12244A), Bg))).safeDrawingPadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ABİ İPTV", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Blue).padding(horizontal = 14.dp, vertical = 6.dp))
                    Text("${visible.size} kanal", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Item("＋ Liste", false, onClick = { dialog = true })
                }
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Kanal ara") })
                if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LazyColumn(Modifier.weight(0.8f), verticalArrangement = Arrangement.spacedBy(6.dp), content = categories)
                        channelList(Modifier.weight(1.2f).fillMaxHeight())
                        video(Modifier.weight(1.8f).aspectRatio(16f / 9f))
                    }
                } else {
                    video(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = categories)
                    channelList(Modifier.weight(1f).fillMaxWidth())
                }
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

private typealias LazyListContent = androidx.compose.foundation.lazy.LazyListScope.() -> Unit

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Item(text: String, selected: Boolean, modifier: Modifier = Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(text, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
        modifier = modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) Blue else Card)
            .border(3.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(onLongClick = onLong, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp))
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
private val nameRegex = Regex(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)(.*)$")

fun parseM3u(text: String): List<Channel> {
    val result = mutableListOf<Channel>()
    var name = ""
    var group = ""
    var agent: String? = null
    var referer: String? = null
    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF", true) -> {
                name = nameRegex.find(line)?.groupValues?.get(1)?.trim().orEmpty()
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
                result.add(Channel(name.ifBlank { "Kanal ${result.size + 1}" }, line.substringBefore('|'), group.ifBlank { "Diğer" }, agent, referer))
                name = ""; group = ""; agent = null; referer = null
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
