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
import androidx.media3.ui.AspectRatioFrameLayout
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

data class Channel(val name: String, val url: String, val group: String, val logo: String?, val agent: String?, val referer: String?, val tvgId: String = "", val catchup: String = "", val source: String = "", val days: Int = 0)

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
    var intro by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var channels by remember { mutableStateOf(emptyList<Channel>()) }
    var current by remember { mutableStateOf<Channel?>(null) }
    var group by remember { mutableStateOf(ALL) }
    var search by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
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

    var epg by remember { mutableStateOf(emptyMap<String, List<Programme>>()) }
    var epgLink by remember { mutableStateOf(prefs.getString("epg", "") ?: "") }
    var guide by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(prefs.getStringSet("locked", emptySet())!!.toSet()) }
    var pin by remember { mutableStateOf(prefs.getString("pin", "") ?: "") }
    var unlocked by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val records = remember { File(context.getExternalFilesDir(null), "kayit").apply { mkdirs() } }

    fun blocked(c: Channel) = pin.isNotEmpty() && !unlocked && c.group in locked
    fun withPin(action: () -> Unit) {
        if (pin.isEmpty() || unlocked) action()
        else ask = "PIN girin" to { entered -> if (entered == pin) { unlocked = true; ask = null; action() } else status = "Yanlış PIN" }
    }

    fun play(c: Channel) {
        if (blocked(c)) { withPin { current = null; unlocked = true; status = "Kilit açıldı, kanalı tekrar seçin" }; return }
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
        val list = (if (visible.isEmpty()) channels else visible).filter { !blocked(it) }
        if (list.isEmpty()) return
        val i = list.indexOf(current)
        play(list[if (i < 0) 0 else (i + step).mod(list.size)])
    }

    fun toggleFavorite(c: Channel) {
        favorites = if (c.url in favorites) favorites - c.url else favorites + c.url
        prefs.edit().putStringSet("favorites", favorites).apply()
    }

    val dir = remember { File(context.filesDir, "lists").apply { mkdirs() } }
    var files by remember { mutableStateOf(emptyList<File>()) }
    val opts = remember { mutableStateMapOf<String, Int>().apply { OPTIONS.forEach { put(it.key, if (it.key == "sleep") 0 else prefs.getInt(it.key, it.initial)) } } }

    suspend fun refresh() {
        val (found, list) = withContext(Dispatchers.IO) {
            val found = dir.listFiles().orEmpty().sortedBy { it.name }
            found to found.flatMap { parseM3u(it.readText()) }
        }
        files = found
        channels = list
        val address = epgLink.ifBlank {
            withContext(Dispatchers.IO) {
                found.firstNotNullOfOrNull { f -> f.useLines { l -> l.firstOrNull() }?.let { Regex("(?:url-tvg|x-tvg-url)=\"([^\",]+)").find(it)?.groupValues?.get(1) } }
            }.orEmpty()
        }
        if (address.isNotBlank()) scope.launch {
            try {
                val ids = list.map { it.tvgId }.toSet()
                epg = withContext(Dispatchers.IO) { loadEpg(address, ids) }
                if (epg.isEmpty()) status = "Rehberde kanallarınızla eşleşen program yok"
            } catch (e: Exception) { status = "Rehber yüklenemedi: ${e.message}" }
        }
    }

    fun load(address: String?, read: () -> String) {
        scope.launch {
            status = "Liste yükleniyor…"
            try {
                val name = "${System.currentTimeMillis()}.m3u"
                withContext(Dispatchers.IO) {
                    val text = read()
                    if (parseM3u(text).isEmpty()) error("Kanal bulunamadı")
                    File(dir, name).writeText(text)
                }
                if (address != null) prefs.edit().putString("src_$name", address).apply()
                refresh()
                group = ALL
                status = "${channels.size} kanal hazır"
            } catch (e: Exception) {
                status = "Liste yüklenemedi: ${e.message}"
            }
        }
    }

    fun playOther(url: String, label: String) {
        attempt = OTHER_AGENTS.size
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
        status = label
        guide = false
        full = true
    }

    fun toggleRecord() {
        val running = job
        if (running != null) { running.cancel(); job = null; status = "Kayıt durduruldu"; return }
        val c = current ?: return
        val stamp = SimpleDateFormat("dd-MM_HH-mm", Locale.US).format(Date())
        val file = File(records, c.name.replace(Regex("[^\\p{L}\\p{N} ]"), "") + " " + stamp + ".ts")
        status = "Kayıt başladı"
        job = scope.launch {
            try { record(c.url, c.agent ?: AGENT, file); status = "Kayıt bitti" }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Kayıt hatası: ${e.message}" }
            job = null
        }
    }

    fun update() {
        scope.launch {
            status = "Listeler güncelleniyor…"
            var failed = 0
            withContext(Dispatchers.IO) {
                files.forEach { f ->
                    val address = prefs.getString("src_${f.name}", null) ?: return@forEach
                    try {
                        val text = download(address)
                        if (parseM3u(text).isNotEmpty()) f.writeText(text) else failed++
                    } catch (e: Exception) { failed++ }
                }
            }
            refresh()
            status = if (failed == 0) "Listeler güncellendi" else "$failed liste güncellenemedi"
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load(null) { context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
    }

    LaunchedEffect(Unit) {
        if (cache.exists()) {
            val first = File(dir, "1.m3u")
            if (cache.renameTo(first)) prefs.getString("playlist_url", null)?.let { prefs.edit().putString("src_1.m3u", it).apply() }
        }
        refresh()
        if (opts["auto"] == 0) channels.firstOrNull { it.url == prefs.getString("last", null) && !blocked(it) }?.let { play(it) }
    }

    LaunchedEffect(opts["sub"], opts["audio"], opts["quality"]) {
        val height = listOf(Int.MAX_VALUE, 1080, 720, 480)[opts["quality"] ?: 0]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, opts["sub"] == 0)
            .setPreferredTextLanguage("tr")
            .setPreferredAudioLanguage(listOf(null, "tr", "en")[opts["audio"] ?: 0])
            .setMaxVideoSize(Int.MAX_VALUE, height)
            .build()
    }
    LaunchedEffect(opts["sleep"]) {
        val minutes = listOf(0, 30, 60, 90, 120)[opts["sleep"] ?: 0]
        if (minutes > 0) { delay(minutes * 60_000L); activity.finish() }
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
                intro -> true
                dialog || guide || ask != null -> false
                full && code == KeyEvent.KEYCODE_DPAD_LEFT -> { player.seekBack(); true }
                full && code == KeyEvent.KEYCODE_DPAD_RIGHT -> { player.seekForward(); true }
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
                update = {
                    it.player = player
                    it.resizeMode = listOf(AspectRatioFrameLayout.RESIZE_MODE_FIT, AspectRatioFrameLayout.RESIZE_MODE_FILL, AspectRatioFrameLayout.RESIZE_MODE_ZOOM)[opts["aspect"] ?: 0]
                    it.subtitleView?.setFractionalTextSize(listOf(0.04f, 0.0533f, 0.075f)[opts["size"] ?: 1])
                },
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
        items(groups) { g -> Item(group == g, { if (g in locked) { withPin { group = g } } else { group = g }; Unit }, onLong = { withPin { if (pin.isEmpty()) status = "Önce Ayarlar’dan PIN belirleyin" else { locked = if (g in locked) locked - g else locked + g; prefs.edit().putStringSet("locked", locked).apply() }; Unit } }) { c -> Text(if (g in locked) "🔒 $g" else g, color = c, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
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
            itemsIndexed(visible) { i, c0 ->
                val ch = c0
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
                val time = SimpleDateFormat("HH:mm", tr)
                epg[ch.tvgId]?.filter { it.stop > now.time }?.sortedBy { it.start }?.take(2)?.forEach {
                    Text("${time.format(Date(it.start))}  ${it.title}", color = Color.White, fontSize = 12.sp, maxLines = 1)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Item(false, { guide = true }) { c -> Text("Rehber", color = c, fontSize = 13.sp) }
                    Item(job != null, { toggleRecord() }) { c -> Text(if (job != null) "■ Kaydı durdur" else "● Kaydet", color = c, fontSize = 13.sp) }
                    Item(false, { play(ch) }) { c -> Text("Canlı", color = c, fontSize = 13.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Item(true, { full = true }) { c -> Text("Tam ekran", color = c, fontSize = 13.sp) }
                    Item(false, { toggleFavorite(ch) }) { c -> Text(if (ch.url in favorites) "Favoriden çıkar" else "Favorilere ekle", color = c, fontSize = 13.sp) }
                }
                Text(status, color = Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
    fun select(tab: String) { section = tab; group = ALL; search = "" }

    LaunchedEffect(intro) { player.volume = if (intro) 0f else 1f }

    MaterialTheme(colorScheme = darkColorScheme(primary = Gold, surface = Card, background = Bg)) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            if (guide) GuideScreen(
                current, epg[current?.tvgId].orEmpty(), records.listFiles().orEmpty().sortedByDescending { it.lastModified() },
                onProgramme = { pr ->
                    val c = current
                    val url = c?.let { catchupUrl(it, pr) }
                    if (url != null) playOther(url, "Geçmiş yayın: ${pr.title}") else status = "Bu kanal geçmiş yayını desteklemiyor"
                },
                onRecording = { playOther(it.toURI().toString(), it.name) },
                status = status, onClose = { guide = false }
            )
            else if (dialog) SettingsScreen(
                status, link, { link = it }, opts,
                lists = files.map { it.name to (prefs.getString("src_${it.name}", null) ?: "Dosyadan eklendi") },
                onAdd = { val a = link.trim(); if (a.startsWith("http")) { link = ""; load(a) { download(a) } } },
                onFile = { picker.launch(arrayOf("*/*")) },
                onDelete = { name -> File(dir, name).delete(); prefs.edit().remove("src_$name").apply(); scope.launch { refresh() } },
                onUpdate = { update() },
                onOption = { key, value -> opts[key] = value; prefs.edit().putInt(key, value).apply() },
                onClose = { dialog = false },
                epgLink = epgLink, onEpg = { epgLink = it },
                onSaveEpg = { prefs.edit().putString("epg", epgLink.trim()).apply(); status = "Rehber yükleniyor…"; scope.launch { refresh() } },
                pinSet = pin.isNotEmpty(),
                onPinChange = {
                    withPin {
                        ask = "Yeni PIN" to { new -> pin = new; unlocked = false; ask = null; prefs.edit().putString("pin", new).apply(); status = "PIN kaydedildi" }
                    }
                },
                onLockNow = { unlocked = false; player.stop(); current = null; group = ALL; status = "Kilitlendi" }
            )
            else if (full) video(Modifier.fillMaxSize())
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
    }
    ask?.let { (title, action) -> PinDialog(title, { ask = null }, action) }
    if (intro) Intro { intro = false }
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
    var info = ""
    for (raw in text.removePrefix("\uFEFF").lineSequence()) {
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF", true) -> {
                name = nameRegex.find(line)?.groupValues?.get(1)?.trim().orEmpty()
                info = line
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
                result.add(Channel(name.ifBlank { "Kanal ${result.size + 1}" }, line.substringBefore('|'), group.ifBlank { "Diğer" }, logo, agent, referer, attr(info, "tvg-id").lowercase(java.util.Locale.ROOT), attr(info, "catchup"), attr(info, "catchup-source"), attr(info, "catchup-days").toIntOrNull() ?: attr(info, "timeshift").toIntOrNull() ?: 0))
                name = ""; group = ""; agent = null; referer = null; logo = null; info = ""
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

class Option(val key: String, val title: String, val values: List<String>, val initial: Int = 0)

private val OPTIONS = listOf(
    Option("aspect", "Görüntü boyutu", listOf("Orijinal oran", "Ekrana yay", "Yakınlaştır")),
    Option("quality", "En yüksek kalite", listOf("Otomatik", "1080p", "720p", "480p")),
    Option("sub", "Altyazı", listOf("Kapalı", "Açık")),
    Option("size", "Altyazı boyutu", listOf("Küçük", "Orta", "Büyük"), 1),
    Option("audio", "Ses dili", listOf("Otomatik", "Türkçe", "İngilizce")),
    Option("auto", "Açılışta son kanal", listOf("Açık", "Kapalı")),
    Option("sleep", "Uyku zamanlayıcısı", listOf("Kapalı", "30 dk", "60 dk", "90 dk", "120 dk"))
)

@Composable
private fun SettingsScreen(
    status: String, link: String, onLink: (String) -> Unit, opts: Map<String, Int>, lists: List<Pair<String, String>>,
    onAdd: () -> Unit, onFile: () -> Unit, onDelete: (String) -> Unit, onUpdate: () -> Unit,
    onOption: (String, Int) -> Unit, onClose: () -> Unit,
    epgLink: String, onEpg: (String) -> Unit, onSaveEpg: () -> Unit, pinSet: Boolean, onPinChange: () -> Unit, onLockNow: () -> Unit
) {
    BackHandler { onClose() }
    val wide = Modifier.fillMaxWidth()
    LazyColumn(Modifier.safeDrawingPadding().fillMaxSize().padding(horizontal = 40.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Item(true, onClose) { c -> Text("‹  Geri", color = c) } }
        item { Text("Yayın listeleri", color = Gold, fontSize = 20.sp, fontFamily = FontFamily.Serif) }
        item { OutlinedTextField(link, onLink, wide, singleLine = true, label = { Text("M3U bağlantısı") }) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Item(true, onAdd) { c -> Text("＋ Listeyi ekle", color = c) }
                Item(false, onFile) { c -> Text("Dosyadan ekle", color = c) }
                Item(false, onUpdate) { c -> Text("Güncelle", color = c) }
            }
        }
        item { Text(status, color = Muted, fontSize = 12.sp) }
        itemsIndexed(lists) { i, list ->
            var sure by remember(list.first) { mutableStateOf(false) }
            Item(false, { if (sure) onDelete(list.first) else sure = true }, wide) { c ->
                Text(if (sure) "Silmek için tekrar OK’a bas" else "Liste ${i + 1}: ${list.second}   ✕", color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item { Text("Görüntü, ses ve altyazı", color = Gold, fontSize = 20.sp, fontFamily = FontFamily.Serif) }
        item { OutlinedTextField(epgLink, onEpg, wide, singleLine = true, label = { Text("TV rehberi (XMLTV) bağlantısı") }) }
        item { Item(false, onSaveEpg, wide) { c -> Text("Rehberi kaydet ve yükle", color = c) } }
        item { Item(false, onPinChange, wide) { c -> Text(if (pinSet) "Ebeveyn PIN’ini değiştir" else "Ebeveyn PIN’i belirle", color = c) } }
        item { Item(false, onLockNow, wide) { c -> Text("Şimdi kilitle (kategori kilidi: listede OK’a basılı tut)", color = c) } }
        items(OPTIONS) { o ->
            val v = opts[o.key] ?: o.initial
            Item(false, { onOption(o.key, (v + 1) % o.values.size) }, wide) { c -> Text("${o.title}:  ${o.values[v]}", color = c) }
        }
    }
}

private fun attr(line: String, key: String) = Regex("(?:^|\\s)$key=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1).orEmpty()

@Composable
private fun GuideScreen(
    channel: Channel?, programmes: List<Programme>, recordings: List<File>,
    onProgramme: (Programme) -> Unit, onRecording: (File) -> Unit, status: String, onClose: () -> Unit
) {
    BackHandler { onClose() }
    val time = SimpleDateFormat("d MMM HH:mm", Locale("tr", "TR"))
    val now = System.currentTimeMillis()
    val wide = Modifier.fillMaxWidth()
    val sorted = programmes.sortedBy { it.start }
    val state = rememberLazyListState((sorted.indexOfFirst { it.stop > now }).coerceAtLeast(0))
    LazyColumn(Modifier.safeDrawingPadding().fillMaxSize().padding(horizontal = 40.dp, vertical = 16.dp), state = state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(sorted) { p ->
            Item(now in p.start until p.stop, { if (p.start < now) onProgramme(p) }, wide) { c -> Text("${time.format(Date(p.start))}   ${p.title}", color = c, maxLines = 1) }
        }
        item { Text(if (sorted.isEmpty()) "${channel?.name.orEmpty()}: rehber bilgisi yok" else status, color = Muted, fontSize = 13.sp) }
        item { Text("Kayıtlarım", color = Gold, fontSize = 20.sp) }
        items(recordings) { f -> Item(false, { onRecording(f) }, wide) { c -> Text("${f.name}  (${f.length() / 1_000_000} MB)", color = c) } }
        item { Item(false, onClose) { c -> Text("‹  Geri", color = c) } }
    }
}
