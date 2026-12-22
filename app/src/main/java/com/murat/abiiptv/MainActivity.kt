package com.murat.abiiptv

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val Ink = Color(0xFF080B12)
private val Panel = Color(0xFF111722)
private val Panel2 = Color(0xFF182231)
private val Gold = Color(0xFFD7B779)
private val GoldSoft = Color(0xFF9F8658)
private val White = Color(0xFFF5F2EA)
private val Muted = Color(0xFF9AA5B4)
private val Green = Color(0xFF6BC5A6)

data class Channel(val name: String, val url: String, val group: String = "Diğer", val logo: String? = null, val id: String? = null)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 18)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 18)
        setContent { AbiIptvApp() }
    }
}

@Composable
private fun AbiIptvApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("abi_iptv", 0) }
    val player = remember { ExoPlayer.Builder(context).build() }
    var channels by remember { mutableStateOf(emptyList<Channel>()) }
    var selectedUrl by remember { mutableStateOf("") }
    var selectedIndex by remember { mutableIntStateOf(-1) }
    var playlistUrl by remember { mutableStateOf(prefs.getString("playlist_url", "") ?: "") }
    var search by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("Tümü") }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var favoriteMode by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("home") }
    var status by remember { mutableStateOf("İzlemeye hazır. Bir yayın listesi ekleyin.") }
    var loading by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf("") }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showEpgInfo by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playerError = "Yayın açılamadı. Bağlantı, yayın formatı veya erişim iznini kontrol edin."
                status = playerError
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }

    fun playChannel(channel: Channel) {
        selectedUrl = channel.url
        selectedIndex = channels.indexOfFirst { it.url == channel.url }
        playerError = ""
        try {
            player.setMediaItem(MediaItem.fromUri(channel.url))
            player.prepare()
            player.playWhenReady = true
            status = "Şimdi oynatılıyor: ${channel.name}"
        } catch (_: Exception) {
            playerError = "Bu yayın bağlantısı açılamadı."
            status = playerError
        }
        page = "live"
    }

    suspend fun loadM3u(rawUrl: String) {
        loading = true
        status = "Yayın listesi güvenli şekilde yükleniyor…"
        try {
            val body = withContext(Dispatchers.IO) {
                val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                    setRequestProperty("User-Agent", "ABIIptv/2.0 Android")
                    instanceFollowRedirects = true
                }
                try {
                    if (connection.responseCode !in 200..299) error("Sunucu HTTP ${connection.responseCode} döndürdü")
                    connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } finally { connection.disconnect() }
            }
            val parsed = parseM3u(body)
            if (parsed.isEmpty()) error("Listede okunabilir kanal bulunamadı. M3U biçimini kontrol edin.")
            channels = parsed
            selectedGroup = "Tümü"
            favoriteMode = false
            prefs.edit().putString("playlist_url", rawUrl).apply()
            status = "${parsed.size} kanal başarıyla yüklendi."
            page = "live"
        } catch (e: Exception) {
            status = "Liste yüklenemedi: ${e.message ?: "Bağlantıyı kontrol edin."}"
        } finally { loading = false }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            loading = true
            try {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty() }
                val parsed = parseM3u(text)
                if (parsed.isEmpty()) error("Dosyada okunabilir kanal bulunamadı.")
                channels = parsed
                selectedGroup = "Tümü"
                favoriteMode = false
                status = "${parsed.size} kanal dosyadan yüklendi."
                page = "live"
            } catch (e: Exception) { status = "Dosya açılamadı: ${e.message}" }
            finally { loading = false }
        }
    }

    val groups = remember(channels) { listOf("Tümü") + channels.map { it.group.ifBlank { "Diğer" } }.distinct().sorted() }
    val visibleChannels = remember(channels, selectedGroup, favoriteMode, favorites, search) {
        channels.filter { ch ->
            (selectedGroup == "Tümü" || ch.group == selectedGroup) &&
            (!favoriteMode || favorites.contains(ch.url)) &&
            (search.isBlank() || ch.name.contains(search, true) || ch.group.contains(search, true))
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Gold, background = Ink, surface = Panel, onPrimary = Ink, onBackground = White, onSurface = White)) {
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF111925), Ink, Ink)))) {
            TopBar(channels.size, page) { page = it }
            when (page) {
                "home" -> HomePage(channels.size, status, loading, onOpenLive = { page = "live" }, onAdd = { showPlaylistDialog = true })
                "live" -> LivePage(
                    player = player, channels = visibleChannels, selectedUrl = selectedUrl,
                    status = status, error = playerError, search = search, onSearch = { search = it },
                    groups = groups, selectedGroup = selectedGroup, onGroup = { selectedGroup = it; favoriteMode = false },
                    favoriteMode = favoriteMode, onFavoriteMode = { favoriteMode = !favoriteMode; selectedGroup = "Tümü" },
                    favorites = favorites, onToggleFavorite = { ch ->
                        favorites = if (favorites.contains(ch.url)) favorites - ch.url else favorites + ch.url
                        prefs.edit().putStringSet("favorites", favorites).apply()
                    }, onPlay = { playChannel(it) }, onPrev = {
                        if (channels.isNotEmpty()) playChannel(channels[(selectedIndex - 1).mod(channels.size)])
                    }, onNext = {
                        if (channels.isNotEmpty()) playChannel(channels[(selectedIndex + 1).mod(channels.size)])
                    }, onAddList = { showPlaylistDialog = true }
                )
                "library" -> LibraryPage(playlistUrl, channels.size, favorites.size, onEdit = { showPlaylistDialog = true }, onClear = {
                    channels = emptyList(); selectedIndex = -1; selectedUrl = ""; player.stop(); status = "Liste kaldırıldı."
                }, onEpg = { showEpgInfo = true })
                else -> SettingsPage(status, onBack = { page = "home" })
            }
            BottomNav(page) { page = it }
        }
    }

    if (showPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            containerColor = Panel,
            title = { Text("Yayın listesi ekle", color = White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("M3U / M3U8 bağlantını gir. Liste yalnızca cihazında saklanır.", color = Muted, fontSize = 13.sp)
                    PremiumInput(playlistUrl, { playlistUrl = it }, "https://.../playlist.m3u")
                    OutlinedButton(onClick = { showPlaylistDialog = false; filePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Dosyadan M3U seç") }
                }
            },
            confirmButton = { Button(onClick = { showPlaylistDialog = false; scope.launch { loadM3u(playlistUrl.trim()) } }, enabled = playlistUrl.startsWith("http")) { Text("Listeyi yükle") } },
            dismissButton = { TextButton(onClick = { showPlaylistDialog = false }) { Text("Vazgeç") } }
        )
    }
    if (showEpgInfo) {
        AlertDialog(onDismissRequest = { showEpgInfo = false }, containerColor = Panel,
            title = { Text("Program rehberi", color = White) },
            text = { Text("EPG/XMLTV bağlantı alanı sonraki geliştirme aşamasında gerçek program verisiyle tamamlanacak. Şu an rehber verisi gösterilmiyor.", color = Muted) },
            confirmButton = { TextButton(onClick = { showEpgInfo = false }) { Text("Tamam") } })
    }
}

@Composable
private fun TopBar(count: Int, page: String, onNavigate: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Gold, GoldSoft))), contentAlignment = Alignment.Center) {
            Text("A", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("ABİ IPTV", color = White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Text("PREMIUM TELEVISION", color = Gold, fontSize = 9.sp, letterSpacing = 2.2.sp, fontWeight = FontWeight.Bold)
        }
        Surface(color = Panel2, shape = CircleShape) {
            Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (count > 0) Green else Muted))
                Spacer(Modifier.width(6.dp)); Text("$count kanal", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ColumnScope.HomePage(count: Int, status: String, loading: Boolean, onOpenLive: () -> Unit, onAdd: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(4.dp))
        Text("EVİNİN EĞLENCE MERKEZİ", color = Gold, fontSize = 10.sp, letterSpacing = 2.2.sp, fontWeight = FontWeight.Bold)
        Text("Televizyon\ndeneyimin, yeniden.", color = White, fontSize = 31.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold)
        Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(Color(0xFF354253), Color(0xFF172231), Color(0xFF10151F)))).border(1.dp, Color(0xFF394352), RoundedCornerShape(26.dp))) {
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                Text("ABİ IPTV EXPERIENCE", color = Gold, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                Text(if (count > 0) "$count kanalın hazır" else "Favori yayınlarını tek yerde topla", color = White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("Canlı yayın • Favoriler • M3U", color = Muted, fontSize = 12.sp)
            }
            Text("✦", Modifier.align(Alignment.TopEnd).padding(22.dp), color = Gold, fontSize = 34.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionTile("▶", "Canlı TV", "Kanallara göz at", Modifier.weight(1f), onOpenLive)
            ActionTile("＋", "Liste ekle", "M3U bağlantısı", Modifier.weight(1f), onAdd)
        }
        Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (loading) "◌" else "●", color = if (loading) Gold else Green, fontSize = 15.sp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("SİSTEM DURUMU", color = Gold, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                    Text(status, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text("Yalnızca izleme hakkınız olan yayın listelerini kullanın.", color = Color(0xFF687383), fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
private fun ActionTile(icon: String, title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier = modifier.height(108.dp).clickable(onClick = onClick), color = Panel, shape = RoundedCornerShape(20.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263241))) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(icon, color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Column {
                Text(title, color = White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(subtitle, color = Muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun ColumnScope.LivePage(
    player: ExoPlayer, channels: List<Channel>, selectedUrl: String, status: String, error: String,
    search: String, onSearch: (String) -> Unit, groups: List<String>, selectedGroup: String, onGroup: (String) -> Unit,
    favoriteMode: Boolean, onFavoriteMode: () -> Unit, favorites: Set<String>, onToggleFavorite: (Channel) -> Unit,
    onPlay: (Channel) -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onAddList: () -> Unit
) {
    Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CANLI YAYIN", color = Gold, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                Text("Şimdi izle", color = White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
            }
            TextButton(onClick = onAddList) { Text("＋ Liste ekle", color = Gold) }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)).background(Color.Black).border(1.dp, Color(0xFF303B4A), RoundedCornerShape(18.dp))) {
            AndroidView(factory = { ctx -> PlayerView(ctx).apply {
                this.player = player
                useController = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                controllerShowTimeoutMs = 3500
            } }, update = { it.player = player }, modifier = Modifier.fillMaxSize())
            if (selectedUrl.isBlank()) Text("Bir kanal seçerek izlemeye başla", color = Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFFF9C91), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(status, color = Muted, fontSize = 10.sp, maxLines = 1, modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
            Row {
                TextButton(onClick = onPrev) { Text("◀ CH", color = Gold, fontSize = 11.sp) }
                TextButton(onClick = onNext) { Text("CH ▶", color = Gold, fontSize = 11.sp) }
            }
        }
        Spacer(Modifier.height(7.dp))
        PremiumInput(search, onSearch, "Kanal ara…")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
            FilterPill("Tümü", selectedGroup == "Tümü" && !favoriteMode) { onGroup("Tümü") }
            FilterPill("★ Favoriler", favoriteMode) { onFavoriteMode() }
            if (groups.size > 1) FilterPill("Kategoriler ▾", selectedGroup != "Tümü") { onGroup(groups.getOrNull(1) ?: "Tümü") }
        }
        Spacer(Modifier.height(7.dp))
        if (channels.isEmpty()) {
            EmptyChannels(onAddList)
        } else if (channels.none { (search.isBlank() || it.name.contains(search, true) || it.group.contains(search, true)) && (!favoriteMode || favorites.contains(it.url)) && (selectedGroup == "Tümü" || it.group == selectedGroup) }) {
            Text("Bu filtrede kanal bulunamadı.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(channels, key = { it.url }) { ch ->
                    if ((selectedGroup == "Tümü" || ch.group == selectedGroup) && (!favoriteMode || favorites.contains(ch.url)) && (search.isBlank() || ch.name.contains(search, true) || ch.group.contains(search, true))) {
                        ChannelRow(ch, selectedUrl == ch.url, favorites.contains(ch.url), { onPlay(ch) }, { onToggleFavorite(ch) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(channel: Channel, selected: Boolean, favorite: Boolean, onPlay: () -> Unit, onFavorite: () -> Unit) {
    Surface(color = if (selected) Color(0xFF283244) else Panel, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) GoldSoft else Color(0xFF202B39)), modifier = Modifier.fillMaxWidth().clickable(onClick = onPlay)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(37.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFF263241)), contentAlignment = Alignment.Center) { Text(channel.name.take(1).uppercase(), color = Gold, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name, color = if (selected) Gold else White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(channel.group, color = Muted, fontSize = 10.sp, maxLines = 1)
            }
            if (selected) Text("CANLI", color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onFavorite) { Text(if (favorite) "★" else "☆", color = Gold, fontSize = 19.sp) }
        }
    }
}

@Composable
private fun ColumnScope.EmptyChannels(onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("▤", color = Gold, fontSize = 36.sp)
        Spacer(Modifier.height(8.dp)); Text("Henüz kanal listesi yok", color = White, fontWeight = FontWeight.Bold)
        Text("M3U bağlantısı ekleyerek başlayabilirsin.", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp)); Button(onClick = onAdd) { Text("M3U listesi ekle") }
    }
}

@Composable
private fun ColumnScope.LibraryPage(url: String, count: Int, favoriteCount: Int, onEdit: () -> Unit, onClear: () -> Unit, onEpg: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("KÜTÜPHANEM", color = Gold, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        Text("Yayın listelerin", color = White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        InfoCard("AKTİF LİSTE", url.ifBlank { "Henüz liste eklenmedi" })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatCard("KANAL", count.toString(), Modifier.weight(1f))
            StatCard("FAVORİ", favoriteCount.toString(), Modifier.weight(1f))
        }
        Button(onClick = onEdit, modifier = Modifier.fillMaxWidth()) { Text("＋  Liste ekle / değiştir") }
        OutlinedButton(onClick = onEpg, modifier = Modifier.fillMaxWidth()) { Text("Program rehberi bilgisi") }
        OutlinedButton(onClick = onClear, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF9C91))) { Text("Listeyi kaldır") }
        Text("Not: EPG/XMLTV program çizelgesi henüz etkin değil. Arayüz bu özelliği hazır göstermek için değil, durumu açıkça belirtmek için sunar.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun ColumnScope.SettingsPage(status: String, onBack: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("AYARLAR", color = Gold, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
        Text("ABİ IPTV", color = White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        InfoCard("UYGULAMA SÜRÜMÜ", "2.0.0 • Premium arayüz")
        InfoCard("SON DURUM", status)
        InfoCard("YAYIN DESTEĞİ", "HLS / M3U8 ve uyumlu ağ yayınları. Her bağlantının çalışması yayın sağlayıcısına bağlıdır.")
        Text("Yayın listeleri üçüncü taraf sağlayıcılara aittir. ABİ IPTV yayın içeriklerini barındırmaz.", color = Muted, fontSize = 11.sp)
        Button(onClick = onBack) { Text("Ana ekrana dön") }
    }
}

@Composable
private fun InfoCard(title: String, value: String) {
    Surface(color = Panel, shape = RoundedCornerShape(16.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF263241))) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Text(title, color = Gold, fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp)); Text(value, color = White, fontSize = 13.sp)
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier) {
    Surface(modifier = modifier, color = Panel, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(15.dp)) { Text(title, color = Muted, fontSize = 9.sp, letterSpacing = 1.sp); Text(value, color = Gold, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun PremiumInput(value: String, onValueChange: (String) -> Unit, hint: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel2).border(1.dp, Color(0xFF303B4A), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⌕", color = Gold, fontSize = 19.sp); Spacer(Modifier.width(9.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = Muted, fontSize = 12.sp)
            BasicTextField(value, onValueChange, modifier = Modifier.fillMaxWidth(), singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = White, fontSize = 12.sp))
        }
    }
}

@Composable
private fun FilterPill(text: String, active: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, color = if (active) Gold else Panel2, shape = CircleShape) {
        Text(text, color = if (active) Ink else Muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

@Composable
private fun BottomNav(page: String, onNavigate: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xF20D131D)).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        NavItem("⌂", "Ana sayfa", page == "home") { onNavigate("home") }
        NavItem("▶", "Canlı TV", page == "live") { onNavigate("live") }
        NavItem("▤", "Kütüphane", page == "library") { onNavigate("library") }
        NavItem("⚙", "Ayarlar", page == "settings") { onNavigate("settings") }
    }
}

@Composable
private fun NavItem(icon: String, label: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(icon, color = if (active) Gold else Muted, fontSize = 18.sp)
        Text(label, color = if (active) Gold else Muted, fontSize = 9.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
    }
}

fun parseM3u(text: String): List<Channel> {
    val result = mutableListOf<Channel>()
    var name = "Kanal"
    var group = "Diğer"
    var logo: String? = null
    var id: String? = null
    for (raw in text.removePrefix("\uFEFF").lines()) {
        val line = raw.trim()
        if (line.startsWith("#EXTINF", ignoreCase = true)) {
            val comma = line.lastIndexOf(',')
            name = if (comma >= 0 && comma < line.lastIndex) line.substring(comma + 1).trim() else "Kanal ${result.size + 1}"
            group = attribute(line, "group-title") ?: "Diğer"
            logo = attribute(line, "tvg-logo")
            id = attribute(line, "tvg-id")
        } else if (line.isNotBlank() && !line.startsWith("#") && (line.startsWith("http://", true) || line.startsWith("https://", true))) {
            result.add(Channel(name.ifBlank { "Kanal ${result.size + 1}" }, line, group.ifBlank { "Diğer" }, logo, id))
            name = "Kanal"; group = "Diğer"; logo = null; id = null
        }
    }
    return result.distinctBy { it.url }
}

private fun attribute(line: String, key: String): String? {
    val regex = Regex("(?:^|\\s)${Regex.escape(key)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))", RegexOption.IGNORE_CASE)
    val match = regex.find(line) ?: return null
    return match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
}
